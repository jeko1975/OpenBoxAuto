/*
 * Fra AirPlayNative.kt e la libreria RAOP di UxPlay (uxplay/). Un ricevitore solo per processo.
 * Ispirato al ponte di https://github.com/jqssun/android-airplay-server (GPLv3).
 *
 * Le chiamate a Kotlin partono dai thread della libreria: si agganciano alla JVM alla prima e si staccano quando finiscono.
 */
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#include "raop.h"
#include "dnssd.h"
#include "logger.h"
#include "stream.h"
#include "airplay_dnssd.h"

#define TAG "OpenBoxAirPlay"
#define FT_VIDEO 0
#define FT_VIDEO_HLS 4
#define FT_MULTI_CODEC 42

typedef struct {
    raop_t *raop;
    dnssd_t *dnssd;
    jobject events;
    jmethodID on_video, on_audio_format, on_audio, on_size, on_running, on_pin, on_volume, is_known, on_register, on_client, on_feedback, on_reset;
    int port;
} server_t;

static JavaVM *vm;
static pthread_key_t attached;

static void detach(void *unused) {
    (void) unused;
    (*vm)->DetachCurrentThread(vm);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved) {
    (void) reserved;
    vm = jvm;
    pthread_key_create(&attached, detach);
    return JNI_VERSION_1_6;
}

static JNIEnv *env_of_thread(void) {
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **) &env, JNI_VERSION_1_6) == JNI_EDETACHED) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return NULL;
        pthread_setspecific(attached, env);
    }
    return env;
}

/* Un'eccezione in Kotlin non deve restare appesa: la chiamata JNI successiva chiuderebbe il processo. */
static void clear(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

static void send_bytes(server_t *s, jmethodID method, const unsigned char *data, int len) {
    JNIEnv *env = env_of_thread();
    if (!env || !data || len <= 0) return;
    jbyteArray a = (*env)->NewByteArray(env, len);
    if (a) {
        (*env)->SetByteArrayRegion(env, a, 0, len, (const jbyte *) data);
        (*env)->CallVoidMethod(env, s->events, method, a);
    }
    clear(env);
    if (a) (*env)->DeleteLocalRef(env, a);
}

static void video_process(void *cls, raop_ntp_t *ntp, video_decode_struct *v) {
    (void) ntp;
    /* raop_rtp_mirror mette 1 nel primo byte se non e' riuscito a decifrare */
    if (!v->data || v->data_len < 4 || v->data[0]) return;
    send_bytes(cls, ((server_t *) cls)->on_video, v->data, v->data_len);
}

static void audio_process(void *cls, raop_ntp_t *ntp, audio_decode_struct *a) {
    (void) ntp;
    send_bytes(cls, ((server_t *) cls)->on_audio, a->data, a->data_len);
}

static void audio_get_format(void *cls, unsigned char *ct, unsigned short *spf, bool *screen, bool *media, uint64_t *format) {
    (void) screen; (void) media; (void) format;
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env) return;
    (*env)->CallVoidMethod(env, s->events, s->on_audio_format, (jint) *ct, (jint) *spf);
    clear(env);
}

static void video_report_size(void *cls, float *w_source, float *h_source, float *w, float *h) {
    (void) w_source; (void) h_source;
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env) return;
    (*env)->CallVoidMethod(env, s->events, s->on_size, (jint) *w, (jint) *h);
    clear(env);
}

static void signal_event(server_t *s, jmethodID method) {
    JNIEnv *env = env_of_thread();
    if (!env) return;
    (*env)->CallVoidMethod(env, s->events, method);
    clear(env);
}

/* L'iPhone lo manda ogni due secondi mentre trasmette: se smette, la rete e' caduta. */
static void conn_feedback(void *cls) { signal_event(cls, ((server_t *) cls)->on_feedback); }

static void conn_reset(void *cls, int reason) {
    (void) reason;
    signal_event(cls, ((server_t *) cls)->on_reset);
}

static void report_client_request(void *cls, char *device_id, char *model, char *name, bool *admit) {
    (void) device_id; (void) model; (void) admit;
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env || !name) return;
    send_bytes(s, s->on_client, (const unsigned char *) name, (int) strlen(name));
}

static void running(server_t *s, bool on) {
    JNIEnv *env = env_of_thread();
    if (!env) return;
    (*env)->CallVoidMethod(env, s->events, s->on_running, (jboolean) on);
    clear(env);
}

static void mirror_video_running(void *cls, bool on) { running(cls, on); }

static void video_reset(void *cls, reset_type_t type) {
    if (type == RESET_TYPE_RTP_SHUTDOWN) running(cls, false);
}

static void display_pin(void *cls, char *pin) {
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env) return;
    jstring j = (*env)->NewStringUTF(env, pin);
    (*env)->CallVoidMethod(env, s->events, s->on_pin, j);
    clear(env);
    (*env)->DeleteLocalRef(env, j);
}

