package com.kale.browser

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

sealed class SDef(val key: String, val title: String, val section: String, val desc: String)

class SBool(key: String, title: String, section: String, val def: Boolean, desc: String = "") :
    SDef(key, title, section, desc)

class SInt(
    key: String, title: String, section: String,
    val def: Int, val min: Int, val max: Int, val unit: String = "", desc: String = ""
) : SDef(key, title, section, desc)

class SChoice(
    key: String, title: String, section: String,
    val def: String, val options: List<Pair<String, String>>, desc: String = ""
) : SDef(key, title, section, desc)

class SText(key: String, title: String, section: String, val def: String, desc: String = "") :
    SDef(key, title, section, desc)

/** key = eylem kimligi, ayarlar ekraninda dugme olarak gorunur. */
class SAction(key: String, title: String, section: String, val label: String, desc: String = "") :
    SDef(key, title, section, desc)

object Sec {
    const val GENEL = "Genel"
    const val GORUNUM = "Görünüm"
    const val SEKME = "Sekmeler"
    const val KILIT = "Kilit ve gizlilik"
    const val ENGEL = "Engelleyici"
    const val SITE = "Site ayarları"
    const val VIDEO = "Video hareketleri (sayfa içi)"
    const val GORUNTU = "Video görüntüsü"
    const val KALEPLAYER = "Kale Oynatıcı"
    const val INDIRME = "İndirme"
    const val DEPO = "Depolama ve hız"
    const val YENISEKME = "Yeni sekme sayfası"
    const val VERI = "Yedek ve veri"

    val order = listOf(
        GENEL, GORUNUM, SEKME, KILIT, ENGEL, SITE, VIDEO, GORUNTU,
        KALEPLAYER, INDIRME, DEPO, YENISEKME, VERI
    )
}

object Reg {
    private val zoneFns = listOf(
        "bright" to "Parlaklık", "volume" to "Ses", "speed" to "Oynatma hızı", "off" to "Kapalı"
    )
    private val dtFns = listOf(
        "seek_back" to "Geri sar", "seek_fwd" to "İleri sar",
        "play_pause" to "Oynat / duraklat", "fullscreen" to "Tam ekran", "off" to "Kapalı"
    )
    private val aspects = listOf("fit" to "Sığdır", "fill" to "Doldur (kırpar)", "stretch" to "Uzat (bozar)")

