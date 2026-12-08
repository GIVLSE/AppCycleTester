package com.sequmio.givlse

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability
import com.sequmio.givlse.data.UpdateNoticePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Foreground-only, optional update notice. Google Play determines track eligibility. */
internal class PlayUpdateNotice(private val activity: Activity) {
    private val prefs = activity.getSharedPreferences("sequmio_play_update_notice", Context.MODE_PRIVATE)
    private val state = MutableStateFlow<Int?>(null)
    val available = state.asStateFlow()
    private var inFlight = false
    private var lastCheck = -1L
    private val manager by lazy { AppUpdateManagerFactory.create(activity.applicationContext) }

    fun checkOnResume() {
        val now = SystemClock.elapsedRealtime()
        if (activity.isDestroyed || inFlight || !UpdateNoticePolicy.shouldCheck(now, lastCheck)) return
        lastCheck = now
        inFlight = true
        try {
            manager.appUpdateInfo.addOnCompleteListener { task ->
                inFlight = false
                if (activity.isDestroyed || activity.isFinishing) return@addOnCompleteListener
                if (!task.isSuccessful) {
                    state.value = null
                    Log.d("SequmioUpdate", "Play update check unavailable")
                    return@addOnCompleteListener
                }
                val info = task.result
                val code = info.availableVersionCode()
                state.value = code.takeIf {
                    info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                        UpdateNoticePolicy.shouldShow(BuildConfig.VERSION_CODE, it,
                            prefs.getInt("laterVersion", 0), prefs.getLong("laterAt", 0L),
                            System.currentTimeMillis())
                }
            }
        } catch (_: Exception) {
            inFlight = false
            state.value = null
            Log.d("SequmioUpdate", "Play update check unavailable")
        }
    }

    fun later(code: Int) {
        if (state.value != code) return
        prefs.edit().putInt("laterVersion", code)
            .putLong("laterAt", System.currentTimeMillis()).apply()
        state.value = null
    }

    fun openPlay(code: Int) {
        if (state.value != code || activity.isDestroyed || activity.isFinishing) return
        // Do not start a forced update flow or restart an active Runner session.
        val pkg = activity.packageName
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
            .setPackage("com.android.vending")
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
        if (runCatching { activity.startActivity(market) }.isFailure &&
            runCatching { activity.startActivity(web) }.isFailure) {
            Toast.makeText(activity, "Could not open Google Play.", Toast.LENGTH_SHORT).show()
        } else {
            // Recheck on the next resume rather than assuming the update was installed.
            lastCheck = -1L
        }
    }
}
