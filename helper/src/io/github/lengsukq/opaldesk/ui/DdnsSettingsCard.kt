package io.github.lengsukq.opaldesk.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.ddns.DdnsError
import io.github.lengsukq.opaldesk.ddns.DdnsManager
import io.github.lengsukq.opaldesk.ddns.DdnsPhase
import io.github.lengsukq.opaldesk.ddns.DdnsProvider
import io.github.lengsukq.opaldesk.ddns.DdnsValidation
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Only composed inside the enabled Public IPv6 section, with no unrelated console changes. */
@Composable
internal fun DdnsSettingsCard(ctx: Context, remote: RemoteStreamStatus) {
    if (!remote.isPublicIpv6Enabled) return
    val settings by DdnsManager.settings.collectAsState()
    val status by DdnsManager.status.collectAsState()
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DdnsError?>(null) }

    LaunchedEffect(Unit) {
        DdnsManager.initialize(ctx)
        ready = true
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(OpalPalette.ChipFill).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        OpalSwitchRow(
            title = stringResource(R.string.ddns_title),
            subtitle = stringResource(R.string.ddns_hint),
            checked = settings.enabled,
            enabled = ready && !busy && !editing,
            onCheckedChange = { enable ->
                error = null
                if (enable && !settings.configured) {
                    editing = true
                } else {
                    busy = true
                    scope.launch {
                        error = DdnsManager.setEnabled(ctx, enable)
                        busy = false
                    }
                }
            },
        )
        if (settings.enabled) {
            val phaseText = when (status.phase) {
                DdnsPhase.DISABLED -> R.string.ddns_disabled
                DdnsPhase.PAUSED -> R.string.ddns_paused
                DdnsPhase.WAITING -> R.string.ddns_waiting
                DdnsPhase.UPDATING -> R.string.ddns_updating
                DdnsPhase.SUCCESS -> R.string.ddns_success
                DdnsPhase.ERROR -> R.string.ddns_failed
            }
            OpalText(
                text = "${ddnsProviderLabel(settings.provider)} · ${stringResource(phaseText)}",
                fontSize = 12.sp, fontWeight = FontWeight.Medium,
                color = when (status.phase) {
                    DdnsPhase.SUCCESS -> OpalPalette.AccentEmerald
                    DdnsPhase.ERROR -> OpalPalette.AccentDanger
                    else -> OpalPalette.TextSecondary
                },
            )
            if (settings.hostname.isNotBlank()) {
                CopyableInfoLine(ctx, stringResource(R.string.ddns_endpoint), "${settings.hostname}:${remote.wifiPort}")
            }
            if (status.publishedAddress.isNotBlank()) {
                CopyableInfoLine(ctx, stringResource(R.string.ddns_published), status.publishedAddress)
            }
            if (status.updatedAt > 0L) {
                OpalText(text = stringResource(R.string.ddns_last_update,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(status.updatedAt))),
                    fontSize = 11.sp, color = OpalPalette.TextMuted)
            }
            status.error?.let { DdnsErrorText(it) }
            if (!editing && status.phase == DdnsPhase.SUCCESS &&
                DdnsValidation.sameAddress(status.publishedAddress, remote.publicIpv6Address)) {
                PublicIpv6QrCard(remote, domain = settings.hostname)
            }
        } else if (status.error == DdnsError.STORAGE) {
            DdnsErrorText(DdnsError.STORAGE)
        }
        error?.let { DdnsErrorText(it) }
        if (!editing) {
            if (settings.configured || settings.enabled) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalButton(
                        label = stringResource(R.string.ddns_configure),
                        compact = true, filled = false, accent = OpalPalette.AccentBlue,
                        enabled = ready && !busy,
                        modifier = Modifier.weight(1f),
                        onClick = { error = null; editing = true },
                    )
                    if (settings.enabled) {
                        OpalButton(
                            label = stringResource(R.string.ddns_update_now),
                            compact = true, accent = OpalPalette.AccentBlue,
                            enabled = ready && !busy && status.phase != DdnsPhase.UPDATING,
                            modifier = Modifier.weight(1f),
                            onClick = { DdnsManager.requestUpdate() },
                        )
                    }
                }
            }
        } else {
            // Do not use rememberSaveable for sensitive inputs; they vanish when the IPv6 card is removed.
            var provider by remember { mutableStateOf(settings.provider) }
            var hostname by remember { mutableStateOf(settings.hostname) }
            var zone by remember { mutableStateOf(settings.zone) }
            var recordId by remember { mutableStateOf(settings.recordId) }
            var accessId by remember { mutableStateOf("") }
            var secret by remember { mutableStateOf("") }
            val reuse = settings.configured && provider == settings.provider

            OpalText(text = stringResource(R.string.ddns_provider), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            DdnsProvider.entries.chunked(2).forEach { providers ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { option ->
                        OpalButton(
                            label = ddnsProviderLabel(option), compact = true, filled = provider == option,
                            accent = OpalPalette.AccentBlue, modifier = Modifier.weight(1f), enabled = !busy,
                            onClick = {
                                if (option != provider) {
                                    provider = option
                                    hostname = if (option == settings.provider) settings.hostname else ""
                                    zone = if (option == settings.provider) settings.zone else ""
                                    recordId = if (option == settings.provider) settings.recordId else ""
                                    accessId = ""; secret = ""; error = null
                                }
                            },
                        )
                    }
                }
            }
            OpalText(text = stringResource(R.string.ddns_hostname), fontSize = 12.sp, color = OpalPalette.TextSecondary)
            OpalTextInput(hostname, { hostname = it.take(253) },
                if (provider == DdnsProvider.DUCKDNS) "myphone.duckdns.org" else "phone.example.com",
                Modifier.fillMaxWidth())
            if (provider.needsZone) {
                OpalText(text = stringResource(if (provider == DdnsProvider.CLOUDFLARE) R.string.ddns_zone_id else R.string.ddns_root_domain),
                    fontSize = 12.sp, color = OpalPalette.TextSecondary)
                OpalTextInput(zone, { zone = it.take(253) },
                    if (provider == DdnsProvider.CLOUDFLARE) "Zone ID" else "example.com", Modifier.fillMaxWidth())
            }
            if (provider.needsRecord) {
                OpalText(text = stringResource(R.string.ddns_record_id), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                OpalTextInput(recordId, { recordId = it.take(64) }, "Record ID", Modifier.fillMaxWidth())
            }
            if (provider.needsAccessId) {
                val label = if (provider == DdnsProvider.ALIYUN) "AccessKey ID" else "SecretId"
                OpalText(text = label, fontSize = 12.sp, color = OpalPalette.TextSecondary)
                OpalTextInput(accessId, { accessId = it.take(256) },
                    if (reuse) stringResource(R.string.ddns_keep_credential) else label,
                    Modifier.fillMaxWidth(), password = true)
            }
            val secretLabel = when (provider) {
                DdnsProvider.CLOUDFLARE -> "API Token"
                DdnsProvider.ALIYUN -> "AccessKey Secret"
                DdnsProvider.DNSPOD -> "SecretKey"
                DdnsProvider.DUCKDNS -> "Token"
            }
            OpalText(text = secretLabel, fontSize = 12.sp, color = OpalPalette.TextSecondary)
            OpalTextInput(secret, { secret = it.take(512) }, if (reuse) stringResource(R.string.ddns_keep_credential) else secretLabel,
                Modifier.fillMaxWidth(), password = true)
            OpalText(
                text = stringResource(if (provider == DdnsProvider.DUCKDNS) R.string.ddns_duck_hint else if (provider == DdnsProvider.CLOUDFLARE) R.string.ddns_cf_hint else R.string.ddns_record_hint),
                fontSize = 11.sp, color = OpalPalette.TextMuted,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OpalButton(
                    label = stringResource(R.string.common_cancel), compact = true, filled = false,
                    accent = OpalPalette.AccentBlue, modifier = Modifier.weight(1f), enabled = !busy,
                    onClick = { accessId = ""; secret = ""; editing = false; error = null },
                )
                OpalButton(
                    label = stringResource(R.string.ddns_save_update), compact = true,
                    accent = OpalPalette.AccentBlue, modifier = Modifier.weight(1.4f),
                    enabled = !busy && hostname.isNotBlank() && (reuse || secret.isNotBlank()),
                    onClick = {
                        busy = true
                        scope.launch {
                            error = DdnsManager.save(ctx, provider, hostname, zone, recordId, accessId, secret, true)
                            if (error == null) {
                                accessId = ""; secret = ""; editing = false
                            }
                            busy = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ddnsProviderLabel(provider: DdnsProvider): String = when (provider) {
    DdnsProvider.ALIYUN -> stringResource(R.string.ddns_provider_aliyun)
    DdnsProvider.DNSPOD -> stringResource(R.string.ddns_provider_dnspod)
    else -> provider.label
}

@Composable
private fun DdnsErrorText(error: DdnsError) {
    OpalText(
        text = stringResource(when (error) {
            DdnsError.INVALID_CONFIG -> R.string.ddns_error_config
            DdnsError.NO_ADDRESS -> R.string.ddns_error_address
            DdnsError.RECORD_MISMATCH -> R.string.ddns_error_record
            DdnsError.PROXIED -> R.string.ddns_error_proxy
            DdnsError.DISABLED_RECORD -> R.string.ddns_error_disabled
            DdnsError.API_REJECTED -> R.string.ddns_error_api
            DdnsError.NETWORK -> R.string.ddns_error_network
            DdnsError.STORAGE -> R.string.ddns_error_storage
            DdnsError.INACTIVE -> R.string.ddns_error_inactive
            DdnsError.PLUGIN_UNAVAILABLE -> R.string.ddns_error_plugin_unavailable
        }),
        fontSize = 11.sp, color = OpalPalette.AccentDanger,
    )
}
