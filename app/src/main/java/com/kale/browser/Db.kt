package com.kale.browser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class HistRow(val url: String, val title: String, val last: Long, val visits: Int)
data class MarkRow(val url: String, val title: String, val created: Long)
data class ShortcutRow(val url: String, val title: String)

object Db {
    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, "kale.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE history (url TEXT PRIMARY KEY, title TEXT, last INTEGER, visits INTEGER)")
            db.execSQL("CREATE INDEX history_last ON history(last)")
            db.execSQL("CREATE TABLE bookmarks (url TEXT PRIMARY KEY, title TEXT, created INTEGER)")
            db.execSQL("CREATE TABLE shortcuts (url TEXT PRIMARY KEY, title TEXT, pos INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }

    private var helper: Helper? = null

    private fun db(): SQLiteDatabase {
        var h = helper
        if (h == null) {
            h = Helper(KaleApp.ctx)
            helper = h
        }
        return h.writableDatabase
    }

    // ---- Gecmis
    fun addHistory(url: String, title: String) {
        if (url.isBlank()) return
        try {
            val d = db()
            val now = System.currentTimeMillis()
            val cv = ContentValues()
            cv.put("title", title)
            cv.put("last", now)
            val n = d.update("history", cv, "url = ?", arrayOf(url))
            if (n == 0) {
                cv.put("url", url)
                cv.put("visits", 1)
                d.insert("history", null, cv)
            } else {
                d.execSQL("UPDATE history SET visits = visits + 1 WHERE url = ?", arrayOf<Any>(url))
            }
        } catch (e: Throwable) {
            Logger.e("Db", "addHistory", e)
        }
    }

    fun history(query: String, limit: Int = 300): List<HistRow> {
        val out = ArrayList<HistRow>()
        try {
            val q = "%${query.trim()}%"
            val c = db().rawQuery(
                "SELECT url, title, last, visits FROM history WHERE url LIKE ? OR title LIKE ? ORDER BY last DESC LIMIT $limit",
                arrayOf(q, q)
            )
            c.use { while (it.moveToNext()) out.add(HistRow(it.getString(0), it.getString(1) ?: "", it.getLong(2), it.getInt(3))) }
        } catch (e: Throwable) {
            Logger.e("Db", "history", e)
        }
        return out
    }

    fun frequent(limit: Int = 8): List<HistRow> {
        val out = ArrayList<HistRow>()
        try {
            val c = db().rawQuery(
                "SELECT url, title, last, visits FROM history WHERE visits > 1 ORDER BY visits DESC, last DESC LIMIT $limit",
                null
            )
            c.use { while (it.moveToNext()) out.add(HistRow(it.getString(0), it.getString(1) ?: "", it.getLong(2), it.getInt(3))) }
        } catch (e: Throwable) {
            Logger.e("Db", "frequent", e)
        }
        return out
    }

    fun deleteHistory(url: String) {
        try { db().delete("history", "url = ?", arrayOf(url)) } catch (e: Throwable) { Logger.e("Db", "deleteHistory", e) }
    }

    fun clearHistory() {
        try { db().delete("history", null, null) } catch (e: Throwable) { Logger.e("Db", "clearHistory", e) }
    }

    // ---- Yer imleri
    fun isBookmarked(url: String): Boolean {
        return try {
            db().rawQuery("SELECT 1 FROM bookmarks WHERE url = ?", arrayOf(url)).use { it.moveToFirst() }
        } catch (e: Throwable) { false }
    }

    fun toggleBookmark(url: String, title: String): Boolean {
        return try {
            if (isBookmarked(url)) {
                db().delete("bookmarks", "url = ?", arrayOf(url))
                false
            } else {
                val cv = ContentValues()
                cv.put("url", url); cv.put("title", title); cv.put("created", System.currentTimeMillis())
                db().insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                true
            }
        } catch (e: Throwable) {
            Logger.e("Db", "toggleBookmark", e)
            false
        }
    }

    fun bookmarks(query: String = ""): List<MarkRow> {
        val out = ArrayList<MarkRow>()
        try {
            val q = "%${query.trim()}%"
            db().rawQuery(
                "SELECT url, title, created FROM bookmarks WHERE url LIKE ? OR title LIKE ? ORDER BY created DESC",
                arrayOf(q, q)
            ).use { while (it.moveToNext()) out.add(MarkRow(it.getString(0), it.getString(1) ?: "", it.getLong(2))) }
        } catch (e: Throwable) {
            Logger.e("Db", "bookmarks", e)
        }
        return out
    }

    // ---- Kisayollar (yeni sekme sayfasi)
    fun shortcuts(): List<ShortcutRow> {
        val out = ArrayList<ShortcutRow>()
        try {
            db().rawQuery("SELECT url, title FROM shortcuts ORDER BY pos ASC", null)
                .use { while (it.moveToNext()) out.add(ShortcutRow(it.getString(0), it.getString(1) ?: "")) }
        } catch (e: Throwable) {
            Logger.e("Db", "shortcuts", e)
        }
        return out
    }

    fun addShortcut(url: String, title: String) {
        try {
            val pos = db().rawQuery("SELECT COALESCE(MAX(pos), 0) + 1 FROM shortcuts", null)
                .use { if (it.moveToFirst()) it.getInt(0) else 1 }
            val cv = ContentValues()
            cv.put("url", url); cv.put("title", title); cv.put("pos", pos)
            db().insertWithOnConflict("shortcuts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Throwable) {
            Logger.e("Db", "addShortcut", e)
        }
    }

    fun deleteShortcut(url: String) {
        try { db().delete("shortcuts", "url = ?", arrayOf(url)) } catch (e: Throwable) { Logger.e("Db", "deleteShortcut", e) }
    }

    // ---- Yedek
    fun exportJson(): JSONObject {
        val o = JSONObject()
        val b = JSONArray()
        for (m in bookmarks()) b.put(JSONObject().put("url", m.url).put("title", m.title).put("created", m.created))
        val s = JSONArray()
        for (r in shortcuts()) s.put(JSONObject().put("url", r.url).put("title", r.title))
        o.put("bookmarks", b)
        o.put("shortcuts", s)
        return o
    }

    fun importJson(o: JSONObject) {
        try {
            val b = o.optJSONArray("bookmarks")
            if (b != null) {
                for (i in 0 until b.length()) {
                    val x = b.getJSONObject(i)
                    val cv = ContentValues()
                    cv.put("url", x.getString("url")); cv.put("title", x.optString("title"))
                    cv.put("created", x.optLong("created", System.currentTimeMillis()))
                    db().insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            val s = o.optJSONArray("shortcuts")
            if (s != null) {
                for (i in 0 until s.length()) {
                    val x = s.getJSONObject(i)
                    addShortcut(x.getString("url"), x.optString("title"))
                }
            }
        } catch (e: Throwable) {
            Logger.e("Db", "importJson", e)
        }
    }
}