    val all: List<SDef> = listOf(
        // ---- Genel
        SChoice(
            "search_engine", "Arama motoru", Sec.GENEL, "https://www.google.com/search?q=%s",
            listOf(
                "https://www.google.com/search?q=%s" to "Google",
                "https://duckduckgo.com/?q=%s" to "DuckDuckGo",
                "https://yandex.com.tr/search/?text=%s" to "Yandex",
                "https://www.bing.com/search?q=%s" to "Bing",
                "https://search.brave.com/search?q=%s" to "Brave",
                "https://www.ecosia.org/search?q=%s" to "Ecosia"
            )
        ),
        SText(
            "search_shortcuts", "Arama kısayolları", Sec.GENEL,
            "y=https://yandex.com.tr/search/?text=%s;d=https://duckduckgo.com/?q=%s;w=https://tr.wikipedia.org/w/index.php?search=%s;yt=https://www.youtube.com/results?search_query=%s",
            "Biçim: kısayol=adres;kısayol=adres. Adres çubuğuna 'y kelime' yazınca o motorda arar."
        ),
        SChoice(
            "startup", "Açılışta", Sec.GENEL, "restore",
            listOf("restore" to "Son oturumu aç", "newtab" to "Yeni sekme aç")
        ),
        SText("homepage", "Ana sayfa adresi", Sec.GENEL, "", "Boşsa yeni sekme sayfası açılır."),
        SBool("clip_suggest", "Panodaki linke git önerisi", Sec.GENEL, true),
        SBool("desktop_default", "Varsayılan olarak masaüstü sitesi", Sec.GENEL, false),
        SBool(
            "google_compat", "Google giriş uyumluluk modu", Sec.GENEL, true,
            "Tarayıcı kimliğini Chrome gibi gösterir. Google kuralları değişirse çalışmayabilir."
        ),
        SInt("text_zoom", "Sayfa yazı boyutu", Sec.GENEL, 100, 50, 200, "%"),
        SBool("web_dark", "Sayfaları koyu göster (deneysel)", Sec.GENEL, false),
        SText("translate_lang", "Sayfa çevirisi dili", Sec.GENEL, "tr", "Dil kodu: tr, en, de ..."),
        SBool("history_on", "Geçmişi kaydet", Sec.GENEL, true),
        SBool("autofill", "Android otomatik doldurma", Sec.GENEL, true),

        // ---- Gorunum
        SChoice(
            "theme", "Tema", Sec.GORUNUM, "system",
            listOf("system" to "Sistem", "light" to "Açık", "dark" to "Koyu", "amoled" to "AMOLED siyah")
        ),
        SBool("dynamic", "Dinamik renk (duvar kağıdından)", Sec.GORUNUM, false, "Açıksa vurgu rengi yok sayılır."),
        SChoice(
            "accent", "Vurgu rengi", Sec.GORUNUM, "purple",
            listOf(
                "purple" to "Mor", "blue" to "Mavi", "green" to "Yeşil",
                "orange" to "Turuncu", "red" to "Kırmızı", "pink" to "Pembe"
            )
        ),
        SChoice("bar_pos", "Adres çubuğu", Sec.GORUNUM, "bottom", listOf("bottom" to "Altta", "top" to "Üstte")),
        SChoice(
            "tab_view", "Sekme görünümü", Sec.GORUNUM, "grid",
            listOf("grid" to "Kart ızgarası", "list" to "Dikey liste", "hscroll" to "Yatay kartlar")
        ),
        SInt("ui_font", "Arayüz yazı boyutu", Sec.GORUNUM, 100, 80, 140, "%"),
        SChoice(
            "float_pos", "Yüzen kilit düğmesi yeri", Sec.GORUNUM, "right",
            listOf("right" to "Sağ", "left" to "Sol", "off" to "Gizle")
        ),

        // ---- Sekmeler
        SBool("tab_swipe_close", "Kaydırarak sekme kapat", Sec.SEKME, true),
        SInt("sleep_min", "Arka plan sekmelerini uyut", Sec.SEKME, 10, 0, 180, "dk", "0 = kapalı. Uyuyan sekme belleği boşaltır, açınca yeniden yüklenir."),
        SBool("swipe_bar", "Adres çubuğunu kaydırarak sekme değiştir", Sec.SEKME, true),
        SBool("pinned_first", "Sabit sekmeler listenin başında", Sec.SEKME, true),
        SBool("confirm_close_pinned", "Sabit sekmeyi kapatırken sor", Sec.SEKME, true),

        // ---- Kilit ve gizlilik
        SBool("lock_on_leave", "Uygulamadan çıkınca kilitle", Sec.KILIT, true),
        SBool("lock_on_screen_off", "Ekran kapanınca kilitle", Sec.KILIT, true),
        SBool("lock_on_idle", "Boşta kalınca kilitle", Sec.KILIT, false),
        SInt("idle_minutes", "Boşta kalma süresi", Sec.KILIT, 5, 1, 60, "dk"),
        SBool("hide_locked", "Kilitli sekmeler listede görünmesin", Sec.KILIT, true, "Gizli sekmeye ulaşmak için sekme ekranındaki arama kutusuna sekmenin şifresini yaz."),
        SBool("lock_flip", "Telefonu yüzüstü çevirince kilitle", Sec.KILIT, true),
        SBool("lock_shake", "Sallayınca kilitle", Sec.KILIT, true),
        SInt("shake_sens", "Sallama hassasiyeti", Sec.KILIT, 3, 1, 10, "", "Düşük değer = daha sert sallamak gerekir."),
        SBool("lock_volume", "Ses tuşuna iki kez basınca kilitle", Sec.KILIT, true),
        SBool("bio_unlock", "Parmak izi ile açmaya izin ver", Sec.KILIT, true, "Şifre her zaman yedek kalır."),
        SChoice(
            "break_default", "Şifre molası (varsayılan süre)", Sec.KILIT, "15",
            listOf("5" to "5 dk", "15" to "15 dk", "60" to "1 saat", "session" to "Uygulama kapanana kadar")
        ),
        SInt("attempts_free", "Gecikmesiz yanlış deneme hakkı", Sec.KILIT, 3, 1, 10),
        SInt("lock_delay_sec", "Yanlış denemede bekleme (sn)", Sec.KILIT, 30, 5, 600, "sn", "Her yeni yanlışta ikiye katlanır."),
        SChoice(
            "block_shots", "Ekran görüntüsünü engelle", Sec.KILIT, "locked",
            listOf("off" to "Hiç", "locked" to "Sadece kilitli içerikte", "always" to "Her zaman")
        ),
        SBool("clear_on_exit", "Çıkışta verileri temizle", Sec.KILIT, false),
        SBool("clear_cookies", "  Çerezleri temizle", Sec.KILIT, true),
        SBool("clear_cache", "  Önbelleği temizle", Sec.KILIT, true),
        SBool("clear_history", "  Geçmişi temizle", Sec.KILIT, false),
        SText("keep_login_sites", "Çıkışta oturumu korunacak siteler", Sec.KILIT, "", "Alan adları, virgülle: google.com, youtube.com"),

        // ---- Engelleyici
        SBool("adblock", "Reklam engelleyici", Sec.ENGEL, true),
        SBool("trackers", "İzleyici engelleme", Sec.ENGEL, true),
        SBool("block_popups", "Pop-up ve habersiz yeni sekme engeli", Sec.ENGEL, true),
        SBool("block_redirects", "Otomatik yönlendirme engeli", Sec.ENGEL, true),
        SBool("cookie_banner", "Çerez uyarılarını gizle", Sec.ENGEL, true),
        SText("filter_url", "Filtre listesi adresi", Sec.ENGEL, "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", "hosts biçiminde liste."),
        SInt("filter_days", "Filtreyi otomatik güncelle", Sec.ENGEL, 7, 0, 30, "gün", "0 = otomatik güncelleme yok."),
        SAction("act_filter_update", "Filtre listesini şimdi güncelle", Sec.ENGEL, "Güncelle"),

        // ---- Site ayarlari
        SText("sites_desktop", "Her zaman masaüstü modunda açılacak siteler", Sec.SITE, "", "Alan adları, virgülle."),
        SText("sites_nojs", "JavaScript kapalı siteler", Sec.SITE, "", "Alan adları, virgülle."),
        SText("sites_noblock", "Engelleyicinin çalışmayacağı siteler", Sec.SITE, "", "Alan adları, virgülle."),

        // ---- Video hareketleri (sayfa ici)
        SBool("vl_enabled", "Sayfa içi video hareketleri", Sec.VIDEO, true),
        SBool("vl_on_youtube", "YouTube'da da çalışsın", Sec.VIDEO, false, "YouTube kendi çift tıklamasını kullanır, çakışabilir."),
        SChoice("vl_dt_left", "Sol çift tıklama", Sec.VIDEO, "seek_back", dtFns),
        SChoice("vl_dt_center", "Orta çift tıklama", Sec.VIDEO, "play_pause", dtFns),
        SChoice("vl_dt_right", "Sağ çift tıklama", Sec.VIDEO, "seek_fwd", dtFns),
        SInt("vl_seek_back", "Geri sarma süresi", Sec.VIDEO, 10, 1, 300, "sn"),
        SInt("vl_seek_fwd", "İleri sarma süresi", Sec.VIDEO, 10, 1, 300, "sn"),
        SChoice(
            "vl_zone_layout", "Kaydırma bölgesi düzeni", Sec.VIDEO, "split",
            listOf("split" to "Sol ve sağ kenar ayrı", "right" to "İkisi de sağda (üst/alt)", "left" to "İkisi de solda (üst/alt)")
        ),
        SChoice("vl_zone_a", "Birinci bölge (sol veya üst)", Sec.VIDEO, "bright", zoneFns),
        SChoice("vl_zone_b", "İkinci bölge (sağ veya alt)", Sec.VIDEO, "volume", zoneFns),
        SInt("vl_edge", "Kenar bölgesi genişliği", Sec.VIDEO, 30, 10, 45, "%"),
        SBool("vl_hswipe", "Yatay kaydırarak sarma", Sec.VIDEO, true),
        SInt("vl_hsens", "Yatay sarma hassasiyeti", Sec.VIDEO, 5, 1, 10),
        SBool("vl_longpress", "Basılı tutunca hızlı oynat", Sec.VIDEO, true),
        SChoice(
            "vl_lp_rate", "Basılı tutma hızı", Sec.VIDEO, "2",
            listOf("1.5" to "1.5x", "2" to "2x", "3" to "3x", "4" to "4x")
        ),
        SBool("vl_osd", "Ekranda gösterge çıkar", Sec.VIDEO, true),
        SBool("yt_quality_lock", "YouTube'da kaliteyi yüksekte tut", Sec.VIDEO, true, "Otomatik kalite düşürmeyi engellemeye çalışır."),
        SChoice(
            "yt_quality", "YouTube kalite tavanı", Sec.VIDEO, "max",
            listOf("max" to "En yüksek", "hd2160" to "2160p", "hd1440" to "1440p", "hd1080" to "1080p", "hd720" to "720p")
        ),

        // ---- Video goruntusu
        SBool("vf_enabled", "Görüntü filtreleri", Sec.GORUNTU, true),
        SChoice(
            "vf_profile", "Profil", Sec.GORUNTU, "off",
            listOf(
                "off" to "Kapalı", "custom" to "Kendi ayarlarım", "cinema" to "Sinema", "vivid" to "Canlı",
                "dark_scene" to "Karanlık sahne", "daylight" to "Gün ışığı", "night" to "Gece",
                "anime" to "Anime", "fix_low_res" to "Düşük çözünürlük düzelt"
            )
        ),
        SBool("vf_auto_low", "720p ve altı videolarda 'Düşük çözünürlük düzelt' uygula", Sec.GORUNTU, false),
        SInt("vf_brightness", "Parlaklık", Sec.GORUNTU, 100, 50, 200, "%"),
        SInt("vf_contrast", "Kontrast", Sec.GORUNTU, 100, 50, 200, "%"),
        SInt("vf_saturation", "Doygunluk", Sec.GORUNTU, 100, 0, 250, "%"),
        SInt("vf_gamma", "Gama (gölgeleri aç)", Sec.GORUNTU, 100, 50, 200, "%"),
        SInt("vf_temp", "Renk sıcaklığı (soğuk - sıcak)", Sec.GORUNTU, 0, -100, 100),
        SInt("vf_hue", "Renk tonu", Sec.GORUNTU, 0, -180, 180, "°"),
        SInt("vf_sharp", "Netlik", Sec.GORUNTU, 0, 0, 100, "%", "Kenarları belirginleştirir, yeni detay eklemez."),
        SInt("vf_r", "Kırmızı kanal", Sec.GORUNTU, 100, 50, 150, "%"),
        SInt("vf_g", "Yeşil kanal", Sec.GORUNTU, 100, 50, 150, "%"),
        SInt("vf_b", "Mavi kanal", Sec.GORUNTU, 100, 50, 150, "%"),
        SInt("vf_blue", "Mavi ışık azaltma", Sec.GORUNTU, 0, 0, 100, "%"),
        SChoice("vf_aspect", "Görüntü oranı modu", Sec.GORUNTU, "fit", aspects),
        SInt("vf_zoom", "Yakınlaştırma", Sec.GORUNTU, 100, 100, 300, "%"),

        // ---- Kale Oynatici
        SBool("kp_open_direct", "Doğrudan video bağlantılarını Kale Oynatıcı'da aç", Sec.KALEPLAYER, true),
        SChoice(
            "kp_theme", "Oynatıcı teması", Sec.KALEPLAYER, "classic",
            listOf("classic" to "Klasik", "cinema" to "Sinema", "youtube" to "YouTube tarzı")
        ),
        SBool("kp_max_quality", "En yüksek kaliteyi kilitle (otomatik düşürme yok)", Sec.KALEPLAYER, true),
        SBool("kp_resume", "Kaldığın yerden devam et", Sec.KALEPLAYER, true),
        SInt("kp_boost", "Ses yükseltme", Sec.KALEPLAYER, 100, 100, 300, "%"),
        SInt("kp_hide_sec", "Kontroller kaybolma süresi", Sec.KALEPLAYER, 4, 2, 10, "sn"),
        SText("kp_speed_list", "Hız ön ayarları", Sec.KALEPLAYER, "0.5,0.75,1,1.25,1.5,2,3", "Virgülle ayır."),
        SBool("kp_remaining", "Kalan süreyi göster", Sec.KALEPLAYER, false),
        SBool("kp_auto_landscape", "Videoyu yatay aç", Sec.KALEPLAYER, true),
        SBool("kp_bg_audio", "Arka planda ses çalmaya devam etsin", Sec.KALEPLAYER, false, "Android uzun süre sonra durdurabilir."),
        SBool("kp_pip", "Resim içinde resim", Sec.KALEPLAYER, true),
        SInt("kp_sub_size", "Altyazı boyutu", Sec.KALEPLAYER, 100, 50, 200, "%"),
        SChoice(
            "kp_sub_color", "Altyazı rengi", Sec.KALEPLAYER, "white",
            listOf("white" to "Beyaz", "yellow" to "Sarı", "cyan" to "Camgöbeği")
        ),

        // ---- Indirme
        SBool("dl_confirm", "İndirmeden önce sor", Sec.INDIRME, true),
        SInt("dl_connections", "Bir dosya için bağlantı sayısı", Sec.INDIRME, 4, 1, 16),
        SInt("dl_parallel", "Aynı anda indirilen dosya", Sec.INDIRME, 2, 1, 5),
        SBool("dl_wifi_only", "Sadece Wi-Fi'de indir", Sec.INDIRME, false),
        SInt("dl_retries", "Hatada yeniden deneme", Sec.INDIRME, 5, 0, 20),
        SInt("dl_speed_limit", "Hız sınırı (KB/sn)", Sec.INDIRME, 0, 0, 50000, "KB/sn", "0 = sınırsız."),
        SText("dl_name_template", "Dosya adı şablonu", Sec.INDIRME, "{name}", "{name}, {date}, {host} kullanılabilir."),
        SBool("dl_by_type", "Türüne göre klasöre ayır", Sec.INDIRME, true),
        SBool("dl_private", "Kilitli indirmeler (galeride görünmez)", Sec.INDIRME, false, "Dosyalar uygulamanın özel alanında kalır."),
        SBool("dl_apk_warn", "APK ve riskli dosya uyarısı", Sec.INDIRME, true),
        SBool("dl_notify", "Bildirim göster", Sec.INDIRME, true),
        SBool("dl_auto_open", "Bitince otomatik aç", Sec.INDIRME, false),
        SInt("dl_min_free_mb", "Boş alan alt sınırı", Sec.INDIRME, 200, 0, 2000, "MB"),
        SBool("dl_schedule_on", "Zamanlama (sadece belirli saatlerde indir)", Sec.INDIRME, false),
        SInt("dl_schedule_from", "Başlangıç saati", Sec.INDIRME, 2, 0, 23, ":00"),
        SInt("dl_schedule_to", "Bitiş saati", Sec.INDIRME, 7, 0, 23, ":00"),

        // ---- Depolama ve hiz
        SChoice(
            "cache_mode", "Önbellek modu", Sec.DEPO, "default",
            listOf("default" to "Varsayılan", "prefer_cache" to "Hız öncelikli (önce önbellek)", "network" to "Ağ öncelikli (önbellek yok)")
        ),
        SAction("act_clear_cache", "Önbelleği temizle", Sec.DEPO, "Temizle"),
        SAction("act_clear_cookies", "Çerezleri temizle", Sec.DEPO, "Temizle"),
        SAction("act_clear_history", "Geçmişi temizle", Sec.DEPO, "Temizle"),
        SAction("act_storage", "Depolama kullanımı", Sec.DEPO, "Göster"),

        // ---- Yeni sekme
        SBool("nt_clock", "Saat ve tarih göster", Sec.YENISEKME, true),
        SBool("nt_shortcuts", "Kısayolları göster", Sec.YENISEKME, true),
        SBool("nt_frequent", "Sık kullanılan siteleri öner", Sec.YENISEKME, true),
        SAction("act_pick_wallpaper", "Arka plan resmi seç", Sec.YENISEKME, "Seç"),
        SAction("act_clear_wallpaper", "Arka plan resmini kaldır", Sec.YENISEKME, "Kaldır"),

        // ---- Yedek ve veri
        SAction("act_set_app_pass", "Tarayıcı şifresi belirle / değiştir", Sec.VERI, "Ayarla"),
        SAction("act_remove_app_pass", "Tarayıcı şifresini kaldır", Sec.VERI, "Kaldır"),
        SAction("act_new_recovery", "Yeni kurtarma anahtarı üret", Sec.VERI, "Üret"),
        SAction("act_backup_export", "Şifreli yedek al", Sec.VERI, "Yedekle", "Yer imleri ve ayarlar. Kilit şifreleri dahil edilmez."),
        SAction("act_backup_import", "Yedekten geri yükle", Sec.VERI, "Seç"),
        SAction("act_show_log", "Hata günlüğü", Sec.VERI, "Aç")
    )

