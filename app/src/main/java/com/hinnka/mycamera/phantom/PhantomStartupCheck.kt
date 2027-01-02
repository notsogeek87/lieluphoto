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

// Last sample only, in memory. No package names, photos or event history.
internal object PhantomTiming {
    var sensorDelay: Long? = null
    var drawDelay: Long? = null
}

private data class Check(val label: Int, val ok: Boolean, val action: String? = null, val appPage: Boolean = false)

@Composable
internal fun PhantomStartupCheck(activity: Activity, resume: Int) {
    var checks by remember(resume) { mutableStateOf(emptyList<Check>()) }
    LaunchedEffect(resume) {
        if (resume == 0) return@LaunchedEffect
        val active = PhantomMonitorService.enabled(activity)
        if (active && !PhantomMonitorService.running) PhantomMonitorService.sync(activity, true)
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
        var ready = enabled && PhantomWindowService.windowAccessReady()
        if (enabled && !ready) {
            delay(700L)
            ready = PhantomWindowService.windowAccessReady()
        }
        val unrestricted = activity.getSystemService(android.os.PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(pkg) == true
        val details = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        checks = buildList {
            add(Check(if (active) R.string.ph_enabled else R.string.ph_disabled, active))
            add(Check(R.string.ph_check_overlay, Settings.canDrawOverlays(activity),
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true))
            add(Check(R.string.ph_check_files, Environment.isExternalStorageManager(),
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, true))
            add(Check(if (enabled && !ready) R.string.ph_check_reconnect else R.string.ph_check_direct,
                ready, Settings.ACTION_ACCESSIBILITY_SETTINGS))
            add(Check(R.string.ph_check_usage, usage, Settings.ACTION_USAGE_ACCESS_SETTINGS))
            add(Check(if (restricted) R.string.ph_check_restricted else R.string.ph_battery,
                unrestricted && !restricted, details, true))
            if (active) add(Check(if (PhantomMonitorService.running) R.string.ph_running else
                R.string.ph_check_monitor, PhantomMonitorService.running, details, true))
        }.sortedBy { it.ok }
    }
    if (checks.isEmpty()) return
    val close = { checks = emptyList<Check>() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.ph_check_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.ph_check_help))
                PhantomTiming.drawDelay?.let { draw ->
                    Text(stringResource(R.string.ph_last_timing,
                        PhantomTiming.sensorDelay?.toString() ?: "—", draw))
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
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } }
    )
}
