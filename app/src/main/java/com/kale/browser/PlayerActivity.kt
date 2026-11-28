@file:OptIn(UnstableApi::class)

package com.kale.browser

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlin.math.log10
import kotlin.math.roundToInt

/** Disaridan kullanim: KalePlayer.open(ctx, url, ...) */
object KalePlayer {
    fun open(
        ctx: Context,
        url: String,
        title: String? = null,
        referer: String? = null,
        userAgent: String? = null,
        cookie: String? = null
    ) {
        val i = Intent(ctx, PlayerActivity::class.java)
        i.putExtra("url", url)
        i.putExtra("title", title)
        i.putExtra("referer", referer)
        i.putExtra("ua", userAgent)
        i.putExtra("cookie", cookie)
        if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }
}

/** Arayuzun Activity'den istedigi islemler. */
interface PlayerHost {
    fun enterPip()
    fun pickSubtitle()
    fun setBrightness(f: Float)
    fun getBrightness(): Float
    fun setVolume(f: Float)
    fun getVolume(): Float
    fun toggleOrientation()
    fun close()
}

/** Oynatici durumu. Compose bu alanlari okuyarak kendini tazeler. */
class PlayerModel(val player: ExoPlayer) {
    var title by mutableStateOf("")
    var playing by mutableStateOf(true)
    var ended by mutableStateOf(false)
    var pos by mutableLongStateOf(0L)
    var dur by mutableLongStateOf(0L)
    var buffering by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var controls by mutableStateOf(true)
    var lastTouch by mutableLongStateOf(0L)
    var touchLocked by mutableStateOf(false)
    var aMs by mutableLongStateOf(-1L)
    var bMs by mutableLongStateOf(-1L)
    var sleepEnd by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var tracks by mutableStateOf(Tracks.EMPTY)
    var videoW by mutableIntStateOf(0)
    var videoH by mutableIntStateOf(0)
    var osd by mutableStateOf<String?>(null)
    var osdStamp by mutableIntStateOf(0)
    var panel by mutableStateOf<String?>(null)
    var inPip by mutableStateOf(false)
    var scrubbing by mutableStateOf(false)
    var scrub by mutableFloatStateOf(0f)
    var videoOverride by mutableStateOf(false)
    var subsOff by mutableStateOf(false)

    private var enhancer: LoudnessEnhancer? = null

    fun touch() {
        lastTouch = System.currentTimeMillis()
    }

    fun toast(text: String, force: Boolean = false) {
        if (!force && !P.b("vl_osd")) return
        osd = text
        osdStamp += 1
    }

    fun syncPlaying() {
        val st = player.playbackState
        ended = st == Player.STATE_ENDED
        playing = player.playWhenReady && st != Player.STATE_ENDED && st != Player.STATE_IDLE
    }

    fun tick() {
        val d = player.duration
        dur = if (d == C.TIME_UNSET || d < 0L) 0L else d
        val p = player.currentPosition
        pos = p
        if (aMs >= 0L && bMs > aMs && p >= bMs) player.seekTo(aMs)
        if (sleepEnd > 0L && System.currentTimeMillis() >= sleepEnd) {
            player.pause()
            sleepEnd = 0L
            toast("Uyku zamanlayıcısı: video durduruldu", true)
        }
    }

    fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            player.play()
        } else if (player.playWhenReady) {
            player.pause()
        } else {
            player.play()
        }
        syncPlaying()
    }

    fun seekBy(deltaMs: Long) {
        val max = if (dur > 0L) dur else Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
        player.seekTo(target)
        val sec = deltaMs / 1000L
        toast((if (sec >= 0) "+" else "-") + Math.abs(sec) + " sn")
    }

    fun changeSpeed(s: Float) {
        speed = s
        player.setPlaybackSpeed(s)
    }

    fun frameStep() {
        player.pause()
        player.seekTo(player.currentPosition + 40L)
        syncPlaying()
    }

    fun lockTouch() {
        touchLocked = true
        controls = false
        toast("Dokunmatik kilit açık. Kilidi açmak için kilit simgesine basılı tut", true)
    }

    fun cycleAspect() {
        val order = listOf("fit", "fill", "stretch")
        val next = order[(order.indexOf(P.s("vf_aspect")) + 1).mod(order.size)]
        P.setS("vf_aspect", next)
        toast(
            when (next) {
                "fill" -> "Doldur (kenarlar kırpılır)"
                "stretch" -> "Uzat (görüntü bozulur)"
                else -> "Sığdır"
            }
        )
    }

    fun cycleAB() {
        val p = player.currentPosition
        if (aMs < 0L) {
            aMs = p
            toast("A noktası işaretlendi", true)
        } else if (bMs < 0L) {
            if (p > aMs) {
                bMs = p
                toast("B noktası işaretlendi, döngü açık", true)
            } else {
                toast("B noktası A'dan sonra olmalı", true)
            }
        } else {
            aMs = -1L
            bMs = -1L
            toast("A-B döngü kapatıldı", true)
        }
    }

    fun retry() {
        error = null
        val p = player.currentPosition
        player.prepare()
        player.seekTo(p)
        player.play()
        syncPlaying()
    }

    // ---- iz secimi
    fun selectVideo(o: TrackOpt?) {
        val b = player.trackSelectionParameters.buildUpon()
        if (o == null) {
            b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            videoOverride = false
        } else {
            b.setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
            videoOverride = true
        }
        player.trackSelectionParameters = b.build()
    }

    fun selectAudio(o: TrackOpt) {
        val b = player.trackSelectionParameters.buildUpon()
        b.setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
        player.trackSelectionParameters = b.build()
    }

    fun selectText(o: TrackOpt?) {
        val b = player.trackSelectionParameters.buildUpon()
        if (o == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            subsOff = true
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
            subsOff = false
        }
        player.trackSelectionParameters = b.build()
    }

    fun enableText() {
        val b = player.trackSelectionParameters.buildUpon()
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        player.trackSelectionParameters = b.build()
        subsOff = false
    }

    // ---- ses yukseltme
    fun setupBoost(session: Int) {
        try {
            enhancer?.release()
        } catch (e: Throwable) {
        }
        enhancer = null
        if (session == C.AUDIO_SESSION_ID_UNSET) return
        try {
            enhancer = LoudnessEnhancer(session)
            applyBoost()
        } catch (e: Throwable) {
            Logger.e("Player", "Ses yukseltme baslatilamadi", e)
        }
    }

    fun applyBoost() {
        val e = enhancer ?: return
        val pct = P.i("kp_boost")
        try {
            if (pct <= 100) {
                e.setTargetGain(0)
                e.setEnabled(false)
            } else {
                val mb = (2000.0 * log10(pct / 100.0)).roundToInt()
                e.setTargetGain(mb)
                e.setEnabled(true)
            }
        } catch (t: Throwable) {
            Logger.e("Player", "Ses yukseltme uygulanamadi", t)
        }
    }

    fun releaseBoost() {
        try {
            enhancer?.release()
        } catch (e: Throwable) {
        }
        enhancer = null
    }

    /** Filtre kaydirici degisince: hazir profilin degerlerini 'kendi ayarlarim'a kopyalar. */
    fun ensureCustom() {
        if (P.s("vf_profile") != "custom") {
            val v = VideoProfiles.current()
            P.setI("vf_brightness", (v.b * 100f).roundToInt().coerceIn(50, 200))
            P.setI("vf_contrast", (v.c * 100f).roundToInt().coerceIn(50, 200))
            P.setI("vf_saturation", (v.s * 100f).roundToInt().coerceIn(0, 250))
            P.setI("vf_gamma", (v.g * 100f).roundToInt().coerceIn(50, 200))
            P.setI("vf_temp", (v.temp * 100f).roundToInt().coerceIn(-100, 100))
            P.setI("vf_hue", v.hue.roundToInt().coerceIn(-180, 180))
            P.setI("vf_sharp", (v.sharp * 100f).roundToInt().coerceIn(0, 100))
            P.setI("vf_r", (v.r * 100f).roundToInt().coerceIn(50, 150))
            P.setI("vf_g", (v.gg * 100f).roundToInt().coerceIn(50, 150))
            P.setI("vf_b", (v.bb * 100f).roundToInt().coerceIn(50, 150))
            P.setI("vf_blue", (v.blue * 100f).roundToInt().coerceIn(0, 100))
            P.setS("vf_profile", "custom")
        }
        if (!P.b("vf_enabled")) P.setB("vf_enabled", true)
    }
}

class PlayerActivity : ComponentActivity(), PlayerHost {

    private lateinit var model: PlayerModel
    private var url: String = ""
    private val resumePrefs by lazy { getSharedPreferences("kale_resume", Context.MODE_PRIVATE) }
    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    private val subPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val u = intent.getStringExtra("url")
        if (u.isNullOrBlank()) {
            finish()
            return
        }
        url = u

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val lp = window.attributes
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        window.attributes = lp
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (P.b("kp_auto_landscape")) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

        val exo = buildPlayer(
            intent.getStringExtra("referer"),
            intent.getStringExtra("ua"),
            intent.getStringExtra("cookie")
        )
        model = PlayerModel(exo)
        val givenTitle = intent.getStringExtra("title")
        model.title = if (!givenTitle.isNullOrBlank()) givenTitle else guessTitle(u)
        model.touch()

        exo.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                model.syncPlaying()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                model.buffering = playbackState == Player.STATE_BUFFERING
                model.syncPlaying()
                if (playbackState == Player.STATE_ENDED) {
                    model.controls = true
                    clearResume()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                model.tracks = tracks
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                model.videoW = videoSize.width
                model.videoH = videoSize.height
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                model.setupBoost(audioSessionId)
            }