    val byKey: Map<String, SDef> = all.associateBy { it.key }
}

/** Ayarlara erisim. Compose icinde okunursa deger degisince ekran otomatik tazelenir. */
object P {
    private lateinit var sp: SharedPreferences
    private var rev by mutableIntStateOf(0)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("kale_settings", Context.MODE_PRIVATE)
    }

    fun b(k: String): Boolean {
        @Suppress("UNUSED_VARIABLE") val r = rev
        val d = (Reg.byKey[k] as? SBool)?.def ?: false
        return try { sp.getBoolean(k, d) } catch (e: ClassCastException) { d }
    }

    fun i(k: String): Int {
        @Suppress("UNUSED_VARIABLE") val r = rev
        val d = (Reg.byKey[k] as? SInt)?.def ?: 0
        return try { sp.getInt(k, d) } catch (e: ClassCastException) { d }
    }

    fun s(k: String): String {
        @Suppress("UNUSED_VARIABLE") val r = rev
        val def = when (val d = Reg.byKey[k]) {
            is SChoice -> d.def
            is SText -> d.def
            else -> ""
        }
        return try { sp.getString(k, def) ?: def } catch (e: ClassCastException) { def }
    }

    /** Yuzde degerini 1.0 tabanli orana cevirir (100 -> 1.0). */
    fun f(k: String): Float = i(k) / 100f

    fun setB(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply(); rev++ }
    fun setI(k: String, v: Int) { sp.edit().putInt(k, v).apply(); rev++ }
    fun setS(k: String, v: String) { sp.edit().putString(k, v).apply(); rev++ }
    fun reset(k: String) { sp.edit().remove(k).apply(); rev++ }

    /** Yedek icin: yalnizca kayitli (degistirilmis) ayarlar. */
    fun snapshot(): Map<String, Any?> = sp.all

    fun restore(map: Map<String, Any?>) {
        val e = sp.edit()
        for ((k, v) in map) {
            if (Reg.byKey[k] == null) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putInt(k, v.toInt())
                is String -> e.putString(k, v)
            }
        }
        e.apply()
        rev++
    }

    /** "a.com, b.com" gibi alan adi listesi ayarini dizi olarak verir. */
    fun domains(k: String): List<String> =
        s(k).split(',', ';', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun hostMatches(k: String, host: String?): Boolean {
        if (host == null) return false
        val h = host.lowercase()
        return domains(k).any { h == it || h.endsWith(".$it") }
    }
}

