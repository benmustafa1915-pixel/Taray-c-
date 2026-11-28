@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.kale.browser

import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.Color

@Composable
fun BrowserScreen(act: MainActivity) {
    val tab = TabManager.current
    if (tab == null) {
        Box(Modifier.fillMaxSize())
        return
    }
    val bottom = P.s("bar_pos") == "bottom"
    var query by remember { mutableStateOf(TextFieldValue("")) }
    LaunchedEffect(UI.editing) {
        if (UI.editing) query = TextFieldValue(tab.url, TextRange(0, tab.url.length))
    }

    Column(Modifier.fillMaxSize()) {
        if (!bottom) ToolBar(act, tab, query, { query = it })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab.locked -> TabLockOverlay(tab, act)
                !tab.hasPage -> NewTabPage(act, tab)
                else -> WebHost(tab)
            }
            if (tab.hasPage && !tab.locked && tab.progress < 100) {
                LinearProgressIndicator(
                    progress = { tab.progress / 100f },
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                )
            }
            if (UI.findOpen && tab.hasPage && !tab.locked) {
                FindBar(tab, Modifier.align(Alignment.TopCenter))
            }
            if (!tab.locked && tab.captured.isNotEmpty() && !UI.editing) {
                AssistChip(
                    onClick = { UI.capturedOpen = true },
                    label = { Text("Medya (${tab.captured.size})") },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = if (UI.findOpen) 60.dp else 8.dp, end = 8.dp)
                )
            }
            val fp = P.s("float_pos")
            if (fp != "off" && !tab.locked && !UI.editing && (Locks.hasAppPass() || TabManager.tabs.any { it.hasLock })) {
                SmallFloatingActionButton(
                    onClick = { Locks.lockEverything(true) },
                    modifier = Modifier
                        .align(if (fp == "left") Alignment.BottomStart else Alignment.BottomEnd)
                        .padding(14.dp)
                ) { Icon(Icons.Default.Lock, "Hepsini kilitle") }
            }
            if (UI.editing) Suggestions(act, tab, query)
        }
        if (bottom) ToolBar(act, tab, query, { query = it })
    }
}

@Composable
fun WebHost(tab: Tab) {
    val rev = tab.rev
    val wv = remember(tab.id, rev) { TabManager.ensureWeb(tab) }
    if (wv == null) {
        Box(Modifier.fillMaxSize())
        return
    }
    key(tab.id, rev) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> FrameLayout(ctx) },
            update = { frame ->
                if (frame.childCount != 1 || frame.getChildAt(0) !== wv) {
                    frame.removeAllViews()
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    frame.addView(wv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    wv.onResume()
                }
            },
            onRelease = { frame ->
                (frame.getChildAt(0) as? WebView)?.onPause()
                frame.removeAllViews()
            }
        )
    }
}

@Composable
private fun FindBar(tab: Tab, modifier: Modifier) {
    var q by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    val w = tab.web
    LaunchedEffect(w) {
        w?.setFindListener { active, total, _ ->
            info = if (total == 0) "Yok" else "${active + 1}/$total"
        }
    }
    Surface(modifier.fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = q,
                onValueChange = {
                    q = it
                    if (it.isEmpty()) {
                        w?.clearMatches()
                        info = ""
                    } else w?.findAllAsync(it)
                },
                singleLine = true,
                placeholder = { Text("Sayfada ara") },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
            Text(info, style = MaterialTheme.typography.bodySmall)
            IconButton(onClick = { w?.findNext(false) }) { Icon(Icons.Default.ArrowDropDown, "Önceki", Modifier.size(28.dp)) }
            IconButton(onClick = {
                UI.findOpen = false
                w?.clearMatches()
            }) { Icon(Icons.Default.Close, "Kapat") }
        }
    }
}

@Composable
private fun ToolBar(act: MainActivity, tab: Tab, query: TextFieldValue, onQuery: (TextFieldValue) -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        if (UI.editing) {
            AddressEditor(act, tab, query, onQuery)
        } else {
            NormalBar(act, tab)
        }
    }
}

