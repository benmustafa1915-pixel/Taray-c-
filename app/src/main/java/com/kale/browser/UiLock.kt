@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.kale.browser

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun PassField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    done: Boolean = true,
    onDone: () -> Unit = {}
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = if (done) ImeAction.Done else ImeAction.Next
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth()
    )
}

/** Tam ekran kilit ekrani. passLen > 0 ise o uzunluga gelince sifre kendiliginden denenir. */
@Composable
fun LockScreen(
    title: String,
    subtitle: String,
    passLen: Int,
    target: String,
    verify: (String) -> Boolean,
    onSuccess: (Long) -> Unit,
    act: MainActivity?,
    onCancel: (() -> Unit)? = null,
    onRecovery: (() -> Unit)? = null,
    autoBio: Boolean = false
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var remaining by remember { mutableIntStateOf(Locks.lockoutRemaining(target)) }
    var breakOn by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf(P.s("break_default")) }
    val canBio = remember { act?.canBio() == true }
    val bioOk = canBio && P.b("bio_unlock")

    LaunchedEffect(remaining > 0) {
        while (remaining > 0) {
            delay(1000)
            remaining = Locks.lockoutRemaining(target)
        }
    }

    fun success() {
        onSuccess(if (breakOn) Locks.breakMs(choice) else 0L)
    }

    fun attempt(p: String) {
        if (remaining > 0 || p.isEmpty()) return
        if (verify(p)) {
            Locks.ok(target)
            success()
        } else {
            Locks.fail(target)
            remaining = Locks.lockoutRemaining(target)
            error = if (remaining > 0) "Çok fazla yanlış deneme" else "Şifre yanlış"
            text = ""
        }
    }

    LaunchedEffect(Unit) {
        if (autoBio && bioOk && act != null) act.biometric(title) { success() }
    }

    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            PassField(
                value = text,
                onChange = {
                    text = it
                    error = null
                    if (passLen > 0 && it.length == passLen) attempt(it)
                },
                label = "Şifre",
                onDone = { attempt(text) }
            )
            val msg = when {
                remaining > 0 -> "Çok fazla yanlış deneme. $remaining sn bekle."
                else -> error
            }
            if (msg != null) {
                Spacer(Modifier.height(6.dp))
                Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(checked = breakOn, onCheckedChange = { breakOn = it })
                Text("Bir süre tekrar sorma", style = MaterialTheme.typography.bodyMedium)
            }
            if (breakOn) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (c in listOf("5", "15", "60", "session")) {
                        FilterChip(
                            selected = choice == c,
                            onClick = { choice = c },
                            label = { Text(Locks.breakLabel(c)) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { attempt(text) }, modifier = Modifier.weight(1f)) { Text("Giriş yap") }
                if (bioOk && act != null) {
                    IconButton(onClick = { act.biometric(title) { success() } }) {
                        Icon(Icons.Default.Fingerprint, "Parmak izi", Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (onRecovery != null) TextButton(onClick = onRecovery) { Text("Şifremi unuttum") }
            if (onCancel != null) TextButton(onClick = onCancel) { Text("Vazgeç") }
        }
    }
}

@Composable
fun AppLockOverlay(act: MainActivity) {
    LockScreen(
        title = "Kale kilitli",
        subtitle = "Devam etmek için tarayıcı şifreni gir.",
        passLen = Locks.appLen(),
        target = "app",
        verify = { Locks.verifyApp(it) },
        onSuccess = { ms -> Locks.unlockApp(ms) },
        act = act,
        onRecovery = { UI.passFlow = PassFlow.Recover },
        autoBio = true
    )
}

@Composable
fun TabLockOverlay(tab: Tab, act: MainActivity) {
    LockScreen(
        title = "Sekme kilitli",
        subtitle = "Bu sekmeyi açmak için sekmenin şifresini gir.",
        passLen = tab.lockLen,
        target = "tab_" + tab.id,
        verify = { TabManager.verify(tab, it) },
        onSuccess = { ms -> TabManager.unlock(tab, ms) },
        act = act,
        onCancel = { UI.go(Screen.TABS) }
    )
}

// ---------------- Sifre akislari ----------------

@Composable
private fun SetPassDialog(title: String, desc: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(desc, style = MaterialTheme.typography.bodyMedium)
                PassField(a, { a = it; err = null }, "Yeni şifre", done = false)
                PassField(b, { b = it; err = null }, "Şifreyi tekrar yaz")
                if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    a.length < 4 -> err = "En az 4 karakter olmalı"
                    a != b -> err = "Şifreler aynı değil"
                    else -> onDone(a)
                }
            }) { Text("Kaydet") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Vazgeç") } }
    )
}