static void audio_set_volume(void *cls, float db) {
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env) return;
    (*env)->CallVoidMethod(env, s->events, s->on_volume, (jfloat) db);
    clear(env);
}

static bool check_register(void *cls, const char *pk) {
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env || !pk) return false;
    jstring j = (*env)->NewStringUTF(env, pk);
    jboolean known = (*env)->CallBooleanMethod(env, s->events, s->is_known, j);
    if ((*env)->ExceptionCheck(env)) known = JNI_FALSE;
    clear(env);
    (*env)->DeleteLocalRef(env, j);
    return known == JNI_TRUE;
}

static void register_client(void *cls, const char *device_id, const char *pk, const char *name) {
    (void) device_id; (void) name;
    server_t *s = cls;
    JNIEnv *env = env_of_thread();
    if (!env || !pk) return;
    jstring j = (*env)->NewStringUTF(env, pk);
    (*env)->CallVoidMethod(env, s->events, s->on_register, j);
    clear(env);
    (*env)->DeleteLocalRef(env, j);
}

/* Solo H.264: e' quello che ogni telefono decodifica, e H.265 non lo annunciamo. */
static int video_set_codec(void *cls, video_codec_t codec) {
    (void) cls;
    return codec == VIDEO_CODEC_H264 ? 0 : -1;
}

static double audio_set_client_volume(void *cls) { (void) cls; return 0.0; }
static void nothing(void *cls) { (void) cls; }
static void data_ignored(void *cls, const void *buf, int len) { (void) cls; (void) buf; (void) len; }
static void remote_ignored(void *cls, const char *dacp, const char *remote) { (void) cls; (void) dacp; (void) remote; }
static void progress_ignored(void *cls, uint32_t *a, uint32_t *b, uint32_t *c) { (void) cls; (void) a; (void) b; (void) c; }

/* Solo in logcat: i messaggi possono contenere indirizzi, e il registro dell'app si condivide. */
static void log_line(void *cls, int level, const char *msg) {
    (void) cls;
    __android_log_print(level <= LOGGER_ERR ? ANDROID_LOG_WARN : ANDROID_LOG_DEBUG, TAG, "%s", msg);
}

static void destroy(JNIEnv *env, server_t *s) {
    if (s->raop) raop_destroy(s->raop);
    if (s->dnssd) dnssd_destroy(s->dnssd);
    if (s->events) (*env)->DeleteGlobalRef(env, s->events);
    free(s);
}

