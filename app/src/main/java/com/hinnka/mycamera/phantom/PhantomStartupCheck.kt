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

private data class Missing(val label: Int, val action: String, val appPage: Boolean = false)

@Composable
internal fun PhantomStartupCheck(activity: Activity, resume: Int) {
    var missing by remember(resume) { mutableStateOf(emptyList<Missing>()) }
    LaunchedEffect(resume) {
        if (resume == 0) return@LaunchedEffect
        val active = PhantomMonitorService.enabled(activity)
        if (active && !PhantomMonitorService.running) PhantomMonitorService.sync(activity, true)
        delay(1000L) // Give the system time to bind after an update.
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
        missing = buildList {
            if (!Settings.canDrawOverlays(activity))
                add(Missing(R.string.ph_check_overlay, Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true))
            if (!Environment.isExternalStorageManager())
                add(Missing(R.string.ph_check_files, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, true))
            if (!enabled || !PhantomWindowService.connected)
                add(Missing(if (enabled) R.string.ph_check_reconnect else R.string.ph_check_direct,
                    Settings.ACTION_ACCESSIBILITY_SETTINGS))
            if (!usage && !PhantomWindowService.connected)
                add(Missing(R.string.ph_check_usage, Settings.ACTION_USAGE_ACCESS_SETTINGS))
            if (restricted || (active && !PhantomMonitorService.running))
                add(Missing(if (restricted) R.string.ph_check_restricted else R.string.ph_check_monitor,
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true))
        }
    }
    if (missing.isEmpty()) return
    val close = { missing = emptyList<Missing>() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.ph_check_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.ph_check_help))
                missing.forEach { item ->
                    TextButton(onClick = {
                        val uri = Uri.parse("package:" + activity.packageName)
                        val intent = Intent(item.action).apply { if (item.appPage) data = uri }
                        try {
                            activity.startActivity(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                        }
                    }) { Text(stringResource(item.label)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } }
    )
}
