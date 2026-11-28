package com.kale.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Sayfada yakalanan medya baglantisi (indirme yakalayici). */
data class Captured(val url: String, val kind: String, val referer: String?, val time: Long)

class Tab(val id: String = UUID.randomUUID().toString()) {
    var url by mutableStateOf("")
    @Volatile var pageUrl: String = ""
    var title by mutableStateOf("")
    var pinned by mutableStateOf(false)
    var group by mutableIntStateOf(0)

    var lockHash by mutableStateOf<String?>(null)
    var lockSalt: String? = null
    var lockLen: Int = 0
    var locked by mutableStateOf(false)
    var breakUntil: Long = 0L

    var web: WebView? = null
    var rev by mutableIntStateOf(0)
    var needsLoad: Boolean = false
    var hasPage by mutableStateOf(false)
    var progress by mutableIntStateOf(100)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var thumb by mutableStateOf<ImageBitmap?>(null)
    var favicon by mutableStateOf<ImageBitmap?>(null)
    var secure by mutableStateOf(true)
    var desktop by mutableStateOf<Boolean?>(null)
    var lastActive: Long = System.currentTimeMillis()
    @Volatile var lastTouch: Long = 0L
    val captured = mutableStateListOf<Captured>()

    val hasLock: Boolean get() = lockHash != null
    val host: String get() = try { Uri.parse(url).host ?: "" } catch (e: Throwable) { "" }
    val displayTitle: String get() = title.ifBlank { host.ifBlank { "Yeni sekme" } }
}

object TabManager {
    val tabs = mutableStateListOf<Tab>()
    var currentId by mutableStateOf<String?>(null)
    private val closed = ArrayList<Pair<String, String>>()
    private val handler = Handler(Looper.getMainLooper())
    private val saver = Runnable { persistNow() }

    val current: Tab?
        get() {
            val id = currentId
            return tabs.firstOrNull { it.id == id }
        }

    val groupColors = longArrayOf(0x00000000, 0xFF9B6BFF, 0xFF4C8DFF, 0xFF34C38F, 0xFFFF9F43, 0xFFFF5C6C, 0xFFFF7EB6)

    /** Listede gizlenecek mi? Misafir modunda sifreli her sekme, normalde kilitli olanlar (ayara gore). */
    fun hidden(t: Tab): Boolean = t.hasLock && (Guest.on || (t.locked && P.b("hide_locked")))

    fun visible(): List<Tab> {
        val l = tabs.filter { !hidden(it) }
        return if (P.b("pinned_first")) l.sortedByDescending { it.pinned } else l
    }

    fun newTab(url: String = "", select: Boolean = true): Tab {
        val t = Tab()
        t.url = url
        t.pageUrl = url
        if (url.isNotBlank()) {
            t.hasPage = true
            t.needsLoad = true
        }
        tabs.add(t)
        if (select) this.select(t)
        schedulePersist()
        return t
    }

    fun select(t: Tab) {
        val cur = current
        if (cur != null && cur !== t) capture(cur)
        currentId = t.id
        t.lastActive = System.currentTimeMillis()
        schedulePersist()
    }

    fun fallback() {
        val vis = visible()
        if (vis.isEmpty()) newTab() else select(vis.last())
    }

