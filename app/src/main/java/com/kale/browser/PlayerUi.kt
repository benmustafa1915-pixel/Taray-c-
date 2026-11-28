@file:OptIn(UnstableApi::class)

package com.kale.browser

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------- izler

/** Kalite / ses / altyazi menusu satiri. */
class TrackOpt(
    val label: String,
    val group: Tracks.Group,
    val index: Int,
    val selected: Boolean,
    val sortKey: Int
)

fun trackOpts(t: Tracks, type: Int): List<TrackOpt> {
    val out = ArrayList<TrackOpt>()
    var n = 0
    for (g in t.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            n++
            var key = 0
            val label: String
            if (type == C.TRACK_TYPE_VIDEO) {
                val h = f.height
                val kb = if (f.bitrate > 0) f.bitrate / 1000 else 0
                label = if (h > 0) {
                    if (kb > 0) "${h}p  ·  $kb kb/sn" else "${h}p"
                } else {
                    "Kalite $n"
                }
                key = h * 1000 + kb.coerceAtMost(999)
            } else {
                val lang = f.language
                val langName = if (!lang.isNullOrBlank() && lang != "und") {
                    java.util.Locale(lang).getDisplayLanguage(java.util.Locale("tr"))
                } else {
                    ""
                }
                val base = f.label ?: (if (langName.isNotBlank()) langName else null)
                    ?: (if (type == C.TRACK_TYPE_AUDIO) "Ses $n" else "Altyazı $n")
                label = base
            }
            out.add(TrackOpt(label, g, i, g.isTrackSelected(i), key))
        }
    }
    return if (type == C.TRACK_TYPE_VIDEO) out.sortedByDescending { it.sortKey } else out
}

// ---------------------------------------------------------------- yardimcilar

fun fmtTime(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val sec = s % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun fmtSpeed(f: Float): String {
    val r = (f * 100f).roundToInt() / 100f
    return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
}

private fun speedList(): List<Float> {
    val l = P.s("kp_speed_list").split(',').mapNotNull { it.trim().toFloatOrNull() }.filter { it in 0.1f..8f }
    return if (l.isEmpty()) listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f) else l
}

/** Hazir profil + otomatik 'dusuk cozunurluk' kurali (kendi ayarlarim secili degilse). */
private fun effectiveVf(m: PlayerModel): VF {
    var v = VideoProfiles.current()
    if (P.b("vf_enabled") && P.b("vf_auto_low") && m.videoH in 1..720 && P.s("vf_profile") != "custom") {
        v = VideoProfiles.preset("fix_low_res")
    }
    return v
}

