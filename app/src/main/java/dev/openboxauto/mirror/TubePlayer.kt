package dev.openboxauto.mirror

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.openboxauto.Diag
import org.json.JSONObject

/**
 * Il video nel lettore ufficiale di YouTube per le pagine (IFrame API), con la sua pubblicita' e i suoi tasti. Sul thread
 * principale, come le chiamate di [ui].
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class TubePlayer(context: Context, language: String, private val ui: Ui) : WebView(context) {

    interface Ui {
        /** [state]: quelli della IFrame API. */
        fun played(state: Int, position: Double, duration: Double, video: String)
        fun failed(code: Int)
        /** Il motore delle pagine e' caduto: questa vista non serve piu'. */
        fun gone()
    }

    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var closed = false
    private val waiting = ArrayList<String>()

    /** Lo vedono anche le pagine di YouTube dentro la nostra: riceve solo numeri e un identificativo. */
    private inner class Bridge {
        @JavascriptInterface fun ready() = post { ready = true; waiting.forEach { evaluateJavascript(it, null) }; waiting.clear() }
        @JavascriptInterface fun state(s: Int, position: Double, duration: Double, video: String) = post { ui.played(s, position, duration, video) }
        @JavascriptInterface fun error(code: Int) = post { ui.failed(code) }
        private fun post(what: () -> Unit) { main.post { if (!closed) what() } }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false // il gesto l'ha fatto il telefono che trasmette
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
        }
        webViewClient = object : WebViewClient() {
            /** I collegamenti del lettore («Guarda su YouTube») qui non portano da nessuna parte. */
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame || request.url.scheme != "https"
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Diag.log("YouTube: lettore caduto")
                if (!closed) ui.gone()
                return true
            }
        }
        addJavascriptInterface(Bridge(), "car")
        // YouTube vuole sapere quale app ospita il lettore: l'indirizzo e' il nome del pacchetto.
        val origin = "https://${context.packageName}"
        loadDataWithBaseURL(origin, page(origin, language), "text/html", "utf-8", null)
    }

    private fun run(js: String) { if (ready) evaluateJavascript(js, null) else waiting += js }

    fun play(video: String, position: Double) = run("play(${JSONObject.quote(video)},$position)")
    fun resume() = run("p.playVideo()")
    fun pause() = run("p.pauseVideo()")
    fun stop() = run("p.stopVideo()")
    fun seek(position: Double) = run("p.seekTo($position,true)")
    fun volume(percent: Int) = run("p.unMute();p.setVolume($percent)")
    fun note(text: String) = run("note(${JSONObject.quote(text)})")

    fun close() {
        if (closed) return
        closed = true
        removeJavascriptInterface("car")
        (parent as? android.view.ViewGroup)?.removeView(this)
        destroy()
    }

    private fun page(origin: String, language: String) = """<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}
#n{display:none;position:fixed;inset:0;background:#000;color:#fff;font:20px sans-serif;align-items:center;justify-content:center;text-align:center;padding:24px;box-sizing:border-box}</style>
</head><body><div id="p"></div><div id="n"></div><script>
var p,last='',fresh=false;
function note(t){var n=document.getElementById('n');n.textContent=t;n.style.display=t?'flex':'none'}
function play(v,s){note('');last=v;fresh=true;p.loadVideoById({videoId:v,startSeconds:s})}
/* Dopo un cambio arriva ancora la pausa o la fine di quello di prima. Poi conta il video vero: in auto si puo' toccare un suggerimento. */
function tell(s){if(fresh&&(s==0||s==2))return;if(s==1)fresh=false;
var d=p.getVideoData&&p.getVideoData(),v=!fresh&&d&&d.video_id||last;car.state(s,p.getCurrentTime()||0,p.getDuration()||0,v)}
function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',
playerVars:{autoplay:1,playsinline:1,rel:0,fs:0,iv_load_policy:3,hl:${JSONObject.quote(language)},origin:'$origin',widget_referrer:'$origin'},
events:{onReady:function(){car.ready()},onStateChange:function(e){tell(e.data)},onError:function(e){car.error(e.data|0)}}});
setInterval(function(){if(p.getPlayerState&&p.getPlayerState()==1)tell(1)},1000)}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>"""
}
