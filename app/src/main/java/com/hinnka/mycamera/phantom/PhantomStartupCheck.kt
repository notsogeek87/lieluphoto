package com.hinnka.mycamera.phantom

import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hinnka.mycamera.R
import kotlinx.coroutines.delay

// Shared on the main thread. Cleared on process death.
internal object PhantomTiming {
    val timeline = PhantomTimeline { android.os.SystemClock.elapsedRealtime() }
    var sensorDelay: Long? = null
    var drawDelay: Long? = null
}

private data class Check(val label: Int, val ok: Boolean, val action: String? = null, val appPage: Boolean = false)

@Composable
internal fun PhantomStartupCheck(activity: Activity, resume: Int) {
    var checks by remember(resume) { mutableStateOf(emptyList<Check>()) }
    var snapshot by remember(resume) { mutableStateOf(android.os.Bundle()) }
    LaunchedEffect(resume) {
        if (resume == 0) return@LaunchedEffect
        val active = PhantomMonitorService.enabled(activity)
        delay(650L) // Allow the service to reconnect after an update.
        if (activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
            activity.isFinishing || activity.isDestroyed) return@LaunchedEffect
        val pkg = activity.packageName
        val enabled = activity.getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any {
                it.id?.let { id -> ComponentName.unflattenFromString(id) } == ComponentName(activity, PhantomWindowService::class.java)
            } == true
        val usage = activity.getSystemService(AppOpsManager::class.java)?.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), pkg
        ) == AppOpsManager.MODE_ALLOWED
        val restricted = activity.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
        var result = overlayCheck(activity)
        val retryMonitor = active && !result.getBoolean("foreground")
        if (retryMonitor) PhantomMonitorService.sync(activity, true)
        if (retryMonitor || (enabled && !result.getBoolean("ready"))) {
            delay(700L)
            result = overlayCheck(activity)
        }
        snapshot = result
        val ready = enabled && result.getBoolean("ready")
        val running = result.getBoolean("foreground") && result.getBoolean("monitor")
        val unrestricted = activity.getSystemService(android.os.PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(pkg) == true
        val details = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        checks = buildList {
            add(Check(if (active) R.string.ph_enabled else R.string.ph_disabled, active))
            add(Check(R.string.ph_check_overlay, Settings.canDrawOverlays(activity),
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true))
            add(Check(R.string.ph_check_files, Environment.isExternalStorageManager(),
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, true))
            add(Check(if (enabled && !result.getBoolean("ready")) R.string.ph_check_reconnect else R.string.ph_check_direct,
                ready, Settings.ACTION_ACCESSIBILITY_SETTINGS))
            add(Check(R.string.ph_check_usage, usage, Settings.ACTION_USAGE_ACCESS_SETTINGS))
            add(Check(if (restricted) R.string.ph_check_restricted else R.string.ph_battery,
                unrestricted && !restricted, details, true))
            if (active) add(Check(if (running) R.string.ph_running else
                R.string.ph_check_monitor, running, details, true))
        }.sortedBy { it.ok }
    }
    if (checks.isEmpty()) return
    val history = remember(snapshot) {
        List(snapshot.getInt("count")) { index ->
            snapshot.getLongArray("events$index")!!.toList().chunked(3).map { (ms, point, lag) ->
                PhantomTimeline.Entry(ms, TracePoint.values()[point.toInt()], lag.takeIf { it >= 0 })
            }
        }
    }
    val delays = remember(snapshot) {
        history.indices.map { index ->
            snapshot.getLongArray("delay$index")?.let { PhantomTimeline.Delays(it[0], it[1]) }
        }
    }
    var selected by remember(resume) { mutableStateOf(-1) }
    val close = { checks = emptyList<Check>() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(if (selected < 0) R.string.ph_check_title else R.string.ph_timeline)) },
        text = {
            if (selected >= 0) {
                val labels = stringArrayResource(R.array.ph_trace_labels)
                Column {
                    Row {
                        history.indices.forEach { index ->
                            TextButton(onClick = { selected = index }, enabled = selected != index) {
                                Text(if (index == 0) stringResource(R.string.ph_latest) else "−$index")
                            }
                        }
                    }
                    key(selected) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            delays.getOrNull(selected)?.let { sample ->
                                Text(stringResource(R.string.ph_probe, sample.worker, sample.main),
                                    fontSize = 13.sp, lineHeight = 17.sp)
                            }
                            Text(stringResource(R.string.ph_time_origin), fontSize = 12.sp)
                            history[selected].forEach { entry ->
                                Row {
                                    Text(entry.ms.toString().padStart(6) + "  ",
                                        fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                    val lag = entry.deliveryMs?.let { stringResource(R.string.ph_lag, it) }.orEmpty()
                                    Text(labels[entry.point.ordinal] + lag, fontSize = 13.sp, lineHeight = 17.sp)
                                }
                            }
                            Text(stringResource(R.string.ph_trace_note), fontSize = 12.sp)
                        }
                    }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                if (history.isNotEmpty()) {
                    TextButton(onClick = { selected = 0 }) { Text(stringResource(R.string.ph_timeline)) }
                } else Text(stringResource(R.string.ph_empty_trace))
                Text(stringResource(R.string.ph_check_help))
                snapshot.getLong("draw", -1L).takeIf { it >= 0 }?.let { draw ->
                    Text(stringResource(R.string.ph_last_timing,
                        snapshot.getLong("sensor", -1L).takeIf { it >= 0 }?.toString() ?: "—", draw))
                }
                checks.forEach { item ->
                    if (item.ok || item.action == null) {
                        Text((if (item.ok) "✓  " else "•  ") + stringResource(item.label))
                    } else TextButton(onClick = {
                        val uri = Uri.parse("package:" + activity.packageName)
                        val intent = Intent(item.action).apply { if (item.appPage) data = uri }
                        try {
                            activity.startActivity(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                        }
                    }) { Text("→  " + stringResource(item.label)) }
                }
            }
        },
        dismissButton = {
            if (selected >= 0) TextButton(onClick = { selected = -1 }) {
                Text(stringResource(R.string.ph_check_title))
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } }
    )
}