private fun hueMatrix(deg: Float): ColorMatrix {
    val rad = Math.toRadians(deg.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val lr = 0.213f
    val lg = 0.715f
    val lb = 0.072f
    return ColorMatrix(
        floatArrayOf(
            lr + c * (1f - lr) + s * (-lr), lg + c * (-lg) + s * (-lg), lb + c * (-lb) + s * (1f - lb), 0f, 0f,
            lr + c * (-lr) + s * 0.143f, lg + c * (1f - lg) + s * 0.140f, lb + c * (-lb) + s * (-0.283f), 0f, 0f,
            lr + c * (-lr) + s * (-(1f - lr)), lg + c * (-lg) + s * lg, lb + c * (1f - lb) + s * lb, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )
}

/**
 * Parlaklik, kontrast, doygunluk, sicaklik, ton, r/g/b kanal ve mavi isik azaltma.
 * NOT: gama ve netlik (sharp) ColorMatrix ile yapilamaz; bunlar sadece sayfa ici katmanda (kale.js) calisir.
 */
private fun buildMatrix(v: VF): ColorMatrix? {
    if (!v.on) return null
    val neutral = v.b == 1f && v.c == 1f && v.s == 1f && v.temp == 0f && v.hue == 0f &&
        v.r == 1f && v.gg == 1f && v.bb == 1f && v.blue == 0f
    if (neutral) return null
    val m = ColorMatrix()
    m.setSaturation(v.s)
    if (v.hue != 0f) m.postConcat(hueMatrix(v.hue))
    val rg = v.r * (1f + v.temp / 3f)
    val gg = v.gg * (1f - v.blue / 6f)
    val bg = v.bb * (1f - v.temp / 3f) * (1f - v.blue / 2f)
    m.postConcat(
        ColorMatrix(
            floatArrayOf(
                rg, 0f, 0f, 0f, 0f,
                0f, gg, 0f, 0f, 0f,
                0f, 0f, bg, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    val sc = v.c * v.b
    val t = 255f * 0.5f * (1f - v.c) * v.b
    m.postConcat(
        ColorMatrix(
            floatArrayOf(
                sc, 0f, 0f, 0f, t,
                0f, sc, 0f, 0f, t,
                0f, 0f, sc, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return m
}

private fun applyFilter(v: PlayerView, f: VF) {
    val tv = v.videoSurfaceView as? TextureView ?: return
    val mx = buildMatrix(f)
    if (mx == null) {
        tv.setLayerPaint(null)
    } else {
        val p = Paint()
        p.colorFilter = ColorMatrixColorFilter(mx)
        tv.setLayerPaint(p)
    }
}

private fun applySubtitleStyle(v: PlayerView) {
    val sv = v.subtitleView ?: return
    sv.setApplyEmbeddedStyles(false)
    sv.setApplyEmbeddedFontSizes(false)
    sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * P.i("kp_sub_size") / 100f)
    val fg = when (P.s("kp_sub_color")) {
        "yellow" -> 0xFFFFEB3B.toInt()
        "cyan" -> 0xFF4DD0E1.toInt()
        else -> 0xFFFFFFFF.toInt()
    }
    sv.setStyle(
        CaptionStyleCompat(
            fg, 0x00000000, 0x00000000, CaptionStyleCompat.EDGE_TYPE_OUTLINE, 0xFF000000.toInt(), null
        )
    )
}

// ---------------------------------------------------------------- ana ekran

@Composable
fun PlayerScreen(model: PlayerModel, host: PlayerHost) {
    val m = model

    LaunchedEffect(m) {
        while (true) {
            m.tick()
            delay(250L)
        }
    }

    LaunchedEffect(m.controls, m.lastTouch, m.playing, m.panel, m.scrubbing) {
        if (m.controls && m.playing && m.panel == null && !m.scrubbing) {
            delay(P.i("kp_hide_sec") * 1000L)
            m.controls = false
        }
    }

    val boost = P.i("kp_boost")
    LaunchedEffect(boost) { m.applyBoost() }

    LaunchedEffect(m.osdStamp) {
        if (m.osd != null) {
            delay(1000L)
            m.osd = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurface(m)

        if (!m.inPip) {
            if (m.touchLocked) {
                LockedLayer(m)
            } else {
                GestureLayer(m, host)
                if (m.controls) Controls(m, host)
                PanelHost(m, host)
            }

            val osd = m.osd
            if (osd != null) {
                Text(
                    osd,
                    color = Color.White,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (m.buffering && m.error == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }

            val err = m.error
            if (err != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xCC000000))
                        .pointerInput(Unit) { detectTapGestures(onTap = { }) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp).widthIn(max = 420.dp)
                    ) {
                        Text(err, color = Color.White, textAlign = TextAlign.Center, fontSize = 15.sp)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { m.retry() }) { Text("Yeniden dene") }
                            TextButton(onClick = { host.close() }) { Text("Kapat", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSurface(m: PlayerModel) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val v = LayoutInflater.from(ctx).inflate(R.layout.player_view, null, false) as PlayerView
            v.player = m.player
            v
        },
        update = { v ->
            v.resizeMode = when (P.s("vf_aspect")) {
                "fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            val z = P.i("vf_zoom") / 100f
            v.scaleX = z
            v.scaleY = z
            applySubtitleStyle(v)
            applyFilter(v, effectiveVf(m))
        }
    )
}

// ---------------------------------------------------------------- hareketler

private class GState {
    var justFast = false
    var fast = false
    var prevSpeed = 1f
    var dragging = false
    var axis = 0 // 0 belirsiz, 1 dikey, 2 yatay, 3 yok say
    var accX = 0f
    var accY = 0f
    var startX = 0f
    var startY = 0f
    var zone = "off"
    var level = 0f
    var seekStart = 0L
    var seekTarget = 0L
}

private fun zoneId(x: Float, y: Float, w: Float, h: Float): String {
    val edge = w * P.i("vl_edge") / 100f
    val a = P.s("vl_zone_a")
    val b = P.s("vl_zone_b")
    return when (P.s("vl_zone_layout")) {
        "right" -> if (x > w - edge) (if (y < h / 2f) a else b) else "off"
        "left" -> if (x < edge) (if (y < h / 2f) a else b) else "off"
        else -> if (x < edge) a else if (x > w - edge) b else "off"
    }
}

@Composable
private fun GestureLayer(m: PlayerModel, host: PlayerHost) {
    val scope = rememberCoroutineScope()
    val lpTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    val g = remember { GState() }

    fun stopFast() {
        if (g.fast) {
            g.fast = false
            m.player.setPlaybackSpeed(g.prevSpeed)
        }
    }

    // Sira onemli: dokunma algilayici dis, surukleme algilayici ic katmanda.
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        g.justFast = false
                        var job: Job? = null
                        if (P.b("vl_longpress")) {
                            job = scope.launch {
                                delay(lpTimeout)
                                if (!g.dragging && !g.fast) {
                                    g.prevSpeed = m.speed
                                    val rate = P.s("vl_lp_rate").toFloatOrNull() ?: 2f
                                    m.player.setPlaybackSpeed(rate)
                                    g.fast = true
                                    g.justFast = true
                                    m.toast("${fmtSpeed(rate)}x hızlı oynatma")
                                }
                            }
                        }
                        tryAwaitRelease()
                        job?.cancel()
                        stopFast()
                    },
                    onTap = {
                        if (!g.justFast) {
                            m.controls = !m.controls
                            m.touch()
                        }
                        g.justFast = false
                    },
                    onDoubleTap = { off ->
                        val w = size.width.toFloat()
                        val key = when {
                            off.x < w / 3f -> "vl_dt_left"
                            off.x > w * 2f / 3f -> "vl_dt_right"
                            else -> "vl_dt_center"
                        }
                        when (P.s(key)) {
                            "seek_back" -> m.seekBy(-P.i("vl_seek_back") * 1000L)
                            "seek_fwd" -> m.seekBy(P.i("vl_seek_fwd") * 1000L)
                            "play_pause" -> m.togglePlay()
                            "fullscreen" -> m.cycleAspect()
                            else -> { }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { off ->
                        stopFast()
                        g.dragging = true
                        g.axis = 0
                        g.accX = 0f
                        g.accY = 0f
                        g.startX = off.x
                        g.startY = off.y
                    },
                    onDragEnd = {
                        if (g.axis == 2) m.player.seekTo(g.seekTarget)
                        g.dragging = false
                        g.axis = 0
                    },
                    onDragCancel = {
                        g.dragging = false
                        g.axis = 0
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        g.accX += amount.x
                        g.accY += amount.y
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        var decided = false
                        if (g.axis == 0 && (abs(g.accX) > 12f || abs(g.accY) > 12f)) {
                            decided = true
                            if (abs(g.accY) > abs(g.accX)) {
                                g.zone = zoneId(g.startX, g.startY, w, h)
                                if (g.zone == "off") {
                                    g.axis = 3
                                } else {
                                    g.axis = 1
                                    g.level = when (g.zone) {
                                        "bright" -> host.getBrightness()
                                        "volume" -> host.getVolume()
                                        else -> m.speed
                                    }
                                }
                            } else {
                                if (P.b("vl_hswipe") && m.dur > 0L) {
                                    g.axis = 2
                                    g.seekStart = m.player.currentPosition
                                } else {
                                    g.axis = 3
                                }
                            }
                        }
                        if (g.axis == 1) {
                            val dy = if (decided) g.accY else amount.y
                            val delta = -dy / h
                            when (g.zone) {
                                "bright" -> {
                                    g.level = (g.level + delta * 1.2f).coerceIn(0.01f, 1f)
                                    host.setBrightness(g.level)
                                    m.toast("Parlaklık %" + (g.level * 100f).roundToInt())
                                }
                                "volume" -> {
                                    g.level = (g.level + delta * 1.2f).coerceIn(0f, 1f)
                                    host.setVolume(g.level)
                                    m.toast("Ses %" + (g.level * 100f).roundToInt())
                                }
                                "speed" -> {
                                    g.level = (g.level + delta * 3f).coerceIn(0.25f, 4f)
                                    val s = (g.level * 20f).roundToInt() / 20f
                                    if (s != m.speed) m.changeSpeed(s)
                                    m.toast("Hız " + fmtSpeed(s) + "x")
                                }
                            }
                        } else if (g.axis == 2) {
                            val perScreen = P.i("vl_hsens") * 20_000f
                            val target = (g.seekStart + (g.accX / w) * perScreen).toLong().coerceIn(0L, m.dur)
                            g.seekTarget = target
                            val dSec = (target - g.seekStart) / 1000L
                            m.toast(fmtTime(target) + "  (" + (if (dSec >= 0L) "+" else "-") + abs(dSec) + " sn)", true)
                        }
                    }
                )
            }
    )
}

@Composable
private fun LockedLayer(m: PlayerModel) {
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    m.controls = !m.controls
                    m.touch()
                })
            }
    ) {
        if (m.controls) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(24.dp)
                    .size(56.dp)
                    .background(Color(0x99000000), CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { m.toast("Kilidi açmak için basılı tut", true) },
                            onLongPress = {
                                m.touchLocked = false
                                m.controls = true
                                m.touch()
                                m.toast("Dokunmatik kilit kapandı", true)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Lock, contentDescription = "Kilidi aç", tint = Color.White)
            }
        }
    }
}

// ---------------------------------------------------------------- kontroller

@Composable
private fun IconBtn(icon: ImageVector, desc: String, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick = { onClick() }) {
        Icon(icon, contentDescription = desc, tint = tint)
    }
}

@Composable
private fun SeekBtn(back: Boolean, secs: Int, onClick: () -> Unit) {
    IconButton(onClick = { onClick() }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.Replay,
                contentDescription = if (back) "Geri sar" else "İleri sar",
                tint = Color.White,
                modifier = if (back) Modifier.size(38.dp) else Modifier.size(38.dp).scale(-1f, 1f)
            )
            Text("$secs", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlayBtn(m: PlayerModel) {
    IconButton(
        onClick = {
            m.togglePlay()
            m.touch()
        },
        modifier = Modifier.size(64.dp).background(Color.White, CircleShape)
    ) {
        Icon(
            if (m.ended) Icons.Default.Replay else if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = "Oynat / duraklat",
            tint = Color.Black,
            modifier = Modifier.size(36.dp)
        )
    }
}

@Composable
private fun LabelBtn(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = { onClick() }).padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 10.sp)
    }
}

@Composable
private fun Controls(m: PlayerModel, host: PlayerHost) {
    val theme = P.s("kp_theme")
    val accent = when (theme) {
        "youtube" -> Color(0xFFFF2D2D)
        "cinema" -> Color(0xFFFFD7A0)
        else -> MaterialTheme.colorScheme.primary
    }
    val backSecs = P.i("vl_seek_back")
    val fwdSecs = P.i("vl_seek_fwd")
    val abActive = m.aMs >= 0L
    val abText = if (m.bMs >= 0L) "A-B" else if (abActive) "A-" else "A-B"

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        // ---- ust cubuk
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(
                if (theme == "youtube") Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.ArrowBack,
                "Geri"
            ) {
                if (theme == "youtube" && P.b("kp_pip")) host.enterPip() else host.close()
            }
            Text(
                m.title,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            )
            when (theme) {
                "classic" -> {
                    IconBtn(Icons.Default.Lock, "Dokunmatik kilit") { m.lockTouch() }
                    IconBtn(Icons.Default.Timer, "Uyku zamanlayıcısı") { m.panel = "sleep" }
                    Text(
                        abText,
                        color = if (abActive) accent else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .clickable {
                                m.cycleAB()
                                m.touch()
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                    IconBtn(Icons.Default.AspectRatio, "Görüntü oranı") {
                        m.cycleAspect()
                        m.touch()
                    }
                    IconBtn(Icons.Default.BrightnessMedium, "Görüntü ayarları") { m.panel = "display" }
                    IconBtn(Icons.Default.Speed, "Hız") { m.panel = "speed" }
                    IconBtn(Icons.Default.Subtitles, "Altyazı") { m.panel = "subs" }
                }
                "youtube" -> {
                    IconBtn(Icons.Default.Subtitles, "Altyazı") { m.panel = "subs" }
                    IconBtn(Icons.Default.Settings, "Ayarlar") { m.panel = "main" }
                }
                else -> {
                    if (P.b("kp_pip")) {
                        IconBtn(Icons.Default.PictureInPictureAlt, "Resim içinde resim") { host.enterPip() }
                    }
                    IconBtn(Icons.Default.Lock, "Dokunmatik kilit") { m.lockTouch() }
                }
            }
        }

        // ---- orta
        if (theme != "cinema") {
            Row(
                Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (theme == "classic") {
                    IconBtn(Icons.Default.SkipPrevious, "Başa dön") {
                        m.player.seekTo(0L)
                        m.touch()
                    }
                }
                SeekBtn(true, backSecs) {
                    m.seekBy(-backSecs * 1000L)
                    m.touch()
                }
                PlayBtn(m)
                SeekBtn(false, fwdSecs) {
                    m.seekBy(fwdSecs * 1000L)
                    m.touch()
                }
                if (theme == "classic") {
                    IconBtn(Icons.Default.SkipNext, "Sonraki (yok)", Color(0x44FFFFFF)) { }
                }
            }
        }

        // ---- alt
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = 16.dp)
                .padding(bottom = 4.dp)
        ) {
            val shown = if (m.scrubbing) (m.scrub * m.dur).toLong() else m.pos
            Slider(
                value = if (m.scrubbing) m.scrub else if (m.dur > 0L) (m.pos.toFloat() / m.dur).coerceIn(0f, 1f) else 0f,
                onValueChange = {
                    m.scrubbing = true
                    m.scrub = it
                    m.touch()
                },
                onValueChangeFinished = {
                    if (m.dur > 0L) m.player.seekTo((m.scrub * m.dur).toLong())
                    m.scrubbing = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color(0x55FFFFFF)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val right = if (m.dur <= 0L) "Canlı" else if (P.b("kp_remaining")) "-" + fmtTime(m.dur - shown) else fmtTime(m.dur)
                Text(
                    fmtTime(shown) + "  ·  " + right,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                if (theme != "cinema") {
                    IconBtn(Icons.Default.Settings, "Ayarlar") { m.panel = "main" }
                }
            }
            if (theme == "cinema") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LabelBtn(Icons.Default.Subtitles, "Altyazı") { m.panel = "subs" }
                    LabelBtn(Icons.Default.FastRewind, "Geri") {
                        m.seekBy(-backSecs * 1000L)
                        m.touch()
                    }
                    LabelBtn(Icons.Default.Audiotrack, "Ses") { m.panel = "audio" }
                    LabelBtn(
                        if (m.ended) Icons.Default.Replay else if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (m.playing) "Duraklat" else "Oynat"
                    ) {
                        m.togglePlay()
                        m.touch()
                    }
                    LabelBtn(Icons.Default.FastForward, "İleri") {
                        m.seekBy(fwdSecs * 1000L)
                        m.touch()
                    }
                    LabelBtn(Icons.Default.Repeat, abText, if (abActive) accent else Color.White) {
                        m.cycleAB()
                        m.touch()
                    }
                    LabelBtn(Icons.Default.Speed, "Hız") { m.panel = "speed" }
                    LabelBtn(Icons.Default.Settings, "Ayarlar") { m.panel = "main" }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- paneller

private fun panelTitle(p: String): String = when (p) {
    "main" -> "Ayarlar"
    "quality" -> "Kalite"
    "speed" -> "Oynatma hızı"
    "audio" -> "Ses izi"
    "subs" -> "Altyazı"
    "sleep" -> "Uyku zamanlayıcısı"
    "display" -> "Görüntü ayarları"
    "aspect" -> "Görüntü oranı"
    "boost" -> "Ses yükseltme"
    else -> ""
}

@Composable
private fun PanelRow(label: String, value: String = "", selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = { onClick() })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(value, color = Color(0xFFBBBBBB), fontSize = 14.sp)
        }
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Seçili",
                tint = Color.White,
                modifier = Modifier.padding(start = 8.dp).size(18.dp)
            )
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = Color(0xFFBBBBBB), fontSize = 14.sp)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text,
        color = Color(0xFF9AA0A6),
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

@Composable
private fun PanelHost(m: PlayerModel, host: PlayerHost) {
    val p = m.panel ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x77000000))
            .pointerInput(Unit) { detectTapGestures(onTap = { m.panel = null }) }
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures(onTap = { }) },
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            color = Color(0xF0202124)
        ) {
            Column(Modifier.heightIn(max = 300.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (p != "main") {
                        Text(
                            "‹ Ayarlar",
                            color = Color(0xFFBBBBBB),
                            fontSize = 14.sp,
                            modifier = Modifier
                                .clickable { m.panel = "main" }
                                .padding(end = 12.dp, top = 12.dp, bottom = 12.dp)
                        )
                    }
                    Text(
                        panelTitle(p),
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    IconBtn(Icons.Default.Close, "Kapat") { m.panel = null }
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (p) {
                        "main" -> MainPanel(m, host)
                        "quality" -> QualityPanel(m)
                        "speed" -> SpeedPanel(m)
                        "audio" -> AudioPanel(m)
                        "subs" -> SubsPanel(m, host)
                        "sleep" -> SleepPanel(m)
                        "display" -> DisplayPanel(m)
                        "aspect" -> AspectPanel()
                        "boost" -> BoostPanel()
                    }
                }
            }
        }
    }
}

