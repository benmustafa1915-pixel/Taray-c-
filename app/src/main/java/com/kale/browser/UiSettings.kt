@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.kale.browser

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.roundToInt

private class Confirm(val title: String, val text: String, val onOk: () -> Unit)

@Composable
fun SettingsScreen(act: MainActivity) {
    var search by remember { mutableStateOf("") }
    val open = remember { mutableStateListOf<String>() }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val q = search.trim().lowercase()

    fun matches(d: SDef): Boolean =
        q.isEmpty() || d.title.lowercase().contains(q) || d.desc.lowercase().contains(q) || d.section.lowercase().contains(q)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { UI.screen = Screen.BROWSER }) { Icon(Icons.Default.ArrowBack, "Geri") }
            Text("Ayarlar", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menü") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Varsayılan tarayıcı yap") }, onClick = {
                        menu = false
                        try {
                            Locks.suppressLeave = true
                            act.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                        } catch (e: Throwable) {
                            act.toast("Ayar sayfası açılamadı")
                        }
                    })
                    DropdownMenuItem(text = { Text("Tüm ayarları sıfırla") }, onClick = {
                        menu = false
                        confirm = Confirm("Ayarları sıfırla", "Tüm ayarlar varsayılana döner. Şifreler ve veriler silinmez.") {
                            for (d in Reg.all) if (d !is SAction) P.reset(d.key)
                            act.toast("Ayarlar sıfırlandı")
                        }
                    })
                }
            }
        }
        TextField(
            value = search,
            onValueChange = { search = it },
            singleLine = true,
            placeholder = { Text("Ayarlarda ara") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            shape = RoundedCornerShape(24.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            for (sec in Sec.order) {
                val defs = Reg.all.filter { it.section == sec && matches(it) }
                if (defs.isEmpty()) continue
                val expanded = q.isNotEmpty() || open.contains(sec)
                item(key = "h_$sec") {
                  Column {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { if (open.contains(sec)) open.remove(sec) else open.add(sec) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            sec, style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f)
                        )
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    HorizontalDivider()
                  }
                }
                if (expanded) {
                    for (d in defs) {
                        item(key = "s_" + d.key) {
                            Column {
                                SettingRow(act, d) { confirm = it }
                                HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    val c = confirm
    if (c != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(c.title) },
            text = { Text(c.text) },
            confirmButton = { TextButton(onClick = { confirm = null; c.onOk() }) { Text("Evet") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Vazgeç") } }
        )
    }
}

@Composable
private fun SettingRow(act: MainActivity, d: SDef, ask: (Confirm) -> Unit) {
    when (d) {
        is SBool -> {
            val v = P.b(d.key)
            Row(
                Modifier.fillMaxWidth().clickable { P.setB(d.key, !v) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TitleDesc(d, Modifier.weight(1f))
                Switch(checked = v, onCheckedChange = { P.setB(d.key, it) })
            }
        }
        is SInt -> {
            val cur = P.i(d.key)
            var tmp by remember(d.key, cur) { mutableFloatStateOf(cur.toFloat()) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TitleDesc(d, Modifier.weight(1f))
                    Text("${tmp.roundToInt()} ${d.unit}".trim(), style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = tmp,
                    onValueChange = { tmp = it },
                    onValueChangeFinished = { P.setI(d.key, tmp.roundToInt()) },
                    valueRange = d.min.toFloat()..d.max.toFloat()
                )
            }
        }
        is SChoice -> {
            var show by remember(d.key) { mutableStateOf(false) }
            val cur = P.s(d.key)
            val label = d.options.firstOrNull { it.first == cur }?.second ?: cur
            Row(
                Modifier.fillMaxWidth().clickable { show = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TitleDesc(d, Modifier.weight(1f))
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (show) {
                AlertDialog(
                    onDismissRequest = { show = false },
                    title = { Text(d.title) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            for (o in d.options) {
                                Row(
                                    Modifier.fillMaxWidth().clickable { P.setS(d.key, o.first); show = false },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = o.first == cur, onClick = { P.setS(d.key, o.first); show = false })
                                    Text(o.second)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { show = false }) { Text("Kapat") } }
                )
            }
        }
        is SText -> {
            val cur = P.s(d.key)
            var tmp by remember(d.key) { mutableStateOf(cur) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                TitleDesc(d, Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = tmp,
                    onValueChange = { tmp = it; P.setS(d.key, it) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        is SAction -> {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TitleDesc(d, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { runAction(act, d.key, ask) }) { Text(d.label) }
            }
        }
    }
}

@Composable
private fun TitleDesc(d: SDef, modifier: Modifier) {
    Column(modifier.padding(end = 8.dp)) {
        Text(d.title, style = MaterialTheme.typography.bodyLarge)
        if (d.desc.isNotBlank()) {
            Text(d.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun runAction(act: MainActivity, id: String, ask: (Confirm) -> Unit) {
    when (id) {
        "act_filter_update" -> {
            act.toast("Filtre listesi indiriliyor...")
            AdBlock.update(act) { _, _, msg -> Web.mainHandler.post { act.toast(msg) } }
        }
        "act_clear_cache" -> {
            Data.clearCache()
            act.toast("Önbellek temizlendi")
        }
        "act_clear_cookies" -> ask(Confirm("Çerezleri temizle", "Sitelerde açık oturumların kapanır (korunacak siteler hariç).") {
            Data.clearCookies(P.domains("keep_login_sites"))
            act.toast("Çerezler temizlendi")
        })
        "act_clear_history" -> ask(Confirm("Geçmişi temizle", "Tüm geçmiş silinecek.") {
            Db.clearHistory()
            act.toast("Geçmiş temizlendi")
        })
        "act_storage" -> UI.screen = Screen.STORAGE
        "act_pick_wallpaper" -> act.pickWallpaper()
        "act_clear_wallpaper" -> {
            try { File(act.filesDir, "wallpaper.jpg").delete() } catch (ignored: Throwable) { }
            NewTabState.wallpaperRev++
            act.toast("Arka plan kaldırıldı")
        }
        "act_set_app_pass" -> UI.passFlow = if (Locks.hasAppPass()) PassFlow.ChangeApp else PassFlow.SetApp
        "act_remove_app_pass" ->
            if (Locks.hasAppPass()) UI.passFlow = PassFlow.RemoveApp else act.toast("Tarayıcı şifresi yok")
        "act_new_recovery" ->
            if (Locks.hasAppPass()) UI.passFlow = PassFlow.NewRecovery else act.toast("Önce tarayıcı şifresi belirle")
        "act_backup_export" -> UI.passFlow = PassFlow.BackupExport
        "act_backup_import" -> UI.passFlow = PassFlow.BackupImport
        "act_show_log" -> UI.screen = Screen.LOG
        else -> act.toast("Bilinmeyen eylem")
    }
}