/** Video goruntu filtresi degerleri (hepsi 1.0 = degismez, yuzde degil oran). */
data class VF(
    val on: Boolean = false,
    val b: Float = 1f, val c: Float = 1f, val s: Float = 1f, val g: Float = 1f,
    val temp: Float = 0f,      // -1 (soguk) .. +1 (sicak)
    val hue: Float = 0f,       // derece
    val sharp: Float = 0f,     // 0..1
    val r: Float = 1f, val gg: Float = 1f, val bb: Float = 1f,
    val blue: Float = 0f       // 0..1 mavi isik azaltma
)

object VideoProfiles {
    fun preset(id: String): VF = when (id) {
        "cinema" -> VF(on = true, b = 0.98f, c = 1.10f, s = 0.95f, temp = 0.10f, sharp = 0.10f)
        "vivid" -> VF(on = true, b = 1.02f, c = 1.12f, s = 1.40f, sharp = 0.20f)
        "dark_scene" -> VF(on = true, b = 1.25f, c = 1.05f, s = 1.05f, g = 1.30f)
        "daylight" -> VF(on = true, b = 1.15f, c = 1.15f, s = 1.10f)
        "night" -> VF(on = true, b = 0.90f, temp = 0.25f, blue = 0.40f)
        "anime" -> VF(on = true, b = 1.02f, c = 1.08f, s = 1.25f, sharp = 0.25f)
        "fix_low_res" -> VF(on = true, c = 1.12f, s = 1.12f, sharp = 0.30f)
        else -> VF()
    }

