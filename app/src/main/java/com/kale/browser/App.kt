package com.kale.browser

import android.app.Application
import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class KaleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        P.init(this)
        Logger.init(this)
        Locks.init(this)
        AdBlock.init(this)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logger.e("CRASH", "Kapanan is parcacigi: ${t.name}", e)
            old?.uncaughtException(t, e)
        }
        Downloads.init(this)
    }

    companion object {
        lateinit var instance: KaleApp
            private set
        val ctx: Context get() = instance
    }
}

/** Hata ve olay gunlugu. Ayarlar > Yedek ve veri > Hata gunlugu ekraninda gorulur. */
object Logger {
    private var file: File? = null
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "kale.log")
        if (f.exists() && f.length() > 300_000) f.delete()
        file = f
    }

    @Synchronized
    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
        try {
            val sb = StringBuilder()
            sb.append(fmt.format(Date())).append(' ').append(level).append('/').append(tag).append(": ").append(msg).append('\n')
            if (t != null) sb.append(android.util.Log.getStackTraceString(t)).append('\n')
            file?.appendText(sb.toString())
        } catch (ignored: Throwable) {
        }
    }

    fun i(tag: String, msg: String) {
        android.util.Log.i(tag, msg)
        write("I", tag, msg, null)
    }

    fun e(tag: String, msg: String, t: Throwable? = null) {
        android.util.Log.e(tag, msg, t)
        write("E", tag, msg, t)
    }

    fun read(): String = try { file?.takeIf { it.exists() }?.readText() ?: "" } catch (ignored: Throwable) { "" }

    fun clear() {
        try { file?.delete() } catch (ignored: Throwable) {}
    }
}