@Composable
private fun AddressEditor(act: MainActivity, tab: Tab, query: TextFieldValue, onQuery: (TextFieldValue) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun submit() {
        val t = query.text
        UI.editing = false
        if (t.isNotBlank()) act.navigateCurrent(t)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { UI.editing = false }) { Icon(Icons.Default.ArrowBack, "Vazgeç") }
        TextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("Ara veya adres yaz") },
            shape = RoundedCornerShape(24.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            modifier = Modifier.weight(1f).focusRequester(focus)
        )
        if (query.text.isNotEmpty()) {
            IconButton(onClick = { onQuery(TextFieldValue("")) }) { Icon(Icons.Default.Close, "Temizle") }
        }
        IconButton(onClick = { act.startVoice() }) { Icon(Icons.Default.Mic, "Sesli arama") }
    }
}

@Composable
private fun NormalBar(act: MainActivity, tab: Tab) {
    var menu by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val count = TabManager.visible().size
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { tab.web?.let { if (it.canGoBack()) it.goBack() } },
            enabled = tab.canBack
        ) { Icon(Icons.Default.ArrowBack, "Geri") }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clickable { UI.editing = true }
                .pointerInput(tab.id) {
                    if (!P.b("swipe_bar")) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            val vis = TabManager.visible()
                            val i = vis.indexOfFirst { it.id == tab.id }
                            if (i >= 0 && vis.size > 1) {
                                if (drag < -120f) TabManager.select(vis[(i + 1) % vis.size])
                                else if (drag > 120f) TabManager.select(vis[(i - 1 + vis.size) % vis.size])
                            }
                            drag = 0f
                        },
                        onDragCancel = { drag = 0f },
                        onHorizontalDrag = { _, amount -> drag += amount }
                    )
                }
        ) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tab.hasPage && !tab.locked) {
                    Icon(
                        if (tab.secure) Icons.Default.Lock else Icons.Default.Warning,
                        null,
                        Modifier.size(15.dp),
                        tint = if (tab.secure) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(8.dp))
                }
                val label = when {
                    tab.locked -> "Kilitli sekme"
                    tab.hasPage && tab.host.isNotBlank() -> tab.host.removePrefix("www.")
                    else -> "Ara veya adres yaz"
                }
                Text(
                    label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                if (tab.hasPage && !tab.locked) {
                    IconButton(onClick = {
                        val w = tab.web
                        if (w != null) {
                            if (tab.progress < 100) w.stopLoading() else w.reload()
                        }
                    }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (tab.progress < 100) Icons.Default.Close else Icons.Default.Refresh,
                            "Yenile",
                            Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Box(
            Modifier
                .padding(horizontal = 6.dp)
                .size(34.dp)
                .border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(8.dp))
                .clickable { UI.go(Screen.TABS) },
            contentAlignment = Alignment.Center
        ) { Text("$count", style = MaterialTheme.typography.labelLarge) }

        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menü") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MainMenu(act, tab) { menu = false }
            }
        }
    }
}

@Composable
private fun MItem(close: () -> Unit, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, enabled = enabled, onClick = { close(); onClick() })
}

