package com.kale.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.BaseColumns
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class DlStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

/** Indirme istegi. contentLength sadece ipucudur, gercek boyut sunucudan okunur. */
data class DlRequest(
    val url: String,
    val fileName: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val mime: String? = null,
    val contentLength: Long = -1L
)

class DlItem(
    val id: String,
    val url: String,
    fileName: String,
    val referer: String?,
    val userAgent: String?,
    cookie: String?,
    mime: String?,
    val createdAt: Long,
    val isPrivate: Boolean,
    category: String,
    val nameGuessed: Boolean
) {
    // ---- Arayuzun izledigi durum alanlari
    var fileName by mutableStateOf(fileName)
    var category by mutableStateOf(category)
    var status by mutableStateOf(DlStatus.QUEUED)
    var total by mutableLongStateOf(-1L)
    var downloaded by mutableLongStateOf(0L)
    var speedBps by mutableLongStateOf(0L)
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    var location by mutableStateOf<String?>(null)
    var missing by mutableStateOf(false)

    // ---- Motor alanlari
    var cookie: String? = cookie
    var mime: String? = mime
    var rangeOk: Boolean = false
    var partStart: LongArray = LongArray(0)
    var partEnd: LongArray = LongArray(0)
    var partDone: LongArray = LongArray(0)

    @Volatile var stop: Boolean = false
    @Volatile var finalizing: Boolean = false
    @Volatile var force: Boolean = false
    @Volatile var failure: Throwable? = null
    @Volatile var rangeLost: Boolean = false
    @Volatile var noRange: Boolean = false
    @Volatile var resolved: String? = null
    var lastD: Long = 0L
    var lastT: Long = 0L

    private val conns = ArrayList<HttpURLConnection>()

    val halt: Boolean get() = stop || failure != null || rangeLost

    fun sumDone(): Long = synchronized(this) { partDone.sum() }

    fun addBytes(idx: Int, n: Int) {
        synchronized(this) { partDone[idx] += n.toLong() }
    }

    fun register(c: HttpURLConnection) {
        synchronized(conns) { conns.add(c) }
        if (stop) {
            try { c.disconnect() } catch (ignored: Throwable) {}
        }
    }

    fun unregister(c: HttpURLConnection) {
        synchronized(conns) { conns.remove(c) }
    }

    fun disconnectAll() {
        val copy = synchronized(conns) { ArrayList(conns) }
        for (c in copy) {
            try { c.disconnect() } catch (ignored: Throwable) {}
        }
    }
}

private class DlHttpFail(val code: Int) : IOException("HTTP $code")
private class DlRangeLost : IOException("Sunucu parçalı indirmeyi desteklemiyor")
private class DlLowSpace : IOException("Yeterli boş alan yok")

object Downloads {
    private const val TAG = "Downloads"
    const val NOTIF_ID = 4101
    private const val CH_PROGRESS = "kale_dl_progress"
    private const val CH_QUIET = "kale_dl_quiet"
    private const val CH_DONE = "kale_dl_done"
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    val items = mutableStateListOf<DlItem>()

    private lateinit var appCtx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ctl = Any()
    private val persistLock = Any()
    private val jobs = HashMap<String, Job>()
    private val tickerOn = AtomicBoolean(false)
    private var lastServiceTry = 0L

    @Volatile
    internal var service: DownloadService? = null

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    // =====================================================================
    // Baslatma ve kalicilik
    // =====================================================================