    fun capture(t: Tab) {
        val w = t.web ?: return
        if (t.locked || w.width <= 0 || w.height <= 0) return
        try {
            val tw = 360
            val th = (tw.toFloat() * w.height / w.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val s = tw.toFloat() / w.width
            c.scale(s, s)
            w.draw(c)
            t.thumb = bmp.asImageBitmap()
        } catch (e: Throwable) {
            Logger.e("Tabs", "Kucuk resim alinamadi", e)
        }
    }

    fun destroyWeb(t: Tab) {
        val w = t.web ?: return
        t.web = null
        try {
            w.stopLoading()
            (w.parent as? ViewGroup)?.removeView(w)
            w.destroy()
        } catch (e: Throwable) {
            Logger.e("Tabs", "WebView kapatilamadi", e)
        }
    }

    fun ensureWeb(t: Tab): WebView? {
        t.web?.let { return it }
        if (t.locked) return null
        val act = MainActivity.cur ?: return null
        val w = Web.create(act, t)
        t.web = w
        if (t.needsLoad && t.url.isNotBlank()) {
            t.needsLoad = false
            Web.loadInto(t, t.url)
        }
        return w
    }

    /** Render sureci coktuyse veya baglam degistiyse WebView'i yeniden kurar. */
    fun recreateWeb(t: Tab) {
        val u = t.pageUrl.ifBlank { t.url }
        destroyWeb(t)
        t.needsLoad = u.isNotBlank()
        t.url = u
        t.rev++
    }

    fun sleep(t: Tab) {
        if (t.web == null) return
        capture(t)
        destroyWeb(t)
        t.needsLoad = t.hasPage && t.url.isNotBlank()
    }

    fun sleepIdle() {
        val min = P.i("sleep_min")
        if (min <= 0) return
        val limit = System.currentTimeMillis() - min * 60_000L
        for (t in tabs.toList()) {
            if (t.web != null && t.id != currentId && t.lastActive < limit) sleep(t)
        }
    }

    fun onNewActivity() {
        for (t in tabs.toList()) {
            destroyWeb(t)
            t.needsLoad = t.hasPage && t.url.isNotBlank()
            t.rev++
        }
    }

    fun close(t: Tab) {
        val idx = tabs.indexOf(t)
        if (idx < 0) return
        if (!t.hasLock && t.url.isNotBlank()) {
            closed.add(t.url to t.title)
            if (closed.size > 20) closed.removeAt(0)
        }
        destroyWeb(t)
        tabs.removeAt(idx)
        if (currentId == t.id) {
            currentId = null
            val vis = visible()
            if (vis.isEmpty()) newTab() else select(vis[idx.coerceAtMost(vis.size - 1)])
        } else if (tabs.isEmpty()) {
            newTab()
        }
        schedulePersist()
    }

    /** Sabit ve gizli (kilitli) sekmelere dokunmaz. */
    fun closeOthers(keep: Tab?) {
        for (t in tabs.toList()) {
            if (t !== keep && !t.pinned && !hidden(t)) close(t)
        }
    }

    fun hasClosed(): Boolean = closed.isNotEmpty()

    fun reopenClosed(): Boolean {
        if (closed.isEmpty()) return false
        val p = closed.removeAt(closed.size - 1)
        val t = newTab(p.first)
        t.title = p.second
        return true
    }

    // ---- Kilit
    fun setLock(t: Tab, pass: String) {
        val salt = Crypto.newSalt()
        t.lockSalt = salt
        t.lockHash = Crypto.hash(pass, salt)
        t.lockLen = pass.length
        t.locked = false
        schedulePersist()
    }

    fun removeLock(t: Tab) {
        t.lockHash = null
        t.lockSalt = null
        t.lockLen = 0
        t.locked = false
        t.breakUntil = 0
        schedulePersist()
    }

    fun verify(t: Tab, pass: String): Boolean {
        val s = t.lockSalt ?: return false
        val h = t.lockHash ?: return false
        return Crypto.verify(pass, s, h)
    }

    fun lock(t: Tab) {
        if (!t.hasLock || t.locked) return
        t.locked = true
        t.thumb = null
        t.favicon = null
        destroyWeb(t)
        t.needsLoad = t.hasPage && t.url.isNotBlank()
        t.rev++
        if (currentId == t.id && hidden(t)) {
            currentId = null
            fallback()
        }
        schedulePersist()
    }

    /** panic = true ise mola suresine bakmadan hepsini kilitler. */
    fun lockAll(panic: Boolean) {
        val now = System.currentTimeMillis()
        for (t in tabs.toList()) {
            if (t.hasLock && !t.locked && (panic || now > t.breakUntil)) {
                if (panic) t.breakUntil = 0
                lock(t)
            }
        }
    }

    fun unlock(t: Tab, breakMs: Long) {
        t.locked = false
        t.breakUntil = if (breakMs > 0) (if (breakMs == Long.MAX_VALUE) Long.MAX_VALUE else System.currentTimeMillis() + breakMs) else 0
        t.needsLoad = t.hasPage && t.url.isNotBlank()
        t.rev++
        t.lastActive = System.currentTimeMillis()
        schedulePersist()
    }

    /** Arama kutusuna yazilan metin kilitli bir sekmenin sifresiyle eslesirse o sekmeyi acar. */
    fun tryHiddenUnlock(query: String): Tab? {
        if (query.isEmpty()) return null
        val cands = tabs.filter { it.hasLock && it.locked && it.lockLen == query.length }
        if (cands.isEmpty()) return null
        if (Locks.lockoutRemaining("hidden") > 0) return null
        for (t in cands) {
            if (verify(t, query)) {
                Locks.ok("hidden")
                return t
            }
        }
        Locks.fail("hidden")
        return null
    }

    fun setGuest(on: Boolean) {
        Guest.on = on
        if (on) lockAll(true)
        val cur = current
        if (cur == null || hidden(cur)) {
            currentId = null
            fallback()
        }
    }

    // ---- Kalicilik
    fun schedulePersist() {
        handler.removeCallbacks(saver)
        handler.postDelayed(saver, 500)
    }

    fun persistNow() {
        try {
            val arr = JSONArray()
            for (t in tabs) {
                val o = JSONObject()
                o.put("id", t.id)
                o.put("url", t.url)
                o.put("title", t.title)
                o.put("pinned", t.pinned)
                o.put("group", t.group)
                if (t.hasLock) {
                    o.put("lh", t.lockHash)
                    o.put("ls", t.lockSalt)
                    o.put("ll", t.lockLen)
                    o.put("locked", t.locked)
                }
                o.put("hasPage", t.hasPage)
                arr.put(o)
            }
            KaleApp.ctx.getSharedPreferences("kale_tabs", Context.MODE_PRIVATE).edit()
                .putString("tabs", arr.toString())
                .putString("current", currentId)
                .apply()
        } catch (e: Throwable) {
            Logger.e("Tabs", "Oturum kaydedilemedi", e)
        }
    }

    fun restore() {
        try {
            val sp = KaleApp.ctx.getSharedPreferences("kale_tabs", Context.MODE_PRIVATE)
            val s = sp.getString("tabs", null)
            if (s != null) {
                val arr = JSONArray(s)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val t = Tab(o.optString("id", UUID.randomUUID().toString()))
                    t.url = o.optString("url")
                    t.pageUrl = t.url
                    t.title = o.optString("title")
                    t.pinned = o.optBoolean("pinned")
                    t.group = o.optInt("group")
                    t.hasPage = o.optBoolean("hasPage") && t.url.isNotBlank()
                    t.needsLoad = t.hasPage
                    if (o.has("lh")) {
                        t.lockHash = o.optString("lh")
                        t.lockSalt = o.optString("ls")
                        t.lockLen = o.optInt("ll")
                        t.locked = true
                    }
                    tabs.add(t)
                }
                currentId = sp.getString("current", null)
            }
        } catch (e: Throwable) {
            Logger.e("Tabs", "Oturum yuklenemedi", e)
        }
        val cur = current
        if (cur == null || hidden(cur)) {
            currentId = null
            fallback()
        }
    }
}
