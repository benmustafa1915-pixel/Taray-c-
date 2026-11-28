package com.kale.browser

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.print.PrintManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : FragmentActivity() {
    companion object {
        var cur: MainActivity? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var brightness = -1f
    private var lastInteraction = SystemClock.elapsedRealtime()
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var permCb: ((Boolean) -> Unit)? = null
    private var backupPass: String? = null
    private var lastVolKey = 0
    private var lastVolTime = 0L
    private var notifAsked = false

    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = fileCb
        fileCb = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { m ->
        val cb = permCb
        permCb = null
        cb?.invoke(m.isNotEmpty() && m.values.all { it })
    }
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val txt = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!txt.isNullOrBlank()) navigateCurrent(txt)
    }
    private val wallpaperLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) saveWallpaper(uri)
    }
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) writeBackup(uri)
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readBackup(uri)
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            Locks.onScreenOff()
        }
    }

    private val sensorListener = object : SensorEventListener {
        var downSince = 0L
        var flipped = false
        var lastShake = 0L

        override fun onAccuracyChanged(s: Sensor?, a: Int) {}

        override fun onSensorChanged(e: SensorEvent) {
            val x = e.values[0]
            val y = e.values[1]
            val z = e.values[2]
            val now = SystemClock.elapsedRealtime()
            if (P.b("lock_flip")) {
                if (z < -8.5f) {
                    if (downSince == 0L) downSince = now
                    else if (!flipped && now - downSince > 900) {
                        flipped = true
                        Locks.lockEverything(true)
                    }
                } else {
                    downSince = 0L
                    flipped = false
                }
            }
            if (P.b("lock_shake")) {
                val g = sqrt(x * x + y * y + z * z)
                val thr = 18f - P.i("shake_sens") * 1.4f
                if (abs(g - 9.81f) > thr) {
                    if (lastShake != 0L && now - lastShake in 120..800) {
                        lastShake = 0L
                        Locks.lockEverything(true)
                    } else {
                        lastShake = now
                    }
                }
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            try {
                TabManager.sleepIdle()
                if (P.b("lock_on_idle")) {
                    val limit = P.i("idle_minutes") * 60_000L
                    if (SystemClock.elapsedRealtime() - lastInteraction > limit) {
                        Locks.onIdle()
                        lastInteraction = SystemClock.elapsedRealtime()
                    }
                }
            } catch (e: Throwable) {
                Logger.e("Main", "ticker", e)
            }
            handler.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        cur = this

        if (TabManager.tabs.isEmpty()) {
            TabManager.restore()
            if (P.s("startup") == "newtab") {
                val home = P.s("homepage").trim()
                TabManager.newTab(if (home.isBlank()) "" else Url.resolve(home))
            }
            if (Locks.hasAppPass()) Locks.appLocked = true
            val sp = getSharedPreferences("kale_lock", Context.MODE_PRIVATE)
            if (!sp.getBoolean("first_run_done", false) && !Locks.hasAppPass()) UI.firstRunAsk = true
        } else {
            TabManager.onNewActivity()
        }
        handleIntent(intent)

        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        handler.postDelayed(ticker, 30_000)
        if (AdBlock.shouldAutoUpdate(this)) AdBlock.update(this) { ok, _, msg -> Logger.i("AdBlock", "Otomatik guncelleme: $ok $msg") }

        setContent {
            KaleTheme {
                Root(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val d = i?.data ?: return
        if (i.action == Intent.ACTION_VIEW && (d.scheme == "http" || d.scheme == "https")) {
            TabManager.newTab(d.toString())
            UI.screen = Screen.BROWSER
            i.data = null
        }
    }

    override fun onResume() {
        super.onResume()
        Locks.suppressLeave = false
        lastInteraction = SystemClock.elapsedRealtime()
        if (P.b("lock_flip") || P.b("lock_shake")) {
            val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (acc != null) sm.registerListener(sensorListener, acc, SensorManager.SENSOR_DELAY_UI)
        }
        TabManager.current?.web?.onResume()
    }

    override fun onPause() {
        super.onPause()
        try {
            (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(sensorListener)
        } catch (e: Throwable) {
        }
    }

    override fun onStop() {
        super.onStop()
        Locks.onLeave()
        TabManager.persistNow()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        try { unregisterReceiver(screenOff) } catch (e: Throwable) { }
        if (isFinishing) {
            TabManager.persistNow()
            if (P.b("clear_on_exit")) Data.clearOnExit()
        }
        if (cur === this) cur = null
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastInteraction = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && P.b("lock_volume") && event.repeatCount == 0) {
            val now = SystemClock.elapsedRealtime()
            if (keyCode == lastVolKey && now - lastVolTime < 350) {
                lastVolKey = 0
                Locks.lockEverything(true)
                return true
            }
            lastVolKey = keyCode
            lastVolTime = now
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---- Yardimcilar (arayuz ve WebView kullanir)
    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    fun setSecure(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun setImmersiveMode(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (P.b("kp_auto_landscape")) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun showCustomView(v: View, cb: WebChromeClient.CustomViewCallback) {
        UI.fullscreenCallback?.onCustomViewHidden()
        UI.fullscreenCallback = cb
        UI.fullscreenView = v
    }

    fun hideCustomView() {
        val cb = UI.fullscreenCallback
        UI.fullscreenCallback = null
        UI.fullscreenView = null
        try { cb?.onCustomViewHidden() } catch (e: Throwable) { }
    }

    fun chooseFile(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCb?.onReceiveValue(null)
        fileCb = cb
        return try {
            Locks.suppressLeave = true
            fileLauncher.launch(params.createIntent())
            true
        } catch (e: Throwable) {
            fileCb = null
            cb.onReceiveValue(null)
            toast("Dosya seçici açılamadı")
            true
        }
    }

    fun ensureRuntime(perms: List<String>, cb: (Boolean) -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            cb(true)
            return
        }
        permCb = cb
        permLauncher.launch(missing.toTypedArray())
    }

    fun openExternal(u: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, u))
        } catch (e: Throwable) {
            toast("Açacak uygulama bulunamadı")
        }
    }

    fun openPlayer(url: String, title: String?, referer: String?, ua: String?, cookie: String?) {
        Locks.suppressLeave = true
        KalePlayer.open(this, url, title, referer, ua, cookie)
    }

    fun shareText(text: String) {
        Locks.suppressLeave = true
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(i, null))
    }

    fun navigateCurrent(input: String) {
        val t = TabManager.current ?: TabManager.newTab()
        UI.screen = Screen.BROWSER
        Web.navigate(t, input)
    }

    // ---- Parlaklik ve ses (video hareketleri)
    fun currentBrightness(): Float {
        if (brightness >= 0f) return brightness
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Throwable) {
            0.5f
        }
    }

    fun setAppBrightness(f: Float) {
        brightness = f.coerceIn(0.02f, 1f)
        val lp = window.attributes
        lp.screenBrightness = brightness
        window.attributes = lp
    }

    private fun audio() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun currentVolume(): Float {
        val a = audio()
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return a.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    fun setVolume(f: Float) {
        val a = audio()
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        a.setStreamVolume(AudioManager.STREAM_MUSIC, (f.coerceIn(0f, 1f) * max).roundToInt(), 0)
    }

    // ---- Indirme akisi
    fun onDownloadRequested(tab: Tab, url: String, ua: String?, cd: String?, mime: String?, len: Long) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            toast("Bu indirme türü şimdilik desteklenmiyor")
            return
        }
        val cookie = CookieManager.getInstance().getCookie(url)
        val name = Downloads.guessFileName(url, cd, mime)
        startDownload(DlRequest(url, name, tab.pageUrl.ifBlank { null }, ua, cookie, mime, len))
    }

    fun startDownload(req: DlRequest) {
        if (P.b("dl_confirm")) {
            UI.dlConfirm = DlConfirm(req, if (req.contentLength > 0) dlSize(req.contentLength) else "boyut bilinmiyor")
        } else {
            afterConfirm(req)
        }
    }

    fun afterConfirm(req: DlRequest) {
        val name = req.fileName ?: ""
        if (P.b("dl_apk_warn") && Downloads.isRisky(name)) UI.riskyConfirm = req else enqueueDownload(req)
    }

    fun enqueueDownload(req: DlRequest) {
        if (Build.VERSION.SDK_INT >= 33 && !notifAsked) {
            notifAsked = true
            ensureRuntime(listOf(Manifest.permission.POST_NOTIFICATIONS)) { }
        }
        Downloads.enqueue(this, req)
        toast("İndirme başladı")
    }

    // ---- Parmak izi
    fun canBio(): Boolean = try {
        BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (e: Throwable) {
        false
    }

    fun biometric(title: String, onOk: () -> Unit) {
        try {
            val exec = ContextCompat.getMainExecutor(this)
            val prompt = BiometricPrompt(this, exec, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onOk()
                }
            })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setNegativeButtonText("Şifre kullan")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info)
        } catch (e: Throwable) {
            Logger.e("Main", "Parmak izi acilamadi", e)
        }
    }

    // ---- Sesli arama, duvar kagidi, yedek
    fun startVoice() {
        try {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            Locks.suppressLeave = true
            voiceLauncher.launch(i)
        } catch (e: Throwable) {
            toast("Sesli arama bu telefonda yok")
        }
    }

    fun pickWallpaper() {
        try {
            Locks.suppressLeave = true
            wallpaperLauncher.launch("image/*")
        } catch (e: Throwable) {
            toast("Resim seçici açılamadı")
        }
    }

    private fun saveWallpaper(uri: Uri) {
        try {
            val opts = BitmapFactory.Options()
            opts.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / (sample * 2) >= 1440) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
            if (bmp == null) {
                toast("Resim okunamadı")
                return
            }
            File(filesDir, "wallpaper.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            NewTabState.wallpaperRev++
            toast("Arka plan ayarlandı")
        } catch (e: Throwable) {
            Logger.e("Main", "Duvar kagidi kaydedilemedi", e)
            toast("Arka plan ayarlanamadı")
        }
    }

    fun startExport(pass: String) {
        backupPass = pass
        try {
            Locks.suppressLeave = true
            exportLauncher.launch("kale-yedek.kale")
        } catch (e: Throwable) {
            toast("Dosya oluşturulamadı")
        }
    }

    fun startImport(pass: String) {
        backupPass = pass
        try {
            Locks.suppressLeave = true
            importLauncher.launch(arrayOf("*/*"))
        } catch (e: Throwable) {
            toast("Dosya seçici açılamadı")
        }
    }

    private fun writeBackup(uri: Uri) {
        val p = backupPass ?: return
        backupPass = null
        try {
            val enc = Crypto.encrypt(p, Backup.build())
            contentResolver.openOutputStream(uri)?.use { it.write(enc) }
            toast("Yedek kaydedildi")
        } catch (e: Throwable) {
            Logger.e("Main", "Yedek yazilamadi", e)
            toast("Yedek alınamadı")
        }
    }

    private fun readBackup(uri: Uri) {
        val p = backupPass ?: return
        backupPass = null
        try {
            val data = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            val plain = Crypto.decrypt(p, data)
            Backup.apply(plain)
            toast("Yedek geri yüklendi")
        } catch (e: Throwable) {
            Logger.e("Main", "Yedek okunamadi", e)
            toast("Yedek açılamadı. Şifre yanlış veya dosya bozuk olabilir.")
        }
    }

    // ---- Sayfa islemleri
    fun printPage(tab: Tab) {
        val w = tab.web ?: return
        try {
            val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
            val name = tab.displayTitle
            pm.print(name, w.createPrintDocumentAdapter(name), null)
        } catch (e: Throwable) {
            toast("Yazdırılamadı")
        }
    }

    fun pinShortcut(tab: Tab) {
        try {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
                toast("Bu başlatıcı kısayol eklemeyi desteklemiyor")
                return
            }
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(tab.url), this, MainActivity::class.java)
            val b = ShortcutInfoCompat.Builder(this, "site-" + tab.url.hashCode())
                .setShortLabel(tab.displayTitle.take(24))
                .setIntent(i)
            val fav = tab.favicon
            if (fav != null) {
                b.setIcon(IconCompat.createWithBitmap(fav.asAndroidBitmap()))
            } else {
                b.setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            }
            ShortcutManagerCompat.requestPinShortcut(this, b.build(), null)
        } catch (e: Throwable) {
            Logger.e("Main", "Kisayol eklenemedi", e)
            toast("Kısayol eklenemedi")
        }
    }
}