    fun init(app: Context) {
        if (::appCtx.isInitialized) return
        appCtx = app.applicationContext
        try {
            val nm = appCtx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_PROGRESS, "İndirme ilerlemesi", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_QUIET, "İndirme (sessiz)", NotificationManager.IMPORTANCE_MIN))
            nm.createNotificationChannel(NotificationChannel(CH_DONE, "İndirme sonuçları", NotificationManager.IMPORTANCE_DEFAULT))
        } catch (t: Throwable) {
            Logger.e(TAG, "Bildirim kanalı oluşturulamadı", t)
        }
        load()
    }

    private fun jsonFile() = File(appCtx.filesDir, "downloads.json")

    private fun load() {
        try {
            val f = jsonFile()
            if (!f.exists()) return
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val d = fromJson(arr.getJSONObject(i)) ?: continue
                items.add(d)
            }
        } catch (t: Throwable) {
            Logger.e(TAG, "İndirme listesi okunamadı", t)
        }
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun fromJson(o: JSONObject): DlItem? {
        return try {
            val d = DlItem(
                id = o.getString("id"),
                url = o.getString("url"),
                fileName = o.optString("fileName", "indirme"),
                referer = o.str("referer"),
                userAgent = o.str("userAgent"),
                cookie = o.str("cookie"),
                mime = o.str("mime"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                isPrivate = o.optBoolean("isPrivate", false),
                category = o.optString("category", "Diğer"),
                nameGuessed = o.optBoolean("nameGuessed", false)
            )
            val st = try { DlStatus.valueOf(o.optString("status", "PAUSED")) } catch (ignored: Throwable) { DlStatus.PAUSED }
            d.status = if (st == DlStatus.RUNNING || st == DlStatus.QUEUED) DlStatus.PAUSED else st
            d.total = o.optLong("total", -1L)
            d.downloaded = o.optLong("downloaded", 0L)
            d.rangeOk = o.optBoolean("rangeOk", false)
            d.error = o.str("error")
            d.location = o.str("location")
            d.partStart = longArr(o.optJSONArray("partStart"))
            d.partEnd = longArr(o.optJSONArray("partEnd"))
            d.partDone = longArr(o.optJSONArray("partDone"))
            if (d.partDone.size != d.partStart.size || d.partEnd.size != d.partStart.size) {
                d.partStart = LongArray(0); d.partEnd = LongArray(0); d.partDone = LongArray(0)
            }
            if (d.status != DlStatus.DONE) d.downloaded = d.partDone.sum()
            d
        } catch (t: Throwable) {
            Logger.e(TAG, "Kayıt atlandı", t)
            null
        }
    }

    private fun longArr(a: JSONArray?): LongArray {
        if (a == null) return LongArray(0)
        return LongArray(a.length()) { a.getLong(it) }
    }

    private fun toJson(d: DlItem): JSONObject {
        val o = JSONObject()
        o.put("id", d.id); o.put("url", d.url); o.put("fileName", d.fileName)
        o.put("referer", d.referer ?: JSONObject.NULL)
        o.put("userAgent", d.userAgent ?: JSONObject.NULL)
        o.put("cookie", d.cookie ?: JSONObject.NULL)
        o.put("mime", d.mime ?: JSONObject.NULL)
        o.put("createdAt", d.createdAt); o.put("isPrivate", d.isPrivate)
        o.put("category", d.category); o.put("nameGuessed", d.nameGuessed)
        o.put("status", d.status.name); o.put("total", d.total); o.put("downloaded", d.downloaded)
        o.put("rangeOk", d.rangeOk)
        o.put("error", d.error ?: JSONObject.NULL)
        o.put("location", d.location ?: JSONObject.NULL)
        synchronized(d) {
            val s = JSONArray(); val e = JSONArray(); val p = JSONArray()
            for (x in d.partStart) s.put(x)
            for (x in d.partEnd) e.put(x)
            for (x in d.partDone) p.put(x)
            o.put("partStart", s); o.put("partEnd", e); o.put("partDone", p)
        }
        return o
    }

    fun persist() {
        val snap = items.toList()
        scope.launch { writeJson(snap) }
    }

    private fun writeJson(list: List<DlItem>) {
        synchronized(persistLock) {
            try {
                val arr = JSONArray()
                for (d in list) arr.put(toJson(d))
                val f = jsonFile()
                val tmp = File(appCtx.filesDir, "downloads.json.tmp")
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(f)) {
                    f.delete()
                    tmp.renameTo(f)
                }
            } catch (t: Throwable) {
                Logger.e(TAG, "İndirme listesi yazılamadı", t)
            }
        }
    }

    // =====================================================================
    // Dis API
    // =====================================================================

    fun enqueue(ctx: Context, req: DlRequest) {
        onMain {
            if (!::appCtx.isInitialized) init(ctx)
            val guessed = req.fileName.isNullOrBlank()
            val raw = req.fileName?.takeIf { it.isNotBlank() } ?: guessFileName(req.url, null, req.mime)
            val name = applyTemplate(raw, req.url)
            val d = DlItem(
                id = UUID.randomUUID().toString(),
                url = req.url.trim(),
                fileName = name,
                referer = req.referer,
                userAgent = req.userAgent,
                cookie = req.cookie,
                mime = req.mime,
                createdAt = System.currentTimeMillis(),
                isPrivate = P.b("dl_private"),
                category = categoryOf(name, req.mime),
                nameGuessed = guessed
            )
            items.add(d)
            persist()
            pump()
        }
    }

    fun enqueueLinks(ctx: Context, urls: List<String>) {
        for (u in urls) {
            val t = u.trim()
            if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
                enqueue(ctx, DlRequest(url = t))
            }
        }
    }

    fun guessFileName(url: String, contentDisposition: String?, mime: String?): String {
        val n = try { URLUtil.guessFileName(url, contentDisposition, mime) } catch (ignored: Throwable) { null }
        return sanitize(n ?: "indirme")
    }

    private val riskyExt = setOf("apk", "xapk", "apks", "exe", "bat", "msi", "scr", "jar", "cmd", "com", "vbs", "apkm")

    fun isRisky(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in riskyExt
    }

    fun activeCount(): Int = items.count { it.status == DlStatus.RUNNING || it.status == DlStatus.QUEUED }

    private fun hasWork(): Boolean = items.any { it.status == DlStatus.RUNNING || it.status == DlStatus.QUEUED }

    // ---- Kullanici eylemleri

    fun pause(d: DlItem) {
        synchronized(ctl) {
            if (d.finalizing) return
            if (d.status == DlStatus.RUNNING || d.status == DlStatus.QUEUED) {
                d.stop = true
                d.disconnectAll()
                d.status = DlStatus.PAUSED
                d.note = null
                d.speedBps = 0L
                d.force = false
            }
        }
        persist()
    }

    fun resume(ctx: Context, d: DlItem) {
        if (!::appCtx.isInitialized) init(ctx)
        synchronized(ctl) {
            if (d.status == DlStatus.RUNNING || d.status == DlStatus.DONE || d.status == DlStatus.QUEUED) {
                if (d.status == DlStatus.QUEUED) d.force = true
            } else {
                if (d.status == DlStatus.CANCELED) resetItem(d)
                d.resolved = null
                d.error = null
                d.note = null
                d.force = true
                d.status = DlStatus.QUEUED
            }
        }
        persist()
        pump()
    }

    fun cancel(d: DlItem) {
        synchronized(ctl) {
            if (d.finalizing) return
            if (d.status == DlStatus.DONE || d.status == DlStatus.CANCELED) return
            d.stop = true
            d.disconnectAll()
            d.status = DlStatus.CANCELED
            d.note = null
            d.speedBps = 0L
        }
        cleanupPart(d)
        persist()
    }

    fun remove(d: DlItem, deleteFile: Boolean) {
        onMain {
            val wasDone = d.status == DlStatus.DONE
            if (!wasDone) {
                synchronized(ctl) {
                    d.stop = true
                    d.disconnectAll()
                    d.status = DlStatus.CANCELED
                }
                cleanupPart(d)
            }
            if (wasDone && deleteFile) scope.launch { deleteFileOf(d) }
            items.remove(d)
            persist()
        }
    }

    fun pauseAll() {
        for (d in items.toList()) pause(d)
    }

    fun resumeAll(ctx: Context) {
        if (!::appCtx.isInitialized) init(ctx)
        synchronized(ctl) {
            for (d in items.toList()) {
                if (d.status == DlStatus.PAUSED) {
                    d.error = null
                    d.note = null
                    d.status = DlStatus.QUEUED
                }
            }
        }
        persist()
        pump()
    }

    /** Biten, hatali ve iptal edilen kayitlari listeden siler (dosyalara dokunmaz). */
    fun clearFinished() {
        onMain {
            val rm = items.filter { it.status == DlStatus.DONE || it.status == DlStatus.FAILED || it.status == DlStatus.CANCELED }
            for (d in rm) {
                if (d.status != DlStatus.DONE) cleanupPart(d)
                items.remove(d)
            }
            persist()
        }
    }

    fun refreshMissing() {
        scope.launch {
            for (d in items.toList()) {
                if (d.status == DlStatus.DONE) d.missing = !fileExists(d)
            }
        }
    }

    fun uriOf(ctx: Context, d: DlItem): Uri? {
        val loc = d.location ?: return null
        return if (loc.startsWith("content://")) {
            Uri.parse(loc)
        } else {
            try {
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(loc))
            } catch (t: Throwable) {
                Logger.e(TAG, "FileProvider uri alınamadı", t)
                null
            }
        }
    }

    fun mimeOf(d: DlItem, name: String = d.fileName): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val byExt = if (ext.isNotEmpty()) MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) else null
        if (byExt != null) return byExt
        val m = d.mime
        if (m != null && m != "application/octet-stream") return m
        return "application/octet-stream"
    }

    fun open(ctx: Context, d: DlItem) {
        onMain {
            val uri = uriOf(ctx, d)
            if (uri == null) {
                Toast.makeText(ctx, "Dosya bulunamadı", Toast.LENGTH_SHORT).show()
                return@onMain
            }
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeOf(d))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.startActivity(i)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(ctx, "Bu dosyayı açacak uygulama yok", Toast.LENGTH_SHORT).show()
            } catch (e: SecurityException) {
                Toast.makeText(ctx, "Dosya açılamadı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun share(ctx: Context, d: DlItem) {
        onMain {
            val uri = uriOf(ctx, d)
            if (uri == null) {
                Toast.makeText(ctx, "Dosya bulunamadı", Toast.LENGTH_SHORT).show()
                return@onMain
            }
            val send = Intent(Intent.ACTION_SEND)
                .setType(mimeOf(d))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                ctx.startActivity(Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Throwable) {
                Toast.makeText(ctx, "Paylaşılamadı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // =====================================================================
    // Kuyruk
    // =====================================================================

    private fun onWifi(): Boolean {
        return try {
            val cm = appCtx.getSystemService(ConnectivityManager::class.java) ?: return true
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (ignored: Throwable) {
            true
        }
    }

    private fun inWindow(): Boolean {
        val from = P.i("dl_schedule_from")
        val to = P.i("dl_schedule_to")
        if (from == to) return true
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (from < to) h in from until to else (h >= from || h < to)
    }

    fun pump() {
        if (!::appCtx.isInitialized) return
        synchronized(ctl) {
            val parallel = P.i("dl_parallel").coerceIn(1, 5)
            val wifiOk = !P.b("dl_wifi_only") || onWifi()
            val winOk = !P.b("dl_schedule_on") || inWindow()
            val waitNote = if (!wifiOk) "Wi-Fi bekleniyor" else "Zaman penceresi bekleniyor"
            var running = items.count { it.status == DlStatus.RUNNING }

            for (d in items.toList()) {
                if (d.status == DlStatus.RUNNING && !d.force && !d.finalizing && (!wifiOk || !winOk)) {
                    d.stop = true
                    d.disconnectAll()
                    d.status = DlStatus.QUEUED
                    d.note = waitNote
                    d.speedBps = 0L
                    running--
                }
            }
            for (d in items.toList()) {
                if (running >= parallel) break
                if (d.status != DlStatus.QUEUED) continue
                if (!d.force && (!wifiOk || !winOk)) {
                    d.note = waitNote
                    continue
                }
                val j = jobs[d.id]
                if (j != null && j.isActive) continue
                startJob(d)
                running++
            }
            if (hasWork()) {
                ensureService()
                ensureTicker()
            }
        }
    }

    private fun startJob(d: DlItem) {
        d.stop = false
        d.failure = null
        d.rangeLost = false
        d.error = null
        d.note = null
        d.status = DlStatus.RUNNING
        d.lastD = d.sumDone()
        d.lastT = SystemClock.elapsedRealtime()
        val job = scope.launch {
            try {
                runDownload(d)
            } catch (t: Throwable) {
                if (!d.stop) fail(d, t)
            } finally {
                synchronized(ctl) { jobs.remove(d.id) }
                if (d.status == DlStatus.CANCELED) cleanupPart(d)
                persist()
                pump()
            }
        }
        jobs[d.id] = job
    }

    private fun ensureService() {
        if (service != null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastServiceTry < 10_000L) return
        lastServiceTry = now
        try {
            ContextCompat.startForegroundService(appCtx, Intent(appCtx, DownloadService::class.java))
        } catch (t: Throwable) {
            Logger.e(TAG, "Servis başlatılamadı (indirme yine de sürer)", t)
        }
    }

    private fun stopService() {
        val s = service ?: return
        onMain {
            try {
                s.stopForeground(Service.STOP_FOREGROUND_REMOVE)
                s.stopSelf()
            } catch (t: Throwable) {
                Logger.e(TAG, "Servis durdurulamadı", t)
            }
        }
    }

    internal fun ensureTicker() {
        if (!tickerOn.compareAndSet(false, true)) return
        scope.launch {
            var n = 0
            try {
                while (true) {
                    delay(1000)
                    n++
                    if (!tick(n)) break
                }
            } finally {
                tickerOn.set(false)
                if (hasWork()) ensureTicker()
            }
        }
    }

    private fun freeBytes(): Long = try { StatFs(appCtx.filesDir.path).availableBytes } catch (ignored: Throwable) { Long.MAX_VALUE }

    private fun tick(n: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        var any = false
        for (d in items.toList()) {
            when (d.status) {
                DlStatus.RUNNING -> {
                    any = true
                    val cur = d.sumDone()
                    val dt = (now - d.lastT).coerceAtLeast(1L)
                    val inst = (cur - d.lastD).coerceAtLeast(0L) * 1000L / dt
                    d.speedBps = if (d.speedBps == 0L) inst else (d.speedBps * 6L + inst * 4L) / 10L
                    d.lastD = cur
                    d.lastT = now
                    d.downloaded = cur
                }
                DlStatus.QUEUED -> any = true
                else -> if (d.speedBps != 0L) d.speedBps = 0L
            }
        }
        val minFree = P.i("dl_min_free_mb") * 1024L * 1024L
        if (minFree > 0L && freeBytes() < minFree) {
            for (d in items.toList()) {
                if (d.status == DlStatus.RUNNING && !d.finalizing) pauseWith(d, "Boş alan yetersiz")
            }
        }
        pump()
        if (n % 5 == 0) persist()
        if (any) {
            service?.refresh()
            return true
        }
        stopService()
        persist()
        return false
    }

    private fun pauseWith(d: DlItem, msg: String) {
        synchronized(ctl) {
            d.stop = true
            d.disconnectAll()
            d.status = DlStatus.PAUSED
            d.error = msg
            d.note = null
            d.speedBps = 0L
        }
    }

    // =====================================================================
    // Indirme isleyicisi
    // =====================================================================

    private fun partFile(d: DlItem): File {
        val dir = File(appCtx.filesDir, "dl")
        dir.mkdirs()
        return File(dir, d.id + ".part")
    }

    private fun resetItem(d: DlItem) {
        synchronized(d) {
            d.partStart = LongArray(0)
            d.partEnd = LongArray(0)
            d.partDone = LongArray(0)
        }
        d.downloaded = 0L
        d.rangeOk = false
        d.resolved = null
        try { partFile(d).delete() } catch (ignored: Throwable) {}
    }

    private fun cleanupPart(d: DlItem) {
        scope.launch {
            var i = 0
            while (jobs[d.id]?.isActive == true && i < 50) {
                delay(100)
                i++
            }
            if (d.status == DlStatus.CANCELED) {
                try { partFile(d).delete() } catch (ignored: Throwable) {}
            }
        }
    }

    private fun fail(d: DlItem, t: Throwable) {
        Logger.e(TAG, "İndirme başarısız: ${d.fileName}", t)
        synchronized(ctl) {
            d.status = DlStatus.FAILED
            d.error = userMessage(t)
            d.note = null
            d.speedBps = 0L
            d.finalizing = false
        }
        notifyResult(d, false)
    }

    private fun userMessage(t: Throwable): String = when (t) {
        is DlHttpFail -> "Sunucu hatası (HTTP ${t.code})"
        is UnknownHostException -> "Sunucuya ulaşılamadı"
        is SocketTimeoutException -> "Bağlantı zaman aşımına uğradı"
        else -> t.message ?: t.javaClass.simpleName
    }

    private fun fatalHttp(code: Int): Boolean = code in 400..499 && code != 408 && code != 429

    private fun connect(d: DlItem, range: String?): HttpURLConnection {
        var current = d.resolved ?: d.url
        val startHost = try { URL(d.url).host } catch (ignored: Throwable) { "" }
        for (hop in 0..8) {
            val u = URL(current)
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", d.userAgent ?: DEFAULT_UA)
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Accept-Encoding", "identity")
            d.referer?.let { c.setRequestProperty("Referer", it) }
            val ck = d.cookie
            if (ck != null && u.host == startHost) c.setRequestProperty("Cookie", ck)
            if (range != null) c.setRequestProperty("Range", range)
            d.register(c)
            val code = try {
                c.responseCode
            } catch (t: Throwable) {
                d.unregister(c)
                try { c.disconnect() } catch (ignored: Throwable) {}
                throw t
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val loc = c.getHeaderField("Location")
                d.unregister(c)
                try { c.disconnect() } catch (ignored: Throwable) {}
                if (loc == null) throw IOException("Yönlendirme adresi yok")
                current = URL(u, loc).toString()
                continue
            }
            return c
        }
        throw IOException("Çok fazla yönlendirme")
    }

    private suspend fun runDownload(d: DlItem) {
        withContext(Dispatchers.IO) {
            var round = 0
            while (round < 2) {
                round++
                try {
                    prepare(d)
                } catch (e: DlLowSpace) {
                    pauseWith(d, e.message ?: "Yeterli boş alan yok")
                    return@withContext
                } catch (t: Throwable) {
                    if (d.stop) return@withContext
                    fail(d, t)
                    return@withContext
                }
                if (d.stop) return@withContext

                RandomAccessFile(partFile(d), "rw").use { raf ->
                    if (d.total > 0L && raf.length() != d.total) raf.setLength(d.total)
                    val ch = raf.channel
                    val n = d.partStart.size
                    coroutineScope {
                        (0 until n).map { i -> async(Dispatchers.IO) { downloadPart(d, i, ch) } }.awaitAll()
                    }
                }

                if (d.stop) return@withContext
                if (d.rangeLost) {
                    d.rangeLost = false
                    d.failure = null
                    resetItem(d)
                    d.noRange = true
                    d.note = "Tek parça olarak yeniden başlıyor"
                    continue
                }
                val f = d.failure
                if (f != null) {
                    fail(d, f)
                    return@withContext
                }
                val done = d.sumDone()
                if (d.total <= 0L) {
                    d.total = done
                    try { RandomAccessFile(partFile(d), "rw").use { it.setLength(done) } } catch (ignored: Throwable) {}
                }
                if (done != d.total) {
                    fail(d, IOException("Dosya eksik indi ($done / ${d.total})"))
                    return@withContext
                }
                d.downloaded = done
                try {
                    finalizeFile(d)
                } catch (t: Throwable) {
                    fail(d, t)
                    return@withContext
                }
                synchronized(ctl) {
                    d.status = DlStatus.DONE
                    d.speedBps = 0L
                    d.note = null
                    d.error = null
                    d.cookie = null
                    d.finalizing = false
                }
                persist()
                notifyResult(d, true)
                if (P.b("dl_auto_open")) open(appCtx, d)
                return@withContext
            }
            if (!d.stop) fail(d, IOException("İndirme başlatılamadı"))
        }
    }

    private fun prepare(d: DlItem) {
        val pf = partFile(d)
        val canResume = d.rangeOk && d.total > 0L && d.partStart.isNotEmpty() && pf.exists() && pf.length() == d.total
        if (!canResume) {
            resetItem(d)
            probe(d)
            layoutParts(d)
        }
        checkSpace(d)
    }

    private fun probe(d: DlItem) {
        var c = connect(d, "bytes=0-0")
        var code = c.responseCode
        if (code == 416) {
            d.unregister(c)
            try { c.disconnect() } catch (ignored: Throwable) {}
            c = connect(d, null)
            code = c.responseCode
        }
        try {
            when (code) {
                206 -> {
                    val cr = c.getHeaderField("Content-Range")
                    val t = cr?.substringAfter('/', "")?.trim()?.toLongOrNull() ?: -1L
                    d.total = t
                    d.rangeOk = t > 0L && !d.noRange
                }
                200 -> {
                    d.total = c.contentLengthLong
                    d.rangeOk = false
                }
                else -> throw DlHttpFail(code)
            }
            if (d.nameGuessed) {
                val cd = c.getHeaderField("Content-Disposition")
                val ct = c.contentType?.substringBefore(';')?.trim()
                val n = guessFileName(d.url, cd, ct)
                d.fileName = applyTemplate(n, d.url)
                if (!ct.isNullOrBlank()) d.mime = ct
                d.category = categoryOf(d.fileName, d.mime)
            }
            d.resolved = c.url.toString()
        } finally {
            d.unregister(c)
            try { c.disconnect() } catch (ignored: Throwable) {}
        }
    }

    private fun layoutParts(d: DlItem) {
        val total = d.total
        val n = if (d.rangeOk && total > 0L) {
            val max = P.i("dl_connections").coerceIn(1, 16)
            if (total < 1_000_000L) 1 else minOf(max.toLong(), total / 500_000L).toInt().coerceAtLeast(1)
        } else {
            1
        }
        val s = LongArray(n)
        val e = LongArray(n)
        if (total > 0L) {
            val size = total / n
            for (i in 0 until n) {
                s[i] = i * size
                e[i] = if (i == n - 1) total - 1L else (i + 1) * size - 1L
            }
        } else {
            s[0] = 0L
            e[0] = -1L
        }
        synchronized(d) {
            d.partStart = s
            d.partEnd = e
            d.partDone = LongArray(n)
        }
    }

    private fun checkSpace(d: DlItem) {
        val minFree = P.i("dl_min_free_mb") * 1024L * 1024L
        val free = freeBytes()
        if (d.total > 0L) {
            val remaining = (d.total - d.sumDone()).coerceAtLeast(0L)
            val copyNeed = if (d.isPrivate) 0L else d.total
            if (free - remaining - copyNeed < minFree) throw DlLowSpace()
        } else if (free < minFree) {
            throw DlLowSpace()
        }
    }

    private fun sleepOr(ms: Long, d: DlItem) {
        var left = ms
        while (left > 0L && !d.halt) {
            val s = minOf(250L, left)
            try { Thread.sleep(s) } catch (ignored: InterruptedException) {}
            left -= s
        }
    }

    private fun downloadPart(d: DlItem, idx: Int, ch: FileChannel) {
        var attempt = 0
        while (!d.halt) {
            val start = d.partStart[idx]
            val end = d.partEnd[idx]
            var done = synchronized(d) { d.partDone[idx] }
            if (!d.rangeOk && done > 0L) {
                synchronized(d) { d.partDone[idx] = 0L }
                done = 0L
            }
            val pos0 = start + done
            if (end >= 0L && pos0 > end) return
            val useRange = d.rangeOk && (end >= 0L || pos0 > 0L)
            var conn: HttpURLConnection? = null
            try {
                val rangeHeader = if (useRange) "bytes=$pos0-${if (end >= 0L) end.toString() else ""}" else null
                conn = connect(d, rangeHeader)
                val code = conn.responseCode
                if (code == 416 && end >= 0L && pos0 > end) return
                if (useRange && code == 200) throw DlRangeLost()
                if (code != 200 && code != 206) throw DlHttpFail(code)
                val ins = conn.inputStream
                val buf = ByteArray(64 * 1024)
                var pos = pos0
                var gotData = false
                while (!d.halt) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    val limit = if (end >= 0L) minOf(n.toLong(), end - pos + 1L).toInt() else n
                    if (limit <= 0) break
                    val bb = ByteBuffer.wrap(buf, 0, limit)
                    var wp = pos
                    while (bb.hasRemaining()) wp += ch.write(bb, wp).toLong()
                    pos += limit.toLong()
                    d.addBytes(idx, limit)
                    if (!gotData) {
                        gotData = true
                        attempt = 0
                        if (d.note != null) d.note = null
                    }
                    DlThrottle.acquire(limit)
                    if (limit < n) break
                }
                if (d.halt) return
                if (end >= 0L && pos <= end) throw IOException("Bağlantı erken kesildi")
                if (end < 0L) {
                    synchronized(d) { d.partEnd[idx] = pos - 1L }
                    d.total = pos
                }
                return
            } catch (e: DlRangeLost) {
                d.rangeLost = true
                return
            } catch (t: Throwable) {
                if (d.halt) return
                if (t is DlHttpFail && fatalHttp(t.code)) {
                    d.failure = t
                    return
                }
                attempt++
                if (attempt > P.i("dl_retries")) {
                    d.failure = t
                    return
                }
                d.note = "Yeniden deneniyor ($attempt)…"
                d.resolved = null
                sleepOr(minOf(30_000L, 1000L shl minOf(attempt, 5)), d)
            } finally {
                if (conn != null) {
                    d.unregister(conn)
                    try { conn.disconnect() } catch (ignored: Throwable) {}
                }
            }
        }
    }

    // =====================================================================
    // Bitirme: dosyayi nihai yerine koy
    // =====================================================================

    private fun finalizeFile(d: DlItem) {
        d.finalizing = true
        d.note = "Kaydediliyor…"
        val src = partFile(d)
        val name = d.fileName
        if (d.isPrivate) {
            val dir = File(appCtx.filesDir, "private_dl")
            dir.mkdirs()
            val dst = uniqueFile(dir, name)
            if (!src.renameTo(dst)) {
                src.inputStream().use { ins -> dst.outputStream().use { out -> ins.copyTo(out) } }
                src.delete()
            }
            d.fileName = dst.name
            d.location = dst.absolutePath
        } else {
            val rel = "Download/Kale/" + (if (P.b("dl_by_type")) d.category + "/" else "")
            val finalName = uniqueDisplayName(rel, name)
            val resolver = appCtx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(d, finalName))
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Dosya oluşturulamadı")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("Dosya yazılamadı")
                out.use { o ->
                    src.inputStream().use { ins ->
                        val buf = ByteArray(256 * 1024)
                        val len = src.length()
                        var copied = 0L
                        var last = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            copied += n.toLong()
                            val now = SystemClock.elapsedRealtime()
                            if (now - last > 500L) {
                                last = now
                                val pct = if (len > 0L) copied * 100L / len else 0L
                                d.note = "Kaydediliyor… %$pct"
                            }
                        }
                    }
                    o.flush()
                }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (t: Throwable) {
                try { resolver.delete(uri, null, null) } catch (ignored: Throwable) {}
                throw t
            }
            d.fileName = finalName
            d.location = uri.toString()
            src.delete()
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists() && i < 1000) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    private fun uniqueDisplayName(rel: String, name: String): String {
        val resolver = appCtx.contentResolver
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = name
        var i = 0
        while (mediaExists(resolver, rel, candidate) && i < 1000) {
            i++
            candidate = "$base ($i)$ext"
        }
        return candidate
    }

    private fun mediaExists(resolver: android.content.ContentResolver, rel: String, name: String): Boolean {
        return try {
            val sel = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            val c = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(BaseColumns._ID),
                sel,
                arrayOf(name, rel),
                null
            )
            c?.use { it.count > 0 } ?: false
        } catch (ignored: Throwable) {
            false
        }
    }

    private fun fileExists(d: DlItem): Boolean {
        val loc = d.location ?: return false
        return try {
            if (loc.startsWith("content://")) {
                val c = appCtx.contentResolver.query(Uri.parse(loc), arrayOf(BaseColumns._ID), null, null, null)
                c?.use { it.count > 0 } ?: false
            } else {
                File(loc).exists()
            }
        } catch (ignored: SecurityException) {
            true
        } catch (ignored: Throwable) {
            false
        }
    }

    private fun deleteFileOf(d: DlItem) {
        val loc = d.location ?: return
        try {
            if (loc.startsWith("content://")) {
                appCtx.contentResolver.delete(Uri.parse(loc), null, null)
            } else {
                File(loc).delete()
            }
        } catch (t: Throwable) {
            Logger.e(TAG, "Dosya silinemedi", t)
        }
    }

    // =====================================================================
    // Adlandirma ve siniflandirma
    // =====================================================================

    private fun sanitize(s: String): String {
        var r = s.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim()
        if (r.length > 120) {
            val dot = r.lastIndexOf('.')
            r = if (dot > 0 && r.length - dot <= 10) r.substring(0, 120 - (r.length - dot)) + r.substring(dot) else r.substring(0, 120)
        }
        return if (r.isEmpty() || r == "." || r == "..") "indirme" else r
    }

    private fun applyTemplate(name: String, url: String): String {
        val tpl = P.s("dl_name_template").ifBlank { "{name}" }
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val host = try { URL(url).host } catch (ignored: Throwable) { "" }
        val date = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val r = tpl.replace("{name}", base).replace("{date}", date).replace("{host}", host)
        return sanitize(r) + ext
    }

    private val videoExt = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "ts", "m4v", "wmv", "mpg", "mpeg")
    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr")
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif")
    private val docExt = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv", "odt", "ods", "rtf")

    private fun categoryOf(name: String, mime: String?): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext in videoExt -> "Video"
            ext in audioExt -> "Müzik"
            ext in imageExt -> "Resim"
            ext in docExt -> "Belgeler"
            mime != null && mime.startsWith("video/") -> "Video"
            mime != null && mime.startsWith("audio/") -> "Müzik"
            mime != null && mime.startsWith("image/") -> "Resim"
            else -> "Diğer"
        }
    }

    // =====================================================================
    // Bildirimler
    // =====================================================================

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            return appCtx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    internal fun buildForeground(ctx: Context): Notification {
        val list = items.toList().filter { it.status == DlStatus.RUNNING }
        val queued = items.count { it.status == DlStatus.QUEUED }
        val title = when {
            list.isNotEmpty() -> "${list.size} indirme sürüyor"
            queued > 0 -> "$queued indirme bekliyor"
            else -> "İndirmeler"
        }
        val sumTotal = list.sumOf { it.total.coerceAtLeast(0L) }
        val sumDone = list.sumOf { it.downloaded }
        val speed = list.sumOf { it.speedBps }
        val pct = if (sumTotal > 0L) (sumDone * 100L / sumTotal).toInt().coerceIn(0, 100) else -1
        val text = if (list.isEmpty()) {
            items.firstOrNull { it.status == DlStatus.QUEUED }?.note ?: "Sırada"
        } else {
            (if (pct >= 0) "%$pct · " else "") + dlSize(speed) + "/sn"
        }
        val quiet = !P.b("dl_notify")
        val b = NotificationCompat.Builder(ctx, if (quiet) CH_QUIET else CH_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (quiet) "Kale" else title)
            .setContentText(if (quiet) "İndirme sürüyor" else text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (!quiet) {
            if (list.isNotEmpty()) b.setProgress(100, pct.coerceAtLeast(0), pct < 0)
            val act = if (list.isNotEmpty()) DownloadService.ACTION_PAUSE_ALL else DownloadService.ACTION_RESUME_ALL
            val label = if (list.isNotEmpty()) "Duraklat" else "Sürdür"
            val pi = PendingIntent.getService(
                ctx, 1, Intent(ctx, DownloadService::class.java).setAction(act),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(0, label, pi)
        }
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(ctx, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        return b.build()
    }

    private fun notifyResult(d: DlItem, ok: Boolean) {
        if (!P.b("dl_notify") || !canNotify()) return
        try {
            val nm = appCtx.getSystemService(NotificationManager::class.java)
            val b = NotificationCompat.Builder(appCtx, CH_DONE)
                .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(if (ok) "İndirme tamamlandı" else "İndirme başarısız")
                .setContentText(if (ok) d.fileName else "${d.fileName}: ${d.error ?: ""}")
                .setAutoCancel(true)
            val intent: Intent? = if (ok && !d.isPrivate) {
                val uri = uriOf(appCtx, d)
                if (uri != null) {
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(d))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                } else null
            } else {
                appCtx.packageManager.getLaunchIntentForPackage(appCtx.packageName)
            }
            if (intent != null) {
                b.setContentIntent(PendingIntent.getActivity(appCtx, d.id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            nm.notify(5000 + (d.id.hashCode() and 0xffff), b.build())
        } catch (t: Throwable) {
            Logger.e(TAG, "Sonuç bildirimi gösterilemedi", t)
        }
    }
}

/** Tum indirmeler icin ortak hiz sinirlayici. */
private object DlThrottle {
    private var windowStart = 0L
    private var used = 0L

    fun acquire(n: Int) {
        val limit = P.i("dl_speed_limit") * 1024L
        if (limit <= 0L) return
        synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            if (now - windowStart >= 1000L) {
                windowStart = now
                used = 0L
            }
            used += n.toLong()
            if (used >= limit) {
                val wait = windowStart + 1000L - now
                if (wait > 0L) {
                    try { Thread.sleep(wait) } catch (ignored: InterruptedException) {}
                }
                windowStart = SystemClock.elapsedRealtime()
                used = 0L
            }
        }
    }
}

internal fun dlSize(b: Long): String {
    if (b < 0L) return "?"
    val kb = 1024.0
    val loc = Locale.getDefault()
    return when {
        b < 1024L -> "$b B"
        b < 1024L * 1024L -> String.format(loc, "%.0f KB", b / kb)
        b < 1024L * 1024L * 1024L -> String.format(loc, "%.1f MB", b / kb / kb)
        else -> String.format(loc, "%.2f GB", b / kb / kb / kb)
    }
}

internal fun dlEta(secs: Long): String {
    val s = secs.coerceAtLeast(0L)
    return when {
        s < 60L -> "$s sn"
        s < 3600L -> "${s / 60} dk ${s % 60} sn"
        else -> "${s / 3600} sa ${(s % 3600) / 60} dk"
    }
}

class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Downloads.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(
                Downloads.NOTIF_ID,
                Downloads.buildForeground(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } catch (t: Throwable) {
            Logger.e("Downloads", "Ön plan servisi başlatılamadı", t)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PAUSE_ALL -> Downloads.pauseAll()
            ACTION_RESUME_ALL -> Downloads.resumeAll(this)
        }
        Downloads.ensureTicker()
        return START_NOT_STICKY
    }

    fun refresh() {
        try {
            getSystemService(NotificationManager::class.java).notify(Downloads.NOTIF_ID, Downloads.buildForeground(this))
        } catch (ignored: Throwable) {
        }
    }

    override fun onDestroy() {
        if (Downloads.service === this) Downloads.service = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.kale.browser.dl.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.kale.browser.dl.RESUME_ALL"
    }
}