JNIEXPORT jlong JNICALL
Java_dev_openboxauto_mirror_AirPlayNative_start(JNIEnv *env, jobject thiz, jobject events, jbyteArray hw, jstring name,
                                                jstring key_file, jint pin, jint width, jint height, jint fps, jint port) {
    (void) thiz;
    server_t *s = calloc(1, sizeof(server_t));
    if (!s) return 0;
    s->events = (*env)->NewGlobalRef(env, events);
    jclass c = (*env)->GetObjectClass(env, events);
    s->on_video = (*env)->GetMethodID(env, c, "onVideo", "([B)V");
    s->on_audio_format = (*env)->GetMethodID(env, c, "onAudioFormat", "(II)V");
    s->on_audio = (*env)->GetMethodID(env, c, "onAudio", "([B)V");
    s->on_size = (*env)->GetMethodID(env, c, "onSize", "(II)V");
    s->on_running = (*env)->GetMethodID(env, c, "onRunning", "(Z)V");
    s->on_pin = (*env)->GetMethodID(env, c, "onPin", "(Ljava/lang/String;)V");
    s->on_volume = (*env)->GetMethodID(env, c, "onVolume", "(F)V");
    s->is_known = (*env)->GetMethodID(env, c, "isKnown", "(Ljava/lang/String;)Z");
    s->on_register = (*env)->GetMethodID(env, c, "onRegister", "(Ljava/lang/String;)V");
    s->on_client = (*env)->GetMethodID(env, c, "onClient", "([B)V");
    s->on_feedback = (*env)->GetMethodID(env, c, "onFeedback", "()V");
    s->on_reset = (*env)->GetMethodID(env, c, "onReset", "()V");
    if ((*env)->ExceptionCheck(env)) { destroy(env, s); return 0; }

    raop_callbacks_t cb;
    memset(&cb, 0, sizeof(cb));
    cb.cls = s;
    cb.audio_process = audio_process;
    cb.video_process = video_process;
    cb.video_pause = nothing;
    cb.video_resume = nothing;
    cb.conn_feedback = conn_feedback;
    cb.report_client_request = report_client_request;
    cb.conn_reset = conn_reset;
    cb.video_reset = video_reset;
    cb.audio_flush = nothing;
    cb.video_flush = nothing;
    cb.audio_set_client_volume = audio_set_client_volume;
    cb.audio_set_volume = audio_set_volume;
    cb.audio_set_metadata = data_ignored;
    cb.audio_set_coverart = data_ignored;
    cb.audio_stop_coverart_rendering = nothing;
    cb.audio_remote_control_id = remote_ignored;
    cb.audio_set_progress = progress_ignored;
    cb.audio_get_format = audio_get_format;
    cb.video_report_size = video_report_size;
    cb.mirror_video_running = mirror_video_running;
    cb.display_pin = display_pin;
    cb.register_client = register_client;
    cb.check_register = check_register;
    cb.video_set_codec = video_set_codec;

    s->raop = raop_init(&cb);
    if (!s->raop) { destroy(env, s); return 0; }
    raop_set_log_level(s->raop, LOGGER_ERR);
    raop_set_log_callback(s->raop, log_line, NULL);

    char mac[6] = { 0 };
    if ((*env)->GetArrayLength(env, hw) == 6) (*env)->GetByteArrayRegion(env, hw, 0, 6, (jbyte *) mac);
    char id[18];
    snprintf(id, sizeof(id), "%02X:%02X:%02X:%02X:%02X:%02X", mac[0] & 0xff, mac[1] & 0xff, mac[2] & 0xff,
             mac[3] & 0xff, mac[4] & 0xff, mac[5] & 0xff);

    const char *name_c = (*env)->GetStringUTFChars(env, name, NULL);
    const char *key_c = (*env)->GetStringUTFChars(env, key_file, NULL);
    int err = raop_init2(s->raop, 0, id, key_c);
    int dns_err = 0;
    if (err >= 0) s->dnssd = dnssd_init(name_c, (int) strlen(name_c), mac, 6, &dns_err, 1);
    (*env)->ReleaseStringUTFChars(env, name, name_c);
    (*env)->ReleaseStringUTFChars(env, key_file, key_c);
    if (err < 0 || !s->dnssd) { destroy(env, s); return 0; }

    dnssd_set_airplay_features(s->dnssd, FT_VIDEO, 0);
    dnssd_set_airplay_features(s->dnssd, FT_VIDEO_HLS, 0);
    dnssd_set_airplay_features(s->dnssd, FT_MULTI_CODEC, 0);
    android_dnssd_set_codecs(s->dnssd, 0, 1);
    raop_set_dnssd(s->raop, s->dnssd);
    /* oltre 9999 il codice resta questo finche' il ricevitore e' aperto */
    raop_set_plist(s->raop, "pin", 10000 + pin % 10000);
    raop_set_plist(s->raop, "width", width);
    raop_set_plist(s->raop, "height", height);
    raop_set_plist(s->raop, "refreshRate", 60);
    raop_set_plist(s->raop, "maxFPS", fps);

    unsigned short p = (unsigned short) port;
    if (raop_start_httpd(s->raop, &p) < 0) {
        p = 0;
        if (raop_start_httpd(s->raop, &p) < 0) { destroy(env, s); return 0; }
    }
    raop_set_port(s->raop, p);
    s->port = p;
    dnssd_register_raop(s->dnssd, p);
    dnssd_register_airplay(s->dnssd, p);
    return (jlong) (intptr_t) s;
}

JNIEXPORT jint JNICALL
Java_dev_openboxauto_mirror_AirPlayNative_port(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env; (void) thiz;
    return ((server_t *) (intptr_t) handle)->port;
}

JNIEXPORT jstring JNICALL
Java_dev_openboxauto_mirror_AirPlayNative_raopName(JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    return (*env)->NewStringUTF(env, android_dnssd_get_raop_servname(((server_t *) (intptr_t) handle)->dnssd));
}

/* I record TXT dell'annuncio: chiave, valore, chiave, valore... */
JNIEXPORT jobjectArray JNICALL
Java_dev_openboxauto_mirror_AirPlayNative_txt(JNIEnv *env, jobject thiz, jlong handle, jboolean raop) {
    (void) thiz;
    dnssd_t *d = ((server_t *) (intptr_t) handle)->dnssd;
    int n = raop ? android_dnssd_get_raop_txt_count(d) : android_dnssd_get_airplay_txt_count(d);
    jobjectArray out = (*env)->NewObjectArray(env, n * 2, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (int i = 0; out && i < n; i++) {
        jstring k = (*env)->NewStringUTF(env, raop ? android_dnssd_get_raop_txt_key(d, i) : android_dnssd_get_airplay_txt_key(d, i));
        jstring v = (*env)->NewStringUTF(env, raop ? android_dnssd_get_raop_txt_val(d, i) : android_dnssd_get_airplay_txt_val(d, i));
        (*env)->SetObjectArrayElement(env, out, i * 2, k);
        (*env)->SetObjectArrayElement(env, out, i * 2 + 1, v);
        (*env)->DeleteLocalRef(env, k);
        (*env)->DeleteLocalRef(env, v);
    }
    return out;
}

/* Aspetta che i thread della libreria finiscano: mai dal thread principale. */
JNIEXPORT void JNICALL
Java_dev_openboxauto_mirror_AirPlayNative_stop(JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    server_t *s = (server_t *) (intptr_t) handle;
    if (s) destroy(env, s);
}
