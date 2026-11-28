@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.kale.browser

import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.View

@Composable
fun Root(act: MainActivity) {
    val locked = Locks.appLocked
    val fs = UI.fullscreenView
    val cur = TabManager.current
    val needSecure = when (P.s("block_shots")) {
        "always" -> true
        "locked" -> locked || Guest.on || cur?.hasLock == true
        else -> false
    }
    SideEffect { act.setSecure(needSecure) }
    LaunchedEffect(fs != null) { act.setImmersiveMode(fs != null) }

    BackHandler {
        when {
            Locks.appLocked -> act.moveTaskToBack(true)
            UI.fullscreenView != null -> act.hideCustomView()
            UI.editing -> UI.editing = false
            UI.screen != Screen.BROWSER -> UI.screen = Screen.BROWSER
            UI.findOpen -> {
                UI.findOpen = false
                TabManager.current?.web?.clearMatches()
            }
            else -> {
                val w = TabManager.current?.web
                if (w != null && w.canGoBack()) w.goBack() else act.moveTaskToBack(true)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            when (UI.screen) {
                Screen.BROWSER -> BrowserScreen(act)
                Screen.TABS -> TabsScreen(act)
                Screen.SETTINGS -> SettingsScreen(act)
                Screen.DOWNLOADS -> DownloadsScreen(onBack = { UI.screen = Screen.BROWSER })
                Screen.HISTORY -> HistoryScreen(act)
                Screen.BOOKMARKS -> BookmarksScreen(act)
                Screen.LOG -> LogScreen()
                Screen.STORAGE -> StorageScreen()
            }
        }
        if (fs != null) FullscreenHost(fs)
        GlobalDialogs(act)
        if (locked) AppLockOverlay(act)
    }
}

@Composable
fun FullscreenHost(v: View) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(Color.BLACK)
                (v.parent as? ViewGroup)?.removeView(v)
                addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        },
        onRelease = { f -> f.removeAllViews() }
    )
}

@Composable
private fun MenuRow(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
    }
}

@Composable
fun GlobalDialogs(act: MainActivity) {
    val hit = UI.hit
    if (hit != null) HitDialog(act, hit)
    val perm = UI.perm
    if (perm != null) PermDialog(perm)
    val dc = UI.dlConfirm
    if (dc != null) DlConfirmDialog(act, dc)
    val risky = UI.riskyConfirm
    if (risky != null) RiskyDialog(act, risky)
    if (UI.capturedOpen) CapturedDialog(act)
    if (UI.firstRunAsk) FirstRunDialog(act)
    PassFlowHost(act)
}

@Composable
private fun HitDialog(act: MainActivity, h: HitInfo) {
    val clip = LocalClipboardManager.current
    val close = { UI.hit = null }
    fun download(u: String) {
        val tab = TabManager.current
        act.startDownload(
            DlRequest(
                u, Downloads.guessFileName(u, null, null), tab?.pageUrl?.ifBlank { null },
                tab?.web?.settings?.userAgentString, CookieManager.getInstance().getCookie(u), null, -1L
            )
        )
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(h.url, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) },
        text = {
            Column {
                if (h.type == 1) {
                    MenuRow("Yeni sekmede aç") { TabManager.newTab(h.url, true); close() }
                    MenuRow("Arka planda aç") { TabManager.newTab(h.url, false); act.toast("Arka planda açıldı"); close() }
                    MenuRow("Bağlantıyı kopyala") { clip.setText(AnnotatedString(h.url)); act.toast("Kopyalandı"); close() }
                    MenuRow("Bağlantıyı indir") { download(h.url); close() }
                    MenuRow("Paylaş") { act.shareText(h.url); close() }
                    if (h.img != null) MenuRow("Resmi indir") { download(h.img); close() }
                } else {
                    MenuRow("Resmi yeni sekmede aç") { TabManager.newTab(h.url, true); close() }
                    MenuRow("Resmi indir") { download(h.url); close() }
                    MenuRow("Resim adresini kopyala") { clip.setText(AnnotatedString(h.url)); act.toast("Kopyalandı"); close() }
                    MenuRow("Paylaş") { act.shareText(h.url); close() }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = close) { Text("Kapat") } }
    )
}

