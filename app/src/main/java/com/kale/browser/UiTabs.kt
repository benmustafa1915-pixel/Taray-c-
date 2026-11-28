@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.kale.browser

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TabsScreen(act: MainActivity) {
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var askClose by remember { mutableStateOf<Tab?>(null) }
    val view = P.s("tab_view")
    val cur = TabManager.current
    val all = TabManager.visible()
    val q = query.trim()
    val list = if (q.isEmpty()) all else all.filter {
        it.locked.not() && (it.title.contains(q, true) || it.url.contains(q, true))
    }

    fun requestClose(t: Tab) {
        if (t.pinned && P.b("confirm_close_pinned")) askClose = t else TabManager.close(t)
    }

    fun open(t: Tab) {
        TabManager.select(t)
        UI.screen = Screen.BROWSER
    }

    // Arama kutusuna kilitli bir sekmenin sifresi yazilirsa o sekme acilir.
    fun onQuery(v: String) {
        query = v
        val hit = TabManager.tryHiddenUnlock(v)
        if (hit != null) {
            TabManager.unlock(hit, Locks.breakMs(P.s("break_default")))
            query = ""
            open(hit)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = query,
                onValueChange = { onQuery(it) },
                singleLine = true,
                placeholder = { Text("Sekmelerde ara (${all.size})") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menü") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    TItem("Diğerlerini kapat (sabitler kalır)") { menu = false; TabManager.closeOthers(cur) }
                    TItem("Hepsini kapat (sabitler kalır)") { menu = false; TabManager.closeOthers(null) }
                    if (TabManager.hasClosed()) TItem("Kapatılan sekmeyi geri aç") { menu = false; TabManager.reopenClosed() }
                    TItem("Şifreli sekmeleri kilitle") { menu = false; Locks.lockEverything(true) }
                    TItem(if (Guest.on) "Misafir modundan çık" else "Misafir modu") { menu = false; TabManager.setGuest(!Guest.on) }
                    TItem("Görünüm: ızgara") { menu = false; P.setS("tab_view", "grid") }
                    TItem("Görünüm: liste") { menu = false; P.setS("tab_view", "list") }
                    TItem("Görünüm: yatay kartlar") { menu = false; P.setS("tab_view", "hscroll") }
                }
            }
        }
        if (Guest.on) {
            Text(
                "Misafir modu açık: şifreli sekmeler gizli.",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val pinned = list.filter { it.pinned }
            val others = list.filter { !it.pinned }
            val sectioned = P.b("pinned_first") && pinned.isNotEmpty() && q.isEmpty()
            when (view) {
                "list" -> LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (sectioned) item { SectionTitle("Sabitlenenler") }
                    items(if (sectioned) pinned else list, key = { it.id }) { t ->
                        TabRow(t, t.id == cur?.id, { open(t) }, { requestClose(t) })
                    }
                    if (sectioned) {
                        item { SectionTitle("Diğerleri") }
                        items(others, key = { it.id }) { t ->
                            TabRow(t, t.id == cur?.id, { open(t) }, { requestClose(t) })
                        }
                    }
                }
                "hscroll" -> LazyRow(
                    Modifier.fillMaxSize().padding(vertical = 24.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(list, key = { it.id }) { t ->
                        TabCard(t, t.id == cur?.id, Modifier.width(240.dp), { open(t) }, { requestClose(t) })
                    }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (sectioned) {
                        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Sabitlenenler") }
                        items(pinned, key = { it.id }) { t ->
                            TabCard(t, t.id == cur?.id, Modifier, { open(t) }, { requestClose(t) })
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Diğerleri") }
                        items(others, key = { it.id }) { t ->
                            TabCard(t, t.id == cur?.id, Modifier, { open(t) }, { requestClose(t) })
                        }
                    } else {
                        items(list, key = { it.id }) { t ->
                            TabCard(t, t.id == cur?.id, Modifier, { open(t) }, { requestClose(t) })
                        }
                    }
                }
            }
            if (list.isEmpty()) {
                Text(
                    if (q.isEmpty()) "Sekme yok" else "Eşleşen sekme yok",
                    Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { UI.go(Screen.HISTORY) }) { Icon(Icons.Default.History, "Geçmiş") }
                IconButton(onClick = { UI.go(Screen.DOWNLOADS) }) { Icon(Icons.Default.Download, "İndirilenler") }
                IconButton(onClick = {
                    TabManager.newTab("", true)
                    UI.screen = Screen.BROWSER
                    UI.editing = true
                }) { Icon(Icons.Default.Add, "Yeni sekme") }
                IconButton(onClick = { UI.go(Screen.SETTINGS) }) { Icon(Icons.Default.Settings, "Ayarlar") }
                IconButton(onClick = { UI.screen = Screen.BROWSER }) { Icon(Icons.Default.Check, "Bitti") }
            }
        }
    }

    val ac = askClose
    if (ac != null) {
        AlertDialog(
            onDismissRequest = { askClose = null },
            title = { Text("Sabit sekme") },
            text = { Text("Bu sekme sabitlenmiş. Yine de kapatılsın mı?") },
            confirmButton = { TextButton(onClick = { askClose = null; TabManager.close(ac) }) { Text("Kapat") } },
            dismissButton = { TextButton(onClick = { askClose = null }) { Text("Vazgeç") } }
        )
    }
}

@Composable
private fun TItem(text: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, onClick = onClick)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun TabMenu(t: Tab, expanded: Boolean, onDismiss: () -> Unit) {
    val clip = LocalClipboardManager.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        TItem(if (t.pinned) "Sabitlemeyi kaldır" else "Sabitle") {
            onDismiss()
            t.pinned = !t.pinned
            TabManager.schedulePersist()
        }
        if (t.hasLock) {
            if (!t.locked) TItem("Şimdi kilitle") { onDismiss(); TabManager.lock(t) }
            TItem("Kilidi kaldır") { onDismiss(); UI.passFlow = PassFlow.RemoveTab(t) }
        } else {
            TItem("Şifre ile kilitle") { onDismiss(); UI.passFlow = PassFlow.SetTab(t) }
        }
        TItem("Renk etiketi değiştir") {
            onDismiss()
            t.group = (t.group + 1) % TabManager.groupColors.size
            TabManager.schedulePersist()
        }
        if (!t.locked && t.url.isNotBlank()) {
            TItem("Adresi kopyala") { onDismiss(); clip.setText(AnnotatedString(t.url)) }
        }
        TItem("Kapat") { onDismiss(); TabManager.close(t) }
    }
}

