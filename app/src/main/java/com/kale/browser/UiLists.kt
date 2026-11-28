@file:OptIn(ExperimentalMaterial3Api::class)

package com.kale.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun ListTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Geri") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit, hint: String) {
    TextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        shape = RoundedCornerShape(24.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

private fun whenText(t: Long): String =
    SimpleDateFormat("d MMM HH:mm", Locale("tr")).format(Date(t))

@Composable
fun HistoryScreen(act: MainActivity) {
    var q by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    var askClear by remember { mutableStateOf(false) }
    val rows = remember(q, rev) { Db.history(q, 300) }

    Column(Modifier.fillMaxSize()) {
        ListTopBar("Geçmiş", { UI.screen = Screen.BROWSER }) {
            IconButton(onClick = { askClear = true }) { Icon(Icons.Default.Delete, "Temizle") }
        }
        SearchBox(q, { q = it }, "Geçmişte ara")
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Kayıt yok", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.url }) { h ->
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable { act.navigateCurrent(h.url) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    h.title.ifBlank { h.url }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    whenText(h.last) + " · " + Web.hostOf(h.url), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { Db.deleteHistory(h.url); rev++ }) { Icon(Icons.Default.Close, "Sil") }
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }
    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Geçmişi temizle") },
            text = { Text("Tüm geçmiş silinecek.") },
            confirmButton = { TextButton(onClick = { askClear = false; Db.clearHistory(); rev++ }) { Text("Sil") } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Vazgeç") } }
        )
    }
}

@Composable
fun BookmarksScreen(act: MainActivity) {
    var q by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    val rows = remember(q, rev) { Db.bookmarks(q) }

    Column(Modifier.fillMaxSize()) {
        ListTopBar("Yer imleri", { UI.screen = Screen.BROWSER })
        SearchBox(q, { q = it }, "Yer imlerinde ara")
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Yer imi yok", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.url }) { m ->
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable { act.navigateCurrent(m.url) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    m.title.ifBlank { m.url }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    m.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { Db.toggleBookmark(m.url, m.title); rev++ }) { Icon(Icons.Default.Close, "Kaldır") }
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
fun LogScreen() {
    val clip = LocalClipboardManager.current
    var rev by remember { mutableIntStateOf(0) }
    val text = remember(rev) {
        val all = Logger.read()
        if (all.length > 30000) all.takeLast(30000) else all
    }
    Column(Modifier.fillMaxSize()) {
        ListTopBar("Hata günlüğü", { UI.screen = Screen.SETTINGS })
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { clip.setText(AnnotatedString(text)) }) { Text("Kopyala") }
            OutlinedButton(onClick = { Logger.clear(); rev++ }) { Text("Temizle") }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Text(
                text.ifBlank { "Günlük boş." },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun StorageScreen() {
    var rev by remember { mutableIntStateOf(0) }
    val ctx = KaleApp.ctx
    val rows = remember(rev) {
        listOf(
            "Önbellek" to Data.sizeOf(ctx.cacheDir),
            "İndirilenler (gizli mod)" to Data.sizeOf(java.io.File(ctx.filesDir, "private_dl")),
            "Veritabanları (geçmiş, yer imleri)" to Data.sizeOf(java.io.File(ctx.dataDir, "databases")),
            "Tüm uygulama verisi" to Data.sizeOf(ctx.dataDir)
        )
    }
    Column(Modifier.fillMaxSize().padding(bottom = 16.dp)) {
        ListTopBar("Depolama kullanımı", { UI.screen = Screen.SETTINGS })
        for ((name, size) in rows) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(dlSize(size), style = MaterialTheme.typography.labelLarge)
            }
            HorizontalDivider(thickness = 0.5.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Data.clearCache(); rev++ }) { Text("Önbelleği temizle") }
        }
        Spacer(Modifier.width(1.dp))
    }
}
