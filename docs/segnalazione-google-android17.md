# Segnalazioni a Google: superficie dell'auto bloccata e crash di SurfaceFlinger (Android 17)

Due segnalazioni distinte, in inglese, pronte da incollare. Il difetto e' uno solo visto da due
lati: la prima e' per Android Auto (la superficie resta agganciata a un processo morto), la
seconda per AOSP (SurfaceFlinger va in abort invece di rifiutare il display). Analisi e prove
del 22/12/2026: `bug_risolti.md` (commit 1d9149c) e `car/SurfaceProbe.kt`.

Inviate il 22/12/2026 dal Pixel 7:
- la 1 col modulo «Invia feedback» di Android Auto (Guida e feedback), versione breve del
  testo qui sotto, come «Utente Google» (il modulo non fa scegliere l'account), senza log di
  sistema ne' screenshot;
- la 2 su Android Public Tracker, componente Graphics:
  https://issuetracker.google.com/issues/599477313 (testo qui sotto, senza allegati).

Se Google chiede altro: `adb logcat -b crash` e, solo se serve, un bug report
(`adb bugreport`), che contiene dati personali del telefono: guardarlo prima di caricarlo.

---

## 1. Android Auto: car app surface stays connected to a dead EGL producer after the app process dies

**Component:** Android Auto (projection host) / Car App Library

**Environment**
- Phone: Pixel 7 (panther), Android 17 (SDK 37), build CP4A.261205.008.B2, security patch
  2026-12-05
- Android Auto: 18.2.664664-release
- Car App Library: androidx.car.app:app 1.4.0, app category NAVIGATION, `NavigationTemplate`
  with `AppManager.setSurfaceCallback`
- Head unit: Desktop Head Unit 2.0 (also expected on real cars)

**Summary**
When a car app that renders to its surface with EGL dies while it is projected (force stop,
APK update, crash), Android Auto restarts the app immediately and passes it the same surface
(`SurfaceView[...]` BLAST consumer in the Android Auto process). That BufferQueue is still
connected to the dead process as an `NATIVE_WINDOW_API_EGL` producer and is never
disconnected: we watched it for more than 70 seconds. The restarted app cannot render at all
(`eglCreateWindowSurface` fails with `EGL_BAD_ALLOC`), so the car screen stays frozen on the
last frame of the dead process until the user switches to another app and back, which makes
Android Auto create a new SurfaceView.

**Steps to reproduce**
1. Car app with a map surface (`NavigationTemplate` + `SurfaceCallback`) that draws into
   `SurfaceContainer.getSurface()` with EGL (`eglCreateWindowSurface`, swap buffers).
2. Start projection (DHU is enough) and open the app so it is drawing.
3. `adb shell am force-stop <package>` (or install an update of the APK).
4. Android Auto restarts the app and calls `onSurfaceAvailable` with the same surface.
5. In the new process call `eglCreateWindowSurface` on that surface.

**Expected**
The dead producer is disconnected when its process dies (binder death), as on earlier Android
versions, and the restarted app can connect to the surface.

**Actual**
Every connection attempt fails, indefinitely:
```
E BufferQueueProducer: [823a712 SurfaceView[kta]#4(BLAST Consumer)4](id:14d800000004,api:1,p:6185,c:5336) connect: already connected (cur=1 req=1)
E libEGL  : eglCreateWindowSurface: native_window_api_connect (win=0x...) failed (0xffffffea) (already connected to another API?)
```
`p:6185` is the process that was killed; `c:5336` is Android Auto. 286 identical failures in
8 seconds, still failing 70 seconds later. Switching to another Android Auto app and back
destroys the SurfaceView and the new one works. Showing a non-surface template
(`MessageTemplate`) and returning to `NavigationTemplate` does not help: the surface is kept.

**Workaround in the app**
Calling `IGraphicBufferProducer::disconnect(NATIVE_WINDOW_API_EGL)` on the surface's
producer binder from the restarted app frees it and everything works again. This should
not be the app's job.

**Impact**
Any car app that crashes or is updated while projected shows a frozen screen on the car. If
the app instead puts a `VirtualDisplay` on that surface (for example a `Presentation`),
SurfaceFlinger aborts and the whole phone UI restarts: see the second report.

---

## 2. SurfaceFlinger aborts ("You can't generate an SkSurface for a read-only texture") on a virtual display whose sink is still connected to another producer

**Component:** Framework > Graphics (SurfaceFlinger / RenderEngine)

**Environment**
Pixel 7 (panther), Android 17 (SDK 37), build CP4A.261205.008.B2,
fingerprint `google/panther/panther:17/CP4A.261205.008.B2/16937301:user/release-keys`.

**Summary**
`DisplayManager.createVirtualDisplay()` on a `Surface` whose BufferQueue is still connected
to another producer (here: the EGL producer of a process that died, see report 1) does not
fail. SurfaceFlinger logs that it could not connect, creates the virtual display anyway, and
on the first frame RenderEngine uses as output buffer a buffer of the old producer that it has
already mapped as a read-only layer texture (the same BufferQueue is the content of a
`SurfaceView` layer). RenderEngine aborts and SurfaceFlinger crashes, which restarts the whole
system UI; after that the phone asks for the PIN again. Any app with a `Surface` in this state
can crash SurfaceFlinger.

**Steps to reproduce**
Seen with Android Auto (Car App Library app, as in report 1), three times on 22/12/2026,
always in the same way:
1. App A renders with EGL into a `SurfaceView` surface owned by another process (Android Auto's
   car app surface).
2. App A's process is killed (`am force-stop` or APK update). Its EGL connection to the
   BufferQueue is not dropped (report 1).
3. The restarted app calls `DisplayManager.createVirtualDisplay(name, 800, 400, 160, surface,
   VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)` on the same surface and shows a `Presentation` on it.

A minimal repro without Android Auto should be: a `SurfaceView` in process B, its `Surface`
passed over binder to process A which draws with EGL, kill A, then create a virtual display on
the same `Surface` in B. Not verified separately.

**Expected**
`createVirtualDisplay` fails, or the display is created without a sink and composes nothing.
SurfaceFlinger must not crash because of a client's surface.

**Actual**
```
D SurfaceFlinger: Creating virtual display: OpenBoxAuto-test
E BufferQueueProducer: [2e85238 SurfaceView[kta]#9(BLAST Consumer)9](id:507200000009,api:1,p:20350,c:20594) connect: already connected (cur=1 req=1)
E SurfaceFlinger: Unable to connect BQ producer: -22
D SurfaceFlinger: processDisplayAdded: Optimizing thread scheduling: optimizeForPerformance
F SurfaceFlinger: You can't generate an SkSurface for a read-only texture
F libc    : Fatal signal 6 (SIGABRT), code -1 (SI_QUEUE) in tid 7202 (RenderEngine), pid 7151 (surfaceflinger)
```
Backtrace:
```
#00 pc 00000000000789f0  /apex/com.android.runtime/lib64/bionic/libc.so (abort+160)
#01 pc 00000000000089ac  /system/lib64/liblog.so (__android_log_default_aborter+12)
#02 pc 0000000000008c94  /system/lib64/liblog.so (__android_log_assert+292)
#03 pc 00000000003c04dc  /system/bin/surfaceflinger (android::renderengine::skia::SkiaRenderEngine::drawLayersInternal(...)+1980)
#04 pc 00000000002bda6c  /system/bin/surfaceflinger (android::renderengine::threaded::RenderEngineThreaded::drawLayers(...)::$_0::operator()(...) const+364)
#05 pc 00000000003c9a44  /system/bin/surfaceflinger (android::renderengine::threaded::RenderEngineThreaded::threadMain(...)+532)
```
The crash happened about 120 ms after the virtual display was created (first frame of the
`Presentation`). Our reading: the output buffer of the virtual display is found in the
RenderEngine texture cache as a non-renderable entry (created when the same buffer was
sampled as the `SurfaceView` layer), and `getOrCreateSurface()` asserts.

**Workaround in the app**
Check that the surface can be connected (EGL connect + disconnect) before creating the virtual
display, and disconnect the stale producer if needed. With that, no crash in repeated tests.