@Composable
private fun MainPanel(m: PlayerModel, host: PlayerHost) {
    val qLabel = if (m.videoOverride) {
        "${m.videoH}p"
    } else if (P.b("kp_max_quality")) {
        "En yüksek" + (if (m.videoH > 0) " (${m.videoH}p)" else "")
    } else {
        "Otomatik"
    }
    val aSel = trackOpts(m.tracks, C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label ?: "-"
    val sSel = if (m.subsOff) {
        "Kapalı"
    } else {
        trackOpts(m.tracks, C.TRACK_TYPE_TEXT).firstOrNull { it.selected }?.label ?: "Kapalı"
    }
    val sleepLabel = if (m.sleepEnd > 0L) {
        ((m.sleepEnd - System.currentTimeMillis()) / 60000L + 1L).toString() + " dk"
    } else {
        "Kapalı"
    }
    val aspect = when (P.s("vf_aspect")) {
        "fill" -> "Doldur"
        "stretch" -> "Uzat"
        else -> "Sığdır"
    }
    val abLabel = if (m.bMs >= 0L) "Açık" else if (m.aMs >= 0L) "A işaretli" else "Kapalı"

    PanelRow("Kalite", qLabel) { m.panel = "quality" }
    PanelRow("Oynatma hızı", fmtSpeed(m.speed) + "x") { m.panel = "speed" }
    PanelRow("Ses izi", aSel) { m.panel = "audio" }
    PanelRow("Altyazı", sSel) { m.panel = "subs" }
    PanelRow("Altyazı dosyası yükle") {
        m.panel = null
        host.pickSubtitle()
    }
    PanelRow("Uyku zamanlayıcısı", sleepLabel) { m.panel = "sleep" }
    PanelRow("Görüntü ayarları") { m.panel = "display" }
    PanelRow("Görüntü oranı", aspect) { m.panel = "aspect" }
    PanelRow("Ses yükseltme", "%" + P.i("kp_boost")) { m.panel = "boost" }
    PanelRow("A-B döngü", abLabel) {
        m.cycleAB()
    }
    PanelRow("Kare kare ileri") { m.frameStep() }
    PanelRow("Yönü değiştir") { host.toggleOrientation() }
    if (P.b("kp_pip")) {
        PanelRow("Resim içinde resim") {
            m.panel = null
            host.enterPip()
        }
    }
    PanelRow("Dokunmatik kilit") {
        m.panel = null
        m.lockTouch()
    }
}

@Composable
private fun QualityPanel(m: PlayerModel) {
    val opts = trackOpts(m.tracks, C.TRACK_TYPE_VIDEO)
    PanelRow(
        if (P.b("kp_max_quality")) "Otomatik (en yüksek)" else "Otomatik",
        selected = !m.videoOverride
    ) {
        m.selectVideo(null)
    }
    for (o in opts) {
        PanelRow(o.label, selected = m.videoOverride && o.selected) {
            m.selectVideo(o)
        }
    }
    if (opts.isEmpty()) Caption("Bu videoda seçilebilir kalite yok.")
}

@Composable
private fun SpeedPanel(m: PlayerModel) {
    for (s in speedList()) {
        PanelRow(fmtSpeed(s) + "x", selected = abs(m.speed - s) < 0.01f) {
            m.changeSpeed(s)
        }
    }
    SliderRow("Özel hız", fmtSpeed(m.speed) + "x", m.speed, 0.25f..4f) {
        m.changeSpeed((it * 20f).roundToInt() / 20f)
    }
}

@Composable
private fun AudioPanel(m: PlayerModel) {
    val opts = trackOpts(m.tracks, C.TRACK_TYPE_AUDIO)
    for (o in opts) {
        PanelRow(o.label, selected = o.selected) { m.selectAudio(o) }
    }
    if (opts.isEmpty()) Caption("Ek ses izi yok.")
}

@Composable
private fun SubsPanel(m: PlayerModel, host: PlayerHost) {
    val opts = trackOpts(m.tracks, C.TRACK_TYPE_TEXT)
    PanelRow("Kapalı", selected = m.subsOff) { m.selectText(null) }
    for (o in opts) {
        PanelRow(o.label, selected = !m.subsOff && o.selected) { m.selectText(o) }
    }
    PanelRow("Dosyadan yükle...") {
        m.panel = null
        host.pickSubtitle()
    }
    Caption("Boyut ve renk: Ayarlar > Kale Oynatıcı.")
}

@Composable
private fun SleepPanel(m: PlayerModel) {
    PanelRow("Kapalı", selected = m.sleepEnd == 0L) {
        m.sleepEnd = 0L
        m.toast("Uyku zamanlayıcısı kapandı", true)
    }
    for (min in listOf(10, 15, 30, 45, 60, 90)) {
        PanelRow("$min dakika") {
            m.sleepEnd = System.currentTimeMillis() + min * 60_000L
            m.toast("Uyku zamanlayıcısı: $min dk", true)
            m.panel = null
        }
    }
}

@Composable
private fun DisplayPanel(m: PlayerModel) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Görüntü filtreleri", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = P.b("vf_enabled"), onCheckedChange = { P.setB("vf_enabled", it) })
    }
    val profiles = (Reg.byKey["vf_profile"] as? SChoice)?.options ?: emptyList()
    val cur = P.s("vf_profile")
    for ((id, label) in profiles) {
        PanelRow(label, selected = cur == id) {
            P.setS("vf_profile", id)
            if (id != "off" && !P.b("vf_enabled")) P.setB("vf_enabled", true)
        }
    }
    SliderRow("Parlaklık", "%" + P.i("vf_brightness"), P.i("vf_brightness").toFloat(), 50f..200f) {
        m.ensureCustom()
        P.setI("vf_brightness", it.roundToInt())
    }
    SliderRow("Kontrast", "%" + P.i("vf_contrast"), P.i("vf_contrast").toFloat(), 50f..200f) {
        m.ensureCustom()
        P.setI("vf_contrast", it.roundToInt())
    }
    SliderRow("Doygunluk", "%" + P.i("vf_saturation"), P.i("vf_saturation").toFloat(), 0f..250f) {
        m.ensureCustom()
        P.setI("vf_saturation", it.roundToInt())
    }
    SliderRow("Renk sıcaklığı", P.i("vf_temp").toString(), P.i("vf_temp").toFloat(), -100f..100f) {
        m.ensureCustom()
        P.setI("vf_temp", it.roundToInt())
    }
    SliderRow("Mavi ışık azaltma", "%" + P.i("vf_blue"), P.i("vf_blue").toFloat(), 0f..100f) {
        m.ensureCustom()
        P.setI("vf_blue", it.roundToInt())
    }
    Caption("Gama ve netlik sayfa içi katmanda çalışır. Kale Oynatıcı renk ayarlarını uygular.")
}

@Composable
private fun AspectPanel() {
    val cur = P.s("vf_aspect")
    PanelRow("Sığdır", selected = cur == "fit") { P.setS("vf_aspect", "fit") }
    PanelRow("Doldur (kenarlar kırpılır)", selected = cur == "fill") { P.setS("vf_aspect", "fill") }
    PanelRow("Uzat (görüntü bozulur)", selected = cur == "stretch") { P.setS("vf_aspect", "stretch") }
    SliderRow("Yakınlaştırma", "%" + P.i("vf_zoom"), P.i("vf_zoom").toFloat(), 100f..300f) {
        P.setI("vf_zoom", it.roundToInt())
    }
}

@Composable
private fun BoostPanel() {
    SliderRow("Ses yükseltme", "%" + P.i("kp_boost"), P.i("kp_boost").toFloat(), 100f..300f) {
        P.setI("kp_boost", it.roundToInt())
    }
    Caption("100'ün üstü sesi dijital olarak yükseltir, yüksek değerlerde bozulma olabilir.")
}
