package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import ch.rmy.android.http_shortcuts.utils.AppOverlayUtil
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FloatingOverlayController
@Inject
constructor(
    private val context: Context,
    private val store: FloatingOverlayStore,
    private val appOverlayUtil: AppOverlayUtil,
) {
    fun canDrawOverlays(): Boolean =
        appOverlayUtil.canDrawOverlays()

    fun syncServiceWithConfig() {
        val config = store.getConfig()
        if (config.serviceEnabled && canDrawOverlays()) {
            startForegroundOverlayService()
        } else {
            stopServiceInternal()
        }
    }

    fun startService(): Boolean {
        if (!canDrawOverlays()) {
            return false
        }
        store.updateConfig { it.copy(serviceEnabled = true, ballsHidden = false) }
        startForegroundOverlayService()
        return true
    }

    fun stopService() {
        store.updateConfig { it.copy(serviceEnabled = false) }
        stopServiceInternal()
    }

    fun toggleBallsVisibility() {
        val updated = store.updateConfig { it.copy(ballsHidden = !it.ballsHidden) }
        if (updated.serviceEnabled && canDrawOverlays()) {
            startForegroundOverlayService()
        }
    }

    private fun startForegroundOverlayService() {
        ContextCompat.startForegroundService(
            context,
            Intent(context, FloatingOverlayService::class.java),
        )
    }

    private fun stopServiceInternal() {
        context.stopService(Intent(context, FloatingOverlayService::class.java))
    }
}