@Composable
private fun PermDialog(p: SitePerm) {
    AlertDialog(
        onDismissRequest = { p.onDeny() },
        title = { Text("İzin isteniyor") },
        text = { Text("${p.origin} şuna erişmek istiyor: ${p.labels.joinToString(", ")}") },
        confirmButton = { TextButton(onClick = { p.onAllow() }) { Text("İzin ver") } },
        dismissButton = { TextButton(onClick = { p.onDeny() }) { Text("Reddet") } }
    )
}

@Composable
private fun DlConfirmDialog(act: MainActivity, c: DlConfirm) {
    var name by remember(c) { mutableStateOf(c.req.fileName ?: "") }
    AlertDialog(
        onDismissRequest = { UI.dlConfirm = null },
        title = { Text("İndir") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Dosya adı") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${c.sizeText} · ${Web.hostOf(c.req.url)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                UI.dlConfirm = null
                act.afterConfirm(c.req.copy(fileName = name.ifBlank { c.req.fileName }))
            }) { Text("İndir") }
        },
        dismissButton = { TextButton(onClick = { UI.dlConfirm = null }) { Text("Vazgeç") } }
    )
}

@Composable
private fun RiskyDialog(act: MainActivity, req: DlRequest) {
    AlertDialog(
        onDismissRequest = { UI.riskyConfirm = null },
        title = { Text("Riskli dosya") },
        text = {
            Text("${req.fileName} uygulama veya çalıştırılabilir bir dosya. Telefonuna zarar verebilir. Kaynağa güveniyorsan devam et.")
        },
        confirmButton = {
            TextButton(onClick = {
                UI.riskyConfirm = null
                act.enqueueDownload(req)
            }) { Text("Yine de indir") }
        },
        dismissButton = { TextButton(onClick = { UI.riskyConfirm = null }) { Text("Vazgeç") } }
    )
}

@Composable
private fun FirstRunDialog(act: MainActivity) {
    val done = {
        act.getSharedPreferences("kale_lock", Context.MODE_PRIVATE).edit().putBoolean("first_run_done", true).apply()
        UI.firstRunAsk = false
    }
    AlertDialog(
        onDismissRequest = { done() },
        title = { Text("Tarayıcı şifresi") },
        text = { Text("İstersen Kale'yi açarken sorulacak bir şifre belirle. Sekme şifrelerinden ayrıdır, istediğin zaman Ayarlar'dan değiştirebilirsin.") },
        confirmButton = {
            TextButton(onClick = {
                done()
                UI.passFlow = PassFlow.SetApp
            }) { Text("Şifre belirle") }
        },
        dismissButton = { TextButton(onClick = { done() }) { Text("Şimdi değil") } }
    )
}

@Composable
private fun CapturedDialog(act: MainActivity) {
    val tab = TabManager.current
    val clip = LocalClipboardManager.current
    val close = { UI.capturedOpen = false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Sayfadaki medya") },
        text = {
            if (tab == null || tab.captured.isEmpty()) {
                Text("Bu sayfada yakalanan video veya ses yok.")
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(tab.captured.toList()) { c ->
                        val name = c.url.substringBefore('?').substringAfterLast('/').ifBlank { c.url }
                        Column(Modifier.fillMaxWidth()) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                c.kind.uppercase() + " · " + Web.hostOf(c.url),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row {
                                TextButton(onClick = {
                                    val ua = tab.web?.settings?.userAgentString
                                    close()
                                    act.openPlayer(c.url, tab.displayTitle, c.referer, ua, CookieManager.getInstance().getCookie(c.url))
                                }) { Text("Oynat") }
                                if (c.kind != "m3u8" && c.kind != "mpd") {
                                    TextButton(onClick = {
                                        close()
                                        act.startDownload(
                                            DlRequest(
                                                c.url, Downloads.guessFileName(c.url, null, null), c.referer,
                                                tab.web?.settings?.userAgentString,
                                                CookieManager.getInstance().getCookie(c.url), null, -1L
                                            )
                                        )
                                    }) { Text("İndir") }
                                }
                                TextButton(onClick = {
                                    clip.setText(AnnotatedString(c.url))
                                    act.toast("Kopyalandı")
                                }) { Text("Kopyala") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Kapat") } }
    )
}