            override fun onPlayerError(error: PlaybackException) {
                Logger.e("Player", "Oynatma hatasi: ${error.errorCodeName} url=$url", error)
                model.error = "Video oynatılamadı (${error.errorCodeName}). Bağlantı bozuk, süresi dolmuş ya da bu biçim desteklenmiyor olabilir."
                model.controls = true
                model.syncPlaying()
            }
        })

        addOnPictureInPictureModeChangedListener { info ->
            model.inPip = info.isInPictureInPictureMode
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    model.touchLocked -> model.toast("Kilidi açmak için kilit simgesine basılı tut", true)
                    model.panel != null -> model.panel = null
                    else -> finish()
                }
            }
        })

        // Baslat (kaldigin yerden devam).
        var start = 0L
        if (P.b("kp_resume")) {
            start = resumePrefs.getLong(resumeKey(), 0L)
            if (start > 5000L) model.toast("Kaldığın yerden devam", true) else start = 0L
        }
        val low = u.lowercase()
        val mime: String? = when {
            low.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            low.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        val item = MediaItem.Builder().setUri(u).setMimeType(mime).build()
        exo.setMediaItem(item, start)
        exo.playWhenReady = true
        exo.prepare()
        model.syncPlaying()

        setContent {
            KaleTheme {
                PlayerScreen(model, this)
            }
        }
    }

    private fun buildPlayer(ref: String?, ua: String?, cookie: String?): ExoPlayer {
        val headers = HashMap<String, String>()
        if (!ref.isNullOrBlank()) headers["Referer"] = ref
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        if (!ua.isNullOrBlank()) http.setUserAgent(ua)
        // DefaultDataSource: http disinda content:// (altyazi dosyasi) da okunabilsin.
        val ds = DefaultDataSource.Factory(this, http)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ds))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.setSeekParameters(SeekParameters.EXACT)
        if (P.b("kp_max_quality")) {
            val b = p.trackSelectionParameters.buildUpon()
            b.setForceHighestSupportedBitrate(true)
            b.setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            b.setMaxVideoBitrate(Int.MAX_VALUE)
            p.trackSelectionParameters = b.build()
        }
        return p
    }

    private fun guessTitle(u: String): String {
        val seg = Uri.parse(u).lastPathSegment
        return if (seg.isNullOrBlank()) "Video" else seg
    }

    private fun resumeKey(): String = url.hashCode().toString()

    private fun saveResume() {
        if (!P.b("kp_resume")) return
        val ex = model.player
        val d = ex.duration
        if (d == C.TIME_UNSET || d <= 0L) return
        val p = ex.currentPosition
        val e = resumePrefs.edit()
        if (p < 10_000L || p > d - 10_000L) e.remove(resumeKey()) else e.putLong(resumeKey(), p)
        e.apply()
    }

    private fun clearResume() {
        resumePrefs.edit().remove(resumeKey()).apply()
    }

    private fun loadSubtitle(uri: Uri) {
        var name = "altyazi.srt"
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
        } catch (e: Throwable) {
        }
        val lower = name.lowercase()
        val mime = when {
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            lower.endsWith(".ttml") || lower.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        try {
            val sub = MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLabel(name)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            val ex = model.player
            val cur = ex.currentMediaItem ?: return
            val item = cur.buildUpon().setSubtitleConfigurations(listOf(sub)).build()
            val pos = ex.currentPosition
            ex.setMediaItem(item, pos)
            ex.prepare()
            ex.play()
            model.enableText()
            model.toast("Altyazı yüklendi: $name", true)
        } catch (e: Throwable) {
            Logger.e("Player", "Altyazi yuklenemedi", e)
            model.toast("Altyazı yüklenemedi", true)
        }
    }

    // ---- PlayerHost
    override fun enterPip() {
        try {
            val w = model.videoW
            val h = model.videoH
            var r = Rational(16, 9)
            if (w > 0 && h > 0) {
                val ratio = w.toFloat() / h.toFloat()
                r = when {
                    ratio > 2.39f -> Rational(239, 100)
                    ratio < 0.5f -> Rational(1, 2)
                    else -> Rational(w, h)
                }
            }
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(r).build())
        } catch (e: Throwable) {
            Logger.e("Player", "PiP acilamadi", e)
            model.toast("Resim içinde resim açılamadı", true)
        }
    }

    override fun pickSubtitle() {
        subPicker.launch(arrayOf("*/*"))
    }

    override fun setBrightness(f: Float) {
        val lp = window.attributes
        lp.screenBrightness = f.coerceIn(0.01f, 1f)
        window.attributes = lp
    }

    override fun getBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Throwable) {
            0.5f
        }
    }

    override fun setVolume(f: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (f.coerceIn(0f, 1f) * max).roundToInt(), 0)
    }

    override fun getVolume(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0f
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    override fun toggleOrientation() {
        requestedOrientation = if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun close() {
        finish()
    }

    // ---- yasam dongusu
    private fun hideBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        hideBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (::model.isInitialized && P.b("kp_pip") && model.playing && !model.touchLocked) enterPip()
    }

    override fun onStop() {
        super.onStop()
        if (::model.isInitialized) {
            saveResume()
            if (!P.b("kp_bg_audio") && !isInPictureInPictureMode) model.player.pause()
        }
    }

    override fun onDestroy() {
        if (::model.isInitialized) {
            saveResume()
            model.releaseBoost()
            model.player.release()
        }
        super.onDestroy()
    }
}
