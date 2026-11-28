package com.kale.browser

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.pow

/** Tarayici sifresi, yanlis deneme korumasi, mola suresi ve otomatik kilit tetikleyicileri. */
object Locks {
    private lateinit var sp: SharedPreferences
    var appLocked by mutableStateOf(false)
    var appBreakUntil: Long = 0L
    @Volatile var suppressLeave: Boolean = false

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("kale_lock", Context.MODE_PRIVATE)
    }

    // ---- Tarayici sifresi
    fun hasAppPass(): Boolean = sp.getString("app_hash", null) != null
    fun appLen(): Int = sp.getInt("app_len", 0)

    /** Sifreyi kaydeder ve yeni kurtarma anahtarini dondurur. */
    fun setAppPass(p: String): String {
        val salt = Crypto.newSalt()
        sp.edit().putString("app_salt", salt).putString("app_hash", Crypto.hash(p, salt)).putInt("app_len", p.length).apply()
        return newRecovery()
    }

    fun clearAppPass() {
        sp.edit().remove("app_salt").remove("app_hash").remove("app_len").remove("rec_salt").remove("rec_hash").apply()
        appLocked = false
    }

    fun verifyApp(p: String): Boolean {
        val s = sp.getString("app_salt", null) ?: return false
        val h = sp.getString("app_hash", null) ?: return false
        return Crypto.verify(p, s, h)
    }

    fun newRecovery(): String {
        val key = Crypto.newRecoveryKey()
        val salt = Crypto.newSalt()
        sp.edit().putString("rec_salt", salt).putString("rec_hash", Crypto.hash(Crypto.normalizeKey(key), salt)).apply()
        return key
    }

    fun verifyRecovery(key: String): Boolean {
        val s = sp.getString("rec_salt", null) ?: return false
        val h = sp.getString("rec_hash", null) ?: return false
        return Crypto.verify(Crypto.normalizeKey(key), s, h)
    }

    // ---- Yanlis deneme korumasi
    fun lockoutRemaining(target: String): Int {
        val until = sp.getLong("lo_$target", 0L)
        val ms = until - System.currentTimeMillis()
        return if (ms <= 0) 0 else ((ms + 999) / 1000).toInt()
    }

    fun fail(target: String) {
        val n = sp.getInt("fc_$target", 0) + 1
        val free = P.i("attempts_free")
        val e = sp.edit().putInt("fc_$target", n)
        if (n >= free) {
            val k = (n - free).coerceAtMost(10)
            val delay = (P.i("lock_delay_sec") * 2.0.pow(k)).toLong().coerceAtMost(3600L)
            e.putLong("lo_$target", System.currentTimeMillis() + delay * 1000L)
        }
        e.apply()
    }

    fun ok(target: String) {
        sp.edit().remove("fc_$target").remove("lo_$target").apply()
    }

    // ---- Mola
    fun breakMs(choice: String): Long = when (choice) {
        "5" -> 5 * 60_000L
        "15" -> 15 * 60_000L
        "60" -> 60 * 60_000L
        "session" -> Long.MAX_VALUE
        else -> 0L
    }

    fun breakLabel(choice: String): String = when (choice) {
        "5" -> "5 dk"
        "15" -> "15 dk"
        "60" -> "1 saat"
        else -> "Oturum"
    }

    fun unlockApp(breakMs: Long) {
        appLocked = false
        appBreakUntil = if (breakMs <= 0) 0 else if (breakMs == Long.MAX_VALUE) Long.MAX_VALUE else System.currentTimeMillis() + breakMs
    }

    // ---- Tetikleyiciler
    fun lockEverything(panic: Boolean) {
        val now = System.currentTimeMillis()
        if (hasAppPass() && (panic || now > appBreakUntil)) {
            appLocked = true
            if (panic) appBreakUntil = 0
        }
        TabManager.lockAll(panic)
    }

    fun onLeave() {
        if (suppressLeave) return
        if (P.b("lock_on_leave")) lockEverything(false)
    }

    fun onScreenOff() {
        if (P.b("lock_on_screen_off")) lockEverything(false)
    }

    fun onIdle() {
        if (P.b("lock_on_idle")) lockEverything(false)
    }
}
