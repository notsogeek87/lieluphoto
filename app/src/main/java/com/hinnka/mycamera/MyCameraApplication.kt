package com.hinnka.mycamera

import android.annotation.SuppressLint
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.hinnka.mycamera.phantom.PhantomBootReceiver
import com.hinnka.mycamera.phantom.PhantomMonitorService
import android.content.Context
import android.content.Intent
import com.hinnka.mycamera.data.ContentRepository
import com.hinnka.mycamera.gallery.GalleryManager
import com.hinnka.mycamera.phantom.PhantomService
import com.hinnka.mycamera.phantom.PhantomShortcutActivity
import com.hinnka.mycamera.raw.RawSceneExposureEstimator
import com.hinnka.mycamera.screencapture.PhantomPipPreviewCoordinator
import com.hinnka.mycamera.update.AppUpdateManager
import com.hinnka.mycamera.utils.BuglyHelper
import com.hinnka.mycamera.utils.DeviceUtil
import com.hinnka.mycamera.utils.PLog
import com.hinnka.mycamera.utils.StartupTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MyCameraApplication : Application() {
    private val applicationScope = MainScope()

    override fun onCreate() {
        super.onCreate()
        // Only the main process owns preferences, media observers and photo processing.
        if (Application.getProcessName() == "$packageName:phantom") return
        StartupTrace.mark("Application.onCreate start")
        instance = this
        applicationScope.launch(Dispatchers.Default) {
            RawSceneExposureEstimator.warmUp(this@MyCameraApplication)
        }
        StartupTrace.measure("BuglyHelper.init") {
            BuglyHelper.init(this)
        }
        val contentRepository = ContentRepository.getInstance(this)
        StartupTrace.measure("ContentRepository.initialize") {
            contentRepository.initialize()
        }
        phantomService = StartupTrace.measure("PhantomService()") {
            PhantomService(this)
        }
        recoverPrivateGalleryIndex()
        AppUpdateManager.checkOnLaunch(this)

        val userPreferencesRepository = contentRepository.userPreferencesRepository
        val monitorSamsung = DeviceUtil.canShowPhantom &&
            Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        var phantomActive = false
        if (monitorSamsung) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    if (phantomActive) PhantomMonitorService.sync(this@MyCameraApplication, true)
                }
            })
        }
        applicationScope.launch {
            StartupTrace.measure("Application.first userPreferences load") {
                userPreferencesRepository.userPreferences.first()
            }
            userPreferencesRepository.userPreferences.map { it.phantomMode }.distinctUntilChanged()
                .collect { phantomMode ->
                    StartupTrace.mark("Application.phantomMode collected", "phantomMode=$phantomMode")
                    if (monitorSamsung) {
                        phantomActive = phantomMode
                        val receiver = ComponentName(this@MyCameraApplication, PhantomBootReceiver::class.java)
                        val state = if (phantomMode) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        if (packageManager.getComponentEnabledSetting(receiver) != state) {
                            packageManager.setComponentEnabledSetting(receiver, state, PackageManager.DONT_KILL_APP)
                        }
                        PhantomMonitorService.sync(this@MyCameraApplication, phantomMode)
                    }
                    if (phantomMode) {
                        phantomService.start()
                    } else {
                        PhantomPipPreviewCoordinator.requestStop(this@MyCameraApplication)
                        phantomService.stop()
                    }
                    if (DeviceUtil.canShowPhantom) {
                        updateShortcuts(phantomMode)
                    }
                    updateWidgets(this@MyCameraApplication)
                }
        }
        StartupTrace.mark("Application.onCreate end")
    }

    private fun recoverPrivateGalleryIndex() {
        applicationScope.launch {
            try {
                val result = GalleryManager.recoverPrivatePhotoDirectoryToDatabase(this@MyCameraApplication)
                PLog.d(
                    TAG,
                    "Private gallery recovery: scanned=${result.scannedCount}, " +
                        "restored=${result.restoredCount}, existing=${result.skippedExistingCount}, " +
                        "unsupported=${result.skippedUnsupportedCount}, failed=${result.failedCount}"
                )
            } catch (e: Exception) {
                PLog.e(TAG, "Private gallery recovery failed", e)
            }
        }
    }

    private fun updateShortcuts(isActive: Boolean) {
        val shortcutManager = getSystemService(android.content.pm.ShortcutManager::class.java)
        val phantomShortcut = android.content.pm.ShortcutInfo.Builder(this, "phantom_toggle")
            .setShortLabel(getString(if (isActive) R.string.close_ghost_mode else R.string.ghost_mode))
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_camera))
            .setIntent(Intent(this, PhantomShortcutActivity::class.java).apply {
                action = Intent.ACTION_VIEW
            })
            .build()
        val lutShortcut = android.content.pm.ShortcutInfo.Builder(this, "lut_manage")
            .setShortLabel(getString(R.string.filter_management_title))
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.auto_awesome_color))
            .setIntent(Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra("route", Routes.filterManagement())
            })
            .build()
        shortcutManager.dynamicShortcuts = listOf(phantomShortcut, lutShortcut)
    }

    companion object {
        private const val TAG = "MyCameraApplication"

        lateinit var instance: MyCameraApplication

        @SuppressLint("StaticFieldLeak")
        lateinit var phantomService: PhantomService

        fun updateWidgets(context: Context) {
            val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
            val componentName =
                android.content.ComponentName(context, com.hinnka.mycamera.phantom.PhantomWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isNotEmpty()) {
                val intent = Intent(context, com.hinnka.mycamera.phantom.PhantomWidgetProvider::class.java).apply {
                    action = android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
                }
                context.sendBroadcast(intent)
            }
        }
    }
}