    fun custom(): VF = VF(
        on = true,
        b = P.f("vf_brightness"), c = P.f("vf_contrast"), s = P.f("vf_saturation"), g = P.f("vf_gamma"),
        temp = P.i("vf_temp") / 100f, hue = P.i("vf_hue").toFloat(), sharp = P.i("vf_sharp") / 100f,
        r = P.f("vf_r"), gg = P.f("vf_g"), bb = P.f("vf_b"), blue = P.i("vf_blue") / 100f
    )

    /** Ayarlara gore gecerli filtre. */
    fun current(): VF {
        if (!P.b("vf_enabled")) return VF()
        return when (val p = P.s("vf_profile")) {
            "off" -> VF()
            "custom" -> custom()
            else -> preset(p)
        }
    }

    fun toJson(v: VF): JSONObject = JSONObject().apply {
        put("on", v.on); put("b", v.b.toDouble()); put("c", v.c.toDouble()); put("s", v.s.toDouble())
        put("g", v.g.toDouble()); put("temp", v.temp.toDouble()); put("hue", v.hue.toDouble())
        put("sharp", v.sharp.toDouble()); put("r", v.r.toDouble()); put("gg", v.gg.toDouble())
        put("bb", v.bb.toDouble()); put("blue", v.blue.toDouble())
    }
}

