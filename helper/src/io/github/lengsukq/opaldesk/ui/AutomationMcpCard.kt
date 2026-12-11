package io.github.lengsukq.opaldesk.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.automation.LocalMcpRuntime
import io.github.lengsukq.opaldesk.automation.McpGrants

@Composable
internal fun AutomationMcpCard(daemonConnected: Boolean) {
    val context = LocalContext.current
    val active by LocalMcpRuntime.active.collectAsState()
    var copied by remember(active) { mutableStateOf("") }
    var confirmRotate by remember(active) { mutableStateOf(false) }
    var windowGrant by remember { mutableStateOf(false) }
    var captureGrant by remember { mutableStateOf(false) }
    var inputGrant by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied.isNotEmpty()) {
            delay(1800)
            copied = ""
        }
    }
    fun copy(key: String, value: String?, sensitive: Boolean = false) {
        if (value == null) return
        val clip = ClipData.newPlainText("OpalDesk MCP", value)
        if (sensitive) clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        runCatching {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        }.onSuccess { copied = key }
            .onFailure { Toast.makeText(context, R.string.automation_mcp_copy_error, Toast.LENGTH_SHORT).show() }
    }
    MacGlassSectionCard(contentPadding = PaddingValues(15.dp)) {
        OpalSwitchRow(
            title = stringResource(R.string.automation_mcp_title),
            subtitle = stringResource(R.string.automation_mcp_summary),
            checked = active,
            enabled = daemonConnected || active,
            onCheckedChange = { enabled ->
                if (!enabled) {
                    LocalMcpRuntime.stop()
                    windowGrant = false
                    captureGrant = false
                    inputGrant = false
                }
                else if (!LocalMcpRuntime.start(McpGrants(windowGrant, captureGrant, inputGrant))) {
                    Toast.makeText(context, R.string.automation_mcp_start_error, Toast.LENGTH_SHORT).show()
                }
            },
        )
        if (!active) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OpalSwitchRow(title = stringResource(R.string.automation_mcp_window_grant),
                    subtitle = stringResource(R.string.automation_mcp_window_grant_hint),
                    checked = windowGrant, onCheckedChange = { windowGrant = it }, enabled = daemonConnected)
                OpalSwitchRow(title = stringResource(R.string.automation_mcp_capture_grant),
                    subtitle = stringResource(R.string.automation_mcp_capture_grant_hint),
                    checked = captureGrant, onCheckedChange = { captureGrant = it }, enabled = daemonConnected)
                OpalSwitchRow(title = stringResource(R.string.automation_mcp_input_grant),
                    subtitle = stringResource(R.string.automation_mcp_input_grant_hint),
                    checked = inputGrant, onCheckedChange = { inputGrant = it }, enabled = daemonConnected)
            }
        }
        if (active) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OpalText(text = stringResource(R.string.automation_mcp_local_ready), color = OpalPalette.AccentEmerald, fontSize = 12.sp)
                val grants = LocalMcpRuntime.currentGrants()
                val scopes = buildList {
                    add(stringResource(R.string.automation_mcp_scope_read))
                    if (grants.windows) add(stringResource(R.string.automation_mcp_scope_window))
                    if (grants.capture) add(stringResource(R.string.automation_mcp_scope_capture))
                    if (grants.input) add(stringResource(R.string.automation_mcp_scope_input))
                }
                OpalText(text = scopes.joinToString(" · "), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                McpCopyRow(stringResource(R.string.automation_mcp_address), LocalMcpRuntime.endpoint().orEmpty(), copied == "url") {
                    copy("url", LocalMcpRuntime.endpoint())
                }
                McpCopyRow(stringResource(R.string.automation_mcp_token), "••••••••••••••••", copied == "token") {
                    copy("token", LocalMcpRuntime.token(), sensitive = true)
                }
                OpalText(text = stringResource(R.string.automation_mcp_adb_hint), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                McpCopyRow(stringResource(R.string.automation_mcp_adb), LocalMcpRuntime.adbCommand().orEmpty(), copied == "adb") {
                    copy("adb", LocalMcpRuntime.adbCommand())
                }
                OpalText(text = stringResource(R.string.automation_mcp_client), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalButton(
                        label = stringResource(if (copied == "json") R.string.automation_mcp_copied else R.string.automation_mcp_json),
                        modifier = Modifier.weight(1f), filled = false,
                        onClick = { copy("json", LocalMcpRuntime.connectionConfig(), sensitive = true) },
                    )
                    OpalButton(
                        label = stringResource(if (copied == "codex") R.string.automation_mcp_copied else R.string.automation_mcp_codex),
                        modifier = Modifier.weight(1f), filled = false,
                        onClick = { copy("codex", LocalMcpRuntime.codexConfig()) },
                    )
                }
                OpalText(text = stringResource(R.string.automation_mcp_codex_hint), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                if (confirmRotate) {
                    OpalText(text = stringResource(R.string.automation_mcp_rotate_warning), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OpalButton(label = stringResource(R.string.automation_mcp_cancel), filled = false, modifier = Modifier.weight(1f),
                            onClick = { confirmRotate = false })
                        OpalButton(label = stringResource(R.string.automation_mcp_confirm_rotate), modifier = Modifier.weight(1f),
                            onClick = {
                                confirmRotate = false
                                copied = ""
                                if (!LocalMcpRuntime.rotate()) Toast.makeText(context, R.string.automation_mcp_start_error, Toast.LENGTH_SHORT).show()
                            })
                    }
                } else {
                    OpalButton(label = stringResource(R.string.automation_mcp_rotate), filled = false, compact = true,
                        onClick = { confirmRotate = true })
                }
            }
        }
    }
}

@Composable
private fun McpCopyRow(label: String, value: String, copied: Boolean, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            OpalText(text = label, fontSize = 12.sp, color = OpalPalette.TextSecondary)
            OpalText(text = value, fontSize = 13.sp)
        }
        OpalButton(label = stringResource(if (copied) R.string.automation_mcp_copied else R.string.automation_mcp_copy_action),
            filled = false, compact = true, onClick = onCopy)
    }
}
