package com.kale.browser

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Alan adi tabanli reklam ve izleyici engelleyici. Liste hosts bicimindedir. */
object AdBlock {
    @Volatile private var ads: HashSet<String> = HashSet()
    private val trackers: HashSet<String> = hashSetOf(
        "scorecardresearch.com", "quantserve.com", "hotjar.com", "hotjar.io", "mouseflow.com",
        "crazyegg.com", "fullstory.com", "segment.io", "amplitude.com", "mixpanel.com",
        "branch.io", "adjust.com", "appsflyer.com", "chartbeat.com", "newrelic.com",
        "bugsnag.com", "app-measurement.com", "google-analytics.com", "analytics.google.com",
        "stats.g.doubleclick.net", "bat.bing.com", "clarity.ms", "yandex.ru/metrika", "mc.yandex.ru"
    )
    private val builtinAds = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "pagead2.googlesyndication.com", "taboola.com", "outbrain.com", "adnxs.com", "criteo.com",
        "criteo.net", "rubiconproject.com", "pubmatic.com", "openx.net", "adsrvr.org", "casalemedia.com",
        "popads.net", "popcash.net", "propellerads.com", "exoclick.com", "trafficjunky.net", "juicyads.com",
        "adcash.com", "adsterra.com", "hilltopads.net", "clickadu.com", "mgid.com", "revcontent.com",
        "smartadserver.com", "amazon-adsystem.com", "moatads.com", "adform.net", "yieldmo.com",
        "bidswitch.net", "contextweb.com", "advertising.com", "zedo.com", "serving-sys.com",
        "2mdn.net", "teads.tv", "inmobi.com", "unityads.unity3d.com", "applovin.com", "mopub.com"
    )
    @Volatile private var loaded = false

    fun file(ctx: Context) = File(ctx.filesDir, "filters.txt")
    fun lastUpdateFile(ctx: Context) = File(ctx.filesDir, "filters.stamp")

    fun count(): Int = ads.size

    /** Uygulama acilisinda arka planda cagrilir. */
    fun init(ctx: Context) {
        Thread {
            val set = HashSet<String>(builtinAds)
            try {
                val f = file(ctx)
                if (f.exists()) {
                    f.forEachLine { line ->
                        val d = line.trim()
                        if (d.isNotEmpty()) set.add(d)
                    }
                }
            } catch (e: Throwable) {
                Logger.e("AdBlock", "Liste okunamadi", e)
            }
            ads = set
            loaded = true
        }.start()
    }

    private fun walk(host: String, set: Set<String>): Boolean {
        var h = host.lowercase()
        while (true) {
            if (set.contains(h)) return true
            val i = h.indexOf('.')
            if (i < 0 || i == h.length - 1) return false
            h = h.substring(i + 1)
        }
    }

    fun isBlocked(host: String?): Boolean {
        if (host == null) return false
        if (P.b("adblock") && walk(host, ads)) return true
        if (P.b("trackers") && walk(host, trackers)) return true
        return false
    }

    /** Otomatik guncelleme gerekli mi? */
    fun shouldAutoUpdate(ctx: Context): Boolean {
        val days = P.i("filter_days")
        if (days <= 0 || !P.b("adblock")) return false
        val st = lastUpdateFile(ctx)
        val last = try { if (st.exists()) st.readText().trim().toLong() else 0L } catch (e: Throwable) { 0L }
        return System.currentTimeMillis() - last > days * 86_400_000L
    }

    /** Listeyi indirir. onDone arka plan is parcaciginda cagrilir. */
    fun update(ctx: Context, onDone: (ok: Boolean, count: Int, msg: String) -> Unit) {
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val url = P.s("filter_url").trim()
                if (url.isEmpty()) {
                    onDone(false, 0, "Filtre adresi boş")
                    return@Thread
                }
                conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                if (conn.responseCode !in 200..299) {
                    onDone(false, 0, "Sunucu hatası: ${conn.responseCode}")
                    return@Thread
                }
                val set = HashSet<String>()
                conn.inputStream.bufferedReader().useLines { lines ->
                    for (raw in lines) {
                        val line = raw.substringBefore('#').trim()
                        if (line.isEmpty()) continue
                        val parts = line.split(Regex("\\s+"))
                        val d = when {
                            parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1") -> parts[1]
                            parts.size == 1 && parts[0].contains('.') -> parts[0]
                            else -> continue
                        }.lowercase()
                        if (d == "localhost" || d == "local" || d.startsWith("localhost.") || d == "0.0.0.0") continue
                        if (!d.contains('.')) continue
                        set.add(d)
                    }
                }
                if (set.size < 100) {
                    onDone(false, 0, "Liste çok küçük, kaydedilmedi (${set.size})")
                    return@Thread
                }
                file(ctx).bufferedWriter().use { w -> for (d in set) { w.write(d); w.write("\n") } }
                lastUpdateFile(ctx).writeText(System.currentTimeMillis().toString())
                set.addAll(builtinAds)
                ads = set
                loaded = true
                onDone(true, set.size, "${set.size} kural yüklendi")
            } catch (e: Throwable) {
                Logger.e("AdBlock", "Guncelleme basarisiz", e)
                onDone(false, 0, "Güncellenemedi: ${e.message}")
            } finally {
                try { conn?.disconnect() } catch (e: Throwable) { }
            }
        }.start()
    }
}
