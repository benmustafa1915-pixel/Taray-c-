package com.kale.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab as TabItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val tabTitles = listOf("Hepsi", "Aktif", "Bekleyen", "Biten", "Hatalı")

private fun matchTab(d: DlItem, tab: Int): Boolean = when (tab) {
    1 -> d.status == DlStatus.RUNNING
    2 -> d.status == DlStatus.QUEUED || d.status == DlStatus.PAUSED
    3 -> d.status == DlStatus.DONE
    4 -> d.status == DlStatus.FAILED || d.status == DlStatus.CANCELED
    else -> true
}

@Composable
fun DownloadsScreen(onBack: () -> Unit) {
    if (Guest.on) {
        GuestHidden(onBack)
    } else {
        DownloadsContent(onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuestHidden(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("İndirmeler") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Misafir modunda gizli",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsContent(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var showLinks by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<DlItem?>(null) }

    LaunchedEffect(Unit) { Downloads.refreshMissing() }
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    val all = Downloads.items
    val dupUrls = all.groupBy { it.url }.filter { it.value.size > 1 }.keys
    val shown = all
        .filter { d ->
            matchTab(d, tab) && (query.isBlank() ||
                d.fileName.contains(query, ignoreCase = true) ||
                d.url.contains(query, ignoreCase = true))
        }
        .sortedByDescending { it.createdAt }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("İndirmelerde ara") },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("İndirmeler")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (searching) {
                            searching = false
                            query = ""
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    if (!searching) {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Ara")
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menü")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Hepsini duraklat") },
                                onClick = {
                                    menu = false
                                    Downloads.pauseAll()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Hepsini sürdür") },
                                onClick = {
                                    menu = false
                                    Downloads.resumeAll(ctx)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Biten kayıtları temizle") },
                                onClick = {
                                    menu = false
                                    Downloads.clearFinished()
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showLinks = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Toplu link") }
            )
        }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                tabTitles.forEachIndexed { i, t ->
                    TabItem(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            if (shown.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (all.isEmpty()) "Henüz indirme yok." else "Sonuç yok.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(shown, key = { it.id }) { d ->
                        DlRow(d = d, dup = dupUrls.contains(d.url), onAskDelete = { confirm = it })
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    confirm?.let { d ->
        var alsoFile by remember(d.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Kayıt silinsin mi?") },
            text = {
                Column {
                    Text(d.fileName, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (d.status == DlStatus.DONE && !d.missing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = alsoFile, onCheckedChange = { alsoFile = it })
                            Text("Dosyayı da sil")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Downloads.remove(d, alsoFile && d.status == DlStatus.DONE)
                    confirm = null
                }) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text("Vazgeç") }
            }
        )
    }

    if (showLinks) {
        var text by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        val errMsg = err
        val support: (@Composable () -> Unit)? = if (errMsg != null) {
            { Text(errMsg) }
        } else {
            null
        }
        AlertDialog(
            onDismissRequest = { showLinks = false },
            title = { Text("Toplu link ekle") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        err = null
                    },
                    minLines = 5,
                    placeholder = { Text("Her satıra bir bağlantı") },
                    isError = errMsg != null,
                    supportingText = support,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = text.lines()
                        .map { it.trim() }
                        .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                    if (urls.isEmpty()) {
                        err = "Geçerli bir http veya https bağlantısı gir"
                    } else {
                        Downloads.enqueueLinks(ctx, urls)
                        showLinks = false
                    }
                }) { Text("Ekle") }
            },
            dismissButton = {
                TextButton(onClick = { showLinks = false }) { Text("Vazgeç") }
            }
        )
    }
}

private fun statusLine(d: DlItem): String {
    val sizes = if (d.total > 0L) "${dlSize(d.downloaded)} / ${dlSize(d.total)}" else dlSize(d.downloaded)
    return when (d.status) {
        DlStatus.RUNNING -> {
            val pct = if (d.total > 0L) "%" + (d.downloaded * 100L / d.total) + " · " else ""
            val sp = if (d.speedBps > 0L) " · " + dlSize(d.speedBps) + "/sn" else ""
            val eta = if (d.total > 0L && d.speedBps > 0L) " · kalan " + dlEta((d.total - d.downloaded) / d.speedBps) else ""
            val note = d.note?.let { "$it · " } ?: ""
            note + pct + sizes + sp + eta
        }
        DlStatus.QUEUED -> (d.note ?: "Sırada") + (if (d.downloaded > 0L) " · $sizes" else "")
        DlStatus.PAUSED -> {
            val why = d.error?.let { "$it · " } ?: ""
            "Duraklatıldı · $why$sizes"
        }
        DlStatus.DONE -> if (d.missing) "Dosya silinmiş" else dlSize(if (d.total > 0L) d.total else d.downloaded) + " · " + d.category
        DlStatus.FAILED -> "Başarısız" + (d.error?.let { ": $it" } ?: "")
        DlStatus.CANCELED -> "İptal edildi"
    }
}

@Composable
private fun DlRow(d: DlItem, dup: Boolean, onAskDelete: (DlItem) -> Unit) {
    val ctx = LocalContext.current
    val bad = d.status == DlStatus.FAILED || (d.status == DlStatus.DONE && d.missing)
    val showBar = d.status == DlStatus.RUNNING || d.status == DlStatus.QUEUED ||
        d.status == DlStatus.PAUSED || (d.status == DlStatus.FAILED && d.downloaded > 0L)

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                d.fileName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (dup) {
                Text(
                    "Yinelenen",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        if (showBar) {
            if (d.status == DlStatus.RUNNING && d.total <= 0L) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            } else {
                val frac = if (d.total > 0L) (d.downloaded.toFloat() / d.total.toFloat()).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
        }
        Text(
            statusLine(d),
            style = MaterialTheme.typography.bodySmall,
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (d.status) {
                DlStatus.RUNNING -> {
                    IconButton(onClick = { Downloads.pause(d) }) {
                        Icon(Icons.Default.Pause, contentDescription = "Duraklat")
                    }
                    IconButton(onClick = { Downloads.cancel(d) }) {
                        Icon(Icons.Default.Close, contentDescription = "İptal")
                    }
                }
                DlStatus.QUEUED, DlStatus.PAUSED -> {
                    IconButton(onClick = { Downloads.resume(ctx, d) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Devam")
                    }
                    IconButton(onClick = { Downloads.cancel(d) }) {
                        Icon(Icons.Default.Close, contentDescription = "İptal")
                    }
                }
                DlStatus.FAILED, DlStatus.CANCELED -> {
                    IconButton(onClick = { Downloads.resume(ctx, d) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Yeniden dene")
                    }
                    TextButton(onClick = { onAskDelete(d) }) { Text("Sil") }
                }
                DlStatus.DONE -> {
                    if (!d.missing) {
                        TextButton(onClick = { Downloads.open(ctx, d) }) { Text("Aç") }
                        TextButton(onClick = { Downloads.share(ctx, d) }) { Text("Paylaş") }
                    }
                    TextButton(onClick = { onAskDelete(d) }) { Text("Sil") }
                }
            }
        }
    }
}
