package com.kale.browser

import android.view.View
import android.webkit.WebChromeClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Screen { BROWSER, TABS, SETTINGS, DOWNLOADS, HISTORY, BOOKMARKS, LOG, STORAGE }

/** Uzun basma menusu icin: type 1 = baglanti, 2 = resim. */
class HitInfo(val type: Int, val url: String, val img: String? = null)

/** Site izin istegi (kamera, mikrofon, konum). */
class SitePerm(val origin: String, val labels: List<String>, val onAllow: () -> Unit, val onDeny: () -> Unit)

class DlConfirm(val req: DlRequest, val sizeText: String)

sealed class PassFlow {
    object SetApp : PassFlow()
    object ChangeApp : PassFlow()
    object RemoveApp : PassFlow()
    object NewRecovery : PassFlow()
    object BackupExport : PassFlow()
    object BackupImport : PassFlow()
    class SetTab(val tab: Tab) : PassFlow()
    class RemoveTab(val tab: Tab) : PassFlow()
    class ShowRecovery(val key: String) : PassFlow()
    object Recover : PassFlow()
}

object UI {
    var screen by mutableStateOf(Screen.BROWSER)
    var fullscreenView by mutableStateOf<View?>(null)
    var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    var hit by mutableStateOf<HitInfo?>(null)
    var perm by mutableStateOf<SitePerm?>(null)
    var dlConfirm by mutableStateOf<DlConfirm?>(null)
    var riskyConfirm by mutableStateOf<DlRequest?>(null)
    var passFlow by mutableStateOf<PassFlow?>(null)
    var findOpen by mutableStateOf(false)
    var editRequest by mutableIntStateOf(0)
    var capturedOpen by mutableStateOf(false)
    var firstRunAsk by mutableStateOf(false)
    var editing by mutableStateOf(false)

    fun go(s: Screen) {
        if (s == Screen.TABS) TabManager.current?.let { TabManager.capture(it) }
        screen = s
    }
}
