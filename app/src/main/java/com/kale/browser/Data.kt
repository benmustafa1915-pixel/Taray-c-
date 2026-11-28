package com.kale.browser

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/** Veri temizleme ve yedek icerigi. */
object Data {
    fun clearCache() {
        try {
            for (t in TabManager.tabs) t.web?.clearCache(true)
            KaleApp.ctx.cacheDir.listFiles()?.forEach { if (it.isDirectory) it.deleteRecursively() }
        } catch (e: Throwable) {
            Logger.e("Data", "clearCache", e)
        }
    }

    /** keep: oturumu korunacak alan adlari. Sadece o alan adinin kendi cerezleri korunur. */
    fun clearCookies(keep: List<String> = emptyList()) {
        try {
            val cm = CookieManager.getInstance()
            val saved = ArrayList<Pair<String, String>>()
            for (d in keep) {
                val c = cm.getCookie("https://$d") ?: ""
                if (c.isNotBlank()) saved.add(d to c)
            }
            cm.removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            for ((d, c) in saved) {
                for (kv in c.split(";")) {
                    val s = kv.trim()
                    if (s.isNotEmpty()) cm.setCookie("https://$d", "$s; Max-Age=31536000; Path=/; Secure")
                }
            }
            cm.flush()
        } catch (e: Throwable) {
            Logger.e("Data", "clearCookies", e)
        }
    }

    fun clearOnExit() {
        if (P.b("clear_cache")) clearCache()
        if (P.b("clear_cookies")) clearCookies(P.domains("keep_login_sites"))
        if (P.b("clear_history")) Db.clearHistory()
    }

    fun sizeOf(f: File): Long {
        if (!f.exists()) return 0L
        if (f.isFile) return f.length()
        var n = 0L
        f.listFiles()?.forEach { n += sizeOf(it) }
        return n
    }
}

/** Sifreli yedek: ayarlar, yer imleri, kisayollar. Kilit sifreleri ve sekmeler dahil degil. */
object Backup {
    fun build(): ByteArray {
        val o = JSONObject()
        o.put("v", 1)
        val s = JSONObject()
        for ((k, v) in P.snapshot()) {
            when (v) {
                is Boolean -> s.put(k, v)
                is Int -> s.put(k, v)
                is Long -> s.put(k, v)
                is String -> s.put(k, v)
                else -> {}
            }
        }
        o.put("settings", s)
        o.put("data", Db.exportJson())
        return o.toString().toByteArray(Charsets.UTF_8)
    }

    fun apply(bytes: ByteArray) {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        val s = o.optJSONObject("settings")
        if (s != null) {
            val m = HashMap<String, Any?>()
            for (k in s.keys()) m[k] = s.get(k)
            P.restore(m)
        }
        Db.importJson(o.optJSONObject("data") ?: JSONObject())
    }
}

object NewTabState {
    var wallpaperRev by mutableIntStateOf(0)
}