private fun groupColor(t: Tab): Color? {
    if (t.group <= 0 || t.group >= TabManager.groupColors.size) return null
    return Color(TabManager.groupColors[t.group])
}

@Composable
private fun TabCard(t: Tab, selected: Boolean, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit) {
    var dx by remember(t.id) { mutableFloatStateOf(0f) }
    var menu by remember(t.id) { mutableStateOf(false) }
    val swipe = P.b("tab_swipe_close")
    val gc = groupColor(t)
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        gc != null -> gc
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier
            .offset { IntOffset(dx.roundToInt(), 0) }
            .alpha((1f - abs(dx) / 700f).coerceIn(0.2f, 1f))
            .pointerInput(t.id, swipe) {
                if (!swipe) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(dx) > 220f) onClose()
                        dx = 0f
                    },
                    onDragCancel = { dx = 0f },
                    onHorizontalDrag = { _, amount -> dx += amount }
                )
            }
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (t.pinned) {
                        Icon(Icons.Default.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        if (t.locked) "Kilitli sekme" else t.displayTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Kapat", Modifier.size(16.dp))
                    }
                }
                Box(
                    Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    val th = t.thumb
                    when {
                        t.locked -> Icon(
                            Icons.Default.Lock, null, Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        th != null -> Image(th, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                        else -> Text(
                            if (t.hasPage) t.host.removePrefix("www.") else "Yeni sekme",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (gc != null) {
                        Box(Modifier.align(Alignment.BottomStart).padding(8.dp).size(10.dp).clip(CircleShape).background(gc))
                    }
                }
            }
        }
        TabMenu(t, menu) { menu = false }
    }
}

@Composable
private fun TabRow(t: Tab, selected: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    var dx by remember(t.id) { mutableFloatStateOf(0f) }
    var menu by remember(t.id) { mutableStateOf(false) }
    val swipe = P.b("tab_swipe_close")
    val gc = groupColor(t)
    Box(
        Modifier
            .offset { IntOffset(dx.roundToInt(), 0) }
            .alpha((1f - abs(dx) / 700f).coerceIn(0.2f, 1f))
            .pointerInput(t.id, swipe) {
                if (!swipe) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(dx) > 220f) onClose()
                        dx = 0f
                    },
                    onDragCancel = { dx = 0f },
                    onHorizontalDrag = { _, amount -> dx += amount }
                )
            }
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else (gc ?: MaterialTheme.colorScheme.outlineVariant),
                    RoundedCornerShape(14.dp)
                )
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    val fav = t.favicon
                    when {
                        t.locked -> Icon(Icons.Default.Lock, null, Modifier.size(18.dp))
                        fav != null -> Image(fav, null, Modifier.size(20.dp))
                        else -> Text(
                            (t.host.ifBlank { "K" }).first().uppercase(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (t.pinned) {
                            Icon(Icons.Default.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            if (t.locked) "Kilitli sekme" else t.displayTitle,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        if (t.locked) "Şifre gerekli" else t.host.removePrefix("www."),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, "Kapat", Modifier.size(18.dp))
                }
            }
        }
        TabMenu(t, menu) { menu = false }
    }
}