/** Sayfa ici betigin (assets/kale.js) okuyacagi yapilandirma. */
object PageConfig {
    fun json(): String {
        val o = JSONObject()
        o.put("layer", P.b("vl_enabled"))
        o.put("onYoutube", P.b("vl_on_youtube"))
        o.put("dtL", P.s("vl_dt_left")); o.put("dtC", P.s("vl_dt_center")); o.put("dtR", P.s("vl_dt_right"))
        o.put("back", P.i("vl_seek_back")); o.put("fwd", P.i("vl_seek_fwd"))
        o.put("zoneLayout", P.s("vl_zone_layout")); o.put("zoneA", P.s("vl_zone_a")); o.put("zoneB", P.s("vl_zone_b"))
        o.put("edge", P.i("vl_edge"))
        o.put("hswipe", P.b("vl_hswipe")); o.put("hsens", P.i("vl_hsens"))
        o.put("longpress", P.b("vl_longpress")); o.put("lpRate", P.s("vl_lp_rate").toDoubleOrNull() ?: 2.0)
        o.put("osd", P.b("vl_osd"))
        o.put("vf", VideoProfiles.toJson(VideoProfiles.current()))
        o.put("autoLow", P.b("vf_enabled") && P.b("vf_auto_low"))
        o.put("low", VideoProfiles.toJson(VideoProfiles.preset("fix_low_res")))
        o.put("aspect", P.s("vf_aspect")); o.put("zoom", P.i("vf_zoom") / 100.0)
        o.put("ytLock", P.b("yt_quality_lock")); o.put("ytMax", P.s("yt_quality"))
        o.put("cookieBanner", P.b("cookie_banner"))
        return o.toString()
    }
}