@Composable
private fun AskPassDialog(title: String, target: String, verify: (String) -> Boolean, onOk: () -> Unit, onCancel: () -> Unit) {
    var p by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    fun go() {
        val wait = Locks.lockoutRemaining(target)
        if (wait > 0) {
            err = "Çok fazla yanlış deneme. $wait sn bekle."
            return
        }
        if (verify(p)) {
            Locks.ok(target)
            onOk()
        } else {
            Locks.fail(target)
            err = "Şifre yanlış"
            p = ""
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PassField(p, { p = it; err = null }, "Mevcut şifre", onDone = { go() })
                if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { go() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Vazgeç") } }
    )
}

@Composable
private fun BackupPassDialog(title: String, confirm: Boolean, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (confirm) "Yedek bu şifreyle şifrelenir. Unutursan yedek açılamaz."
                    else "Yedek alırken kullandığın şifreyi gir.",
                    style = MaterialTheme.typography.bodyMedium
                )
                PassField(a, { a = it; err = null }, "Yedek şifresi", done = !confirm, onDone = { if (!confirm && a.isNotEmpty()) onDone(a) })
                if (confirm) PassField(b, { b = it; err = null }, "Şifreyi tekrar yaz")
                if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    a.length < 4 -> err = "En az 4 karakter olmalı"
                    confirm && a != b -> err = "Şifreler aynı değil"
                    else -> onDone(a)
                }
            }) { Text("Devam") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Vazgeç") } }
    )
}

@Composable
private fun RecoveryDialog(key: String, onClose: () -> Unit) {
    val clip = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Kurtarma anahtarın") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    key,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
                Text(
                    "Tarayıcı şifreni unutursan bu anahtar tek çıkış yolun. Güvenli bir yere yaz. Bir daha gösterilmez.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Kaydettim") } },
        dismissButton = {
            TextButton(onClick = {
                clip.setText(AnnotatedString(key))
                MainActivity.cur?.toast("Anahtar kopyalandı")
            }) { Text("Kopyala") }
        }
    )
}

@Composable
private fun RecoverDialog(onDone: (String) -> Unit, onCancel: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Şifreyi sıfırla") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; err = null },
                    label = { Text("Kurtarma anahtarı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PassField(a, { a = it; err = null }, "Yeni şifre", done = false)
                PassField(b, { b = it; err = null }, "Şifreyi tekrar yaz")
                if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val wait = Locks.lockoutRemaining("recover")
                when {
                    wait > 0 -> err = "Çok fazla yanlış deneme. $wait sn bekle."
                    a.length < 4 -> err = "En az 4 karakter olmalı"
                    a != b -> err = "Şifreler aynı değil"
                    !Locks.verifyRecovery(key) -> {
                        Locks.fail("recover")
                        err = "Kurtarma anahtarı yanlış"
                    }
                    else -> {
                        Locks.ok("recover")
                        onDone(a)
                    }
                }
            }) { Text("Sıfırla") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Vazgeç") } }
    )
}

@Composable
fun PassFlowHost(act: MainActivity) {
    val flow = UI.passFlow ?: return
    val close = { UI.passFlow = null }
    when (flow) {
        is PassFlow.SetApp -> SetPassDialog(
            "Tarayıcı şifresi belirle",
            "Uygulama açılırken ve kilit tetiklenince sorulur. Sekme şifrelerinden ayrıdır.",
            onDone = { p ->
                val key = Locks.setAppPass(p)
                act.getSharedPreferences("kale_lock", Context.MODE_PRIVATE).edit().putBoolean("first_run_done", true).apply()
                UI.passFlow = PassFlow.ShowRecovery(key)
            },
            onCancel = close
        )
        is PassFlow.ChangeApp -> AskPassDialog(
            "Mevcut şifreyi gir", "app_change", { Locks.verifyApp(it) },
            onOk = { UI.passFlow = PassFlow.SetApp },
            onCancel = close
        )
        is PassFlow.RemoveApp -> AskPassDialog(
            "Tarayıcı şifresini kaldır", "app_remove", { Locks.verifyApp(it) },
            onOk = {
                Locks.clearAppPass()
                act.toast("Tarayıcı şifresi kaldırıldı")
                close()
            },
            onCancel = close
        )
        is PassFlow.NewRecovery -> AskPassDialog(
            "Yeni kurtarma anahtarı", "app_recovery", { Locks.verifyApp(it) },
            onOk = { UI.passFlow = PassFlow.ShowRecovery(Locks.newRecovery()) },
            onCancel = close
        )
        is PassFlow.BackupExport -> BackupPassDialog("Şifreli yedek al", true,
            onDone = { p ->
                close()
                act.startExport(p)
            }, onCancel = close
        )
        is PassFlow.BackupImport -> BackupPassDialog("Yedekten geri yükle", false,
            onDone = { p ->
                close()
                act.startImport(p)
            }, onCancel = close
        )
        is PassFlow.SetTab -> SetPassDialog(
            "Sekme kilidi",
            "Bu sekmeye özel bir şifre belirle. Kilitlenince içerik gizlenir.",
            onDone = { p ->
                TabManager.setLock(flow.tab, p)
                act.toast("Sekme şifre korumalı")
                close()
            },
            onCancel = close
        )
        is PassFlow.RemoveTab -> AskPassDialog(
            "Sekme kilidini kaldır", "tab_" + flow.tab.id, { TabManager.verify(flow.tab, it) },
            onOk = {
                TabManager.removeLock(flow.tab)
                act.toast("Kilit kaldırıldı")
                close()
            },
            onCancel = close
        )
        is PassFlow.ShowRecovery -> RecoveryDialog(flow.key, close)
        is PassFlow.Recover -> RecoverDialog(
            onDone = { p ->
                val key = Locks.setAppPass(p)
                Locks.unlockApp(0L)
                UI.passFlow = PassFlow.ShowRecovery(key)
            },
            onCancel = close
        )
    }
}
