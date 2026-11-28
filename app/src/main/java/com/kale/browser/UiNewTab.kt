@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package com.kale.browser

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NewTabPage(act: MainActivity, tab: Tab) {
    val wall = remember(NewTabState.wallpaperRev) {
        try {
            val f = File(KaleApp.ctx.filesDir, "wallpaper.jpg")
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
        } catch (e: Throwable) {
            null
        }
    }
    var rev by remember { mutableStateOf(0) }
    var addOpen by remember { mutableStateOf(false) }
    val shortcuts = remember(rev) { Db.shortcuts() }
    val frequent = remember(rev, Guest.on) { if (Guest.on) emptyList() else Db.frequent(8) }
    val textColor = if (wall != null) Color.White else MaterialTheme.colorScheme.onBackground

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (wall != null) {
            Image(wall, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(48.dp))
            if (P.b("nt_clock")) {
                val now by produceState(System.currentTimeMillis()) {
                    while (true) {
                        value = System.currentTimeMillis()
                        delay(15_000)
                    }
                }
                Text(
                    SimpleDateFormat("HH:mm", Locale("tr")).format(Date(now)),
                    fontSize = 56.sp, color = textColor
                )
                Text(
                    SimpleDateFormat("d MMMM EEEE", Locale("tr")).format(Date(now)),
                    style = MaterialTheme.typography.titleMedium, color = textColor
                )
                Spacer(Modifier.height(24.dp))
            }
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().height(52.dp).clickable { UI.editing = true }
            ) {
                Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text("Ara veya adres yaz", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (Guest.on) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Misafir modu: geçmiş ve çerezler kaydedilmez, şifreli sekmeler gizlidir.",
                    color = textColor, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center
                )
            }
            if (P.b("nt_shortcuts")) {
                Spacer(Modifier.height(28.dp))
                TileGrid {
                    for (s in shortcuts) {
                        Tile(s.title.ifBlank { Web.hostOf(s.url) }, textColor,
                            onClick = { act.navigateCurrent(s.url) },
                            onLong = {
                                Db.deleteShortcut(s.url)
                                rev++
                                act.toast("Kısayol silindi")
                            })
                    }
                    Tile("Ekle", textColor, plus = true, onClick = { addOpen = true }, onLong = {})
                }
            }
            if (P.b("nt_frequent") && frequent.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("Sık kullanılanlar", color = textColor, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(10.dp))
                TileGrid {
                    for (h in frequent) {
                        Tile(h.title.ifBlank { Web.hostOf(h.url) }, textColor,
                            onClick = { act.navigateCurrent(h.url) }, onLong = {})
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (addOpen) AddShortcutDialog(onDone = { addOpen = false; rev++ })
}

@Composable
private fun TileGrid(content: @Composable () -> Unit) {
    // Basit ve sabit: 4 sutunluk sarmali satirlar yerine yatayda kayan olmayan akis
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

@Composable
private fun Tile(label: String, textColor: Color, plus: Boolean = false, onClick: () -> Unit, onLong: () -> Unit) {
    Column(
        Modifier.width(76.dp).combinedClickable(onClick = onClick, onLongClick = onLong),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            if (plus) Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            else Text(
                label.trim().firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AddShortcutDialog(onDone: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Kısayol ekle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Ad") }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("Adres") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val u = Url.resolve(url.trim())
                if (u.isNotBlank()) Db.addShortcut(u, title.trim().ifBlank { Web.hostOf(u) })
                onDone()
            }) { Text("Ekle") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Vazgeç") } }
    )
}