@Composable
private fun MainMenu(act: MainActivity, tab: Tab, close: () -> Unit) {
    val hasPage = tab.hasPage && tab.url.isNotBlank() && !tab.locked
    MItem(close, "Yeni sekme") { TabManager.newTab("", true) }
    if (tab.canForward) MItem(close, "İleri") { tab.web?.goForward() }
    if (hasPage) MItem(close, "Yenile") { tab.web?.reload() }
    if (hasPage && !Guest.on) {
        val marked = Db.isBookmarked(tab.url)
        MItem(close, if (marked) "Yer imini kaldır" else "Yer imi ekle") {
            val now = Db.toggleBookmark(tab.url, tab.displayTitle)
            act.toast(if (now) "Yer imi eklendi" else "Yer imi kaldırıldı")
        }
    }
    if (!Guest.on) {
        MItem(close, "Yer imleri") { UI.go(Screen.BOOKMARKS) }
        MItem(close, "Geçmiş") { UI.go(Screen.HISTORY) }
    }
    MItem(close, "İndirilenler") { UI.go(Screen.DOWNLOADS) }
    if (hasPage) {
        val desk = Web.isDesktop(tab, tab.host)
        MItem(close, if (desk) "Mobil site göster" else "Masaüstü sitesi göster") {
            tab.desktop = !desk
            tab.web?.let { w ->
                Web.applyPerSite(w, tab, tab.host)
                w.reload()
            }
        }
        MItem(close, "Sayfada ara") { UI.findOpen = true }
        MItem(close, "Paylaş") { act.shareText(tab.url) }
        MItem(close, "Sayfayı çevir") {
            Web.navigate(tab, "https://translate.google.com/translate?sl=auto&tl=" + P.s("translate_lang").ifBlank { "tr" } + "&u=" + Uri.encode(tab.url))
        }
        MItem(close, "Yazdır / PDF kaydet") { act.printPage(tab) }
        MItem(close, "Ana ekrana ekle") { act.pinShortcut(tab) }
    }
    MItem(close, if (tab.pinned) "Sekmeyi sabitlemeyi kaldır" else "Sekmeyi sabitle") {
        tab.pinned = !tab.pinned
        TabManager.schedulePersist()
    }
    if (tab.hasLock) {
        MItem(close, "Bu sekmeyi şimdi kilitle") { TabManager.lock(tab) }
        MItem(close, "Sekme kilidini kaldır") { UI.passFlow = PassFlow.RemoveTab(tab) }
    } else {
        MItem(close, "Sekmeyi kilitle") { UI.passFlow = PassFlow.SetTab(tab) }
    }
    MItem(close, "Hepsini kilitle") { Locks.lockEverything(true) }
    MItem(close, if (Guest.on) "Misafir modundan çık" else "Misafir modu") { TabManager.setGuest(!Guest.on) }
    if (TabManager.hasClosed()) MItem(close, "Kapatılan sekmeyi geri aç") { TabManager.reopenClosed() }
    MItem(close, "Ayarlar") { UI.go(Screen.SETTINGS) }
    MItem(close, "Çıkış") { act.finishAndRemoveTask() }
}

@Composable
private fun Suggestions(act: MainActivity, tab: Tab, query: TextFieldValue) {
    val clip = LocalClipboardManager.current
    val clipText = remember { if (P.b("clip_suggest")) clip.getText()?.text?.trim() else null }
    val q = query.text.trim()
    val rows = remember(q, Guest.on) {
        val out = ArrayList<Triple<String, String, String>>() // (etiket, alt yazi, gidilecek metin)
        if (q.isNotEmpty()) {
            out.add(Triple("Ara: $q", "Arama motoru", q))
            if (!q.contains(' ') && Url.looksLikeUrl(q)) {
                out.add(Triple("Git: $q", "Adres", q))
            }
            if (!Guest.on) {
                for (m in Db.bookmarks(q).take(3)) out.add(Triple(m.title.ifBlank { m.url }, "Yer imi · " + m.url, m.url))
                for (h in Db.history(q, 6)) out.add(Triple(h.title.ifBlank { h.url }, h.url, h.url))
            }
        } else if (!Guest.on) {
            for (h in Db.history("", 8)) out.add(Triple(h.title.ifBlank { h.url }, h.url, h.url))
        }
        out
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (clipText != null && Url.looksLikeUrl(clipText)) {
                item {
                    SuggestionRow(Icons.Default.Star, "Panodaki bağlantıya git", clipText) {
                        UI.editing = false
                        act.navigateCurrent(clipText)
                    }
                }
            }
            items(rows) { r ->
                SuggestionRow(if (r.second.startsWith("Arama")) Icons.Default.Search else Icons.Default.History, r.first, r.second) {
                    UI.editing = false
                    act.navigateCurrent(r.third)
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(
                sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
