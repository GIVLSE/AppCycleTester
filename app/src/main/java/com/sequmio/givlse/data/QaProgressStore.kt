package com.sequmio.givlse.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.sequmio.givlse.model.AppPoolOutcome
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/** Read the real Firebase session without instantiating another auth listener. */
internal object QaLocalAccount {
    fun app(context: Context): FirebaseApp? = runCatching {
        val appContext = context.applicationContext
        val app = synchronized(QaLocalAccount) {
            FirebaseApp.getApps(appContext).firstOrNull { it.name == "SequmioCloud" } ?:
                if (com.sequmio.givlse.BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
                    com.sequmio.givlse.BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
                    com.sequmio.givlse.BuildConfig.FIREBASE_API_KEY.isNotBlank()) {
                    FirebaseApp.initializeApp(appContext, com.google.firebase.FirebaseOptions.Builder()
                        .setProjectId(com.sequmio.givlse.BuildConfig.FIREBASE_PROJECT_ID)
                        .setApplicationId(com.sequmio.givlse.BuildConfig.FIREBASE_APP_ID)
                        .setApiKey(com.sequmio.givlse.BuildConfig.FIREBASE_API_KEY).build(), "SequmioCloud")
                } else null
        }
        app
    }.getOrNull()
    fun uid(context: Context): String? = runCatching {
        app(context)?.let { FirebaseAuth.getInstance(it).currentUser?.uid }
    }.getOrNull()
}

internal object QaProgressPolicy {
    fun dates(today: LocalDate): List<String> = (13 downTo 0).map { today.minusDays(it.toLong()).toString() }
    fun qualifies(target: JSONObject): Boolean {
        if (target.optString("origin") != "community" || target.optInt("confirmed") <= 0) return false
        val cases = target.optJSONArray("scenarios")
        if (cases != null && cases.length() > 0)
            return (0 until cases.length()).any { i ->
                cases.optJSONObject(i)?.optString("status") in listOf("PASS", "FAIL")
            }
        return ReportDetails.appOutcome(target) == AppPoolOutcome.PASSED
    }
    /** Dates are device-local calendar dates, not durations or run counters. */
    fun mergeDays(today: LocalDate, vararg sets: Collection<String>): Set<String> {
        val first = today.minusDays(59)
        val last = today.plusDays(1) // tolerate another device's adjacent time zone
        return sets.flatMap { it }.mapNotNull { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()
                ?.takeIf { !it.isBefore(first) && !it.isAfter(last) }
                ?.toString()
        }.toSet()
    }
    fun needsPush(today: LocalDate, local: Set<String>, acknowledged: Set<String>): Boolean =
        local.isNotEmpty() && (!acknowledged.containsAll(local) || acknowledged != mergeDays(today, acknowledged))

    fun due(nowMinute: Int, configuredMinute: Int, today: String, sent: String, pending: Int): Boolean =
        pending > 0 && nowMinute >= configuredMinute && sent != today
}

/** Account-scoped local cache; private cloud sync is separate from shared QA reports. */
internal class QaProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("qa_progress_v2", Context.MODE_PRIVATE)
    companion object {
        private val lock = Any()
        private val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val revision: kotlinx.coroutines.flow.StateFlow<Long> = changes
        private fun changed() { changes.value += 1 }
    }
    fun days(uid: String, pkg: String): Set<String> =
        prefs.getStringSet("days:$uid:$pkg", emptySet()).orEmpty().toSet()
    fun allDays(uid: String): Map<String, Set<String>> = synchronized(lock) {
        val prefix = "days:$uid:"
        prefs.all.keys.filter { it.startsWith(prefix) }.associate { key ->
            key.removePrefix(prefix) to prefs.getStringSet(key, emptySet()).orEmpty().toSet()
        }
    }
    fun merge(uid: String, pkg: String, values: Collection<String>, today: LocalDate = LocalDate.now()) = synchronized(lock) {
        if (syncBlocked(uid)) return@synchronized
        val old = days(uid,pkg)
        val next = QaProgressPolicy.mergeDays(today, old, values)
        if (next != old && prefs.edit().putStringSet("days:$uid:$pkg",next).commit()) changed()
    }
    fun syncStatus(uid: String): String = prefs.getString("sync_status:$uid", "Waiting for sync").orEmpty()
    fun setSyncStatus(uid: String, status: String) = synchronized(lock) {
        if (syncBlocked(uid)) return@synchronized
        if (syncStatus(uid) != status) { prefs.edit().putString("sync_status:$uid",status).apply(); changed() }
    }
    fun lastSync(uid: String): Long = prefs.getLong("last_sync:$uid",0L)
    fun markSyncSuccess(uid: String, at: Long) = synchronized(lock) {
        if (!syncBlocked(uid)) { prefs.edit().putLong("last_sync:$uid",at).apply(); changed() }
    }
    fun lastCloudPull(uid: String): String = prefs.getString("cloud_pull:$uid", "").orEmpty()
    fun markCloudPull(uid: String, day: String) = synchronized(lock) {
        if (!syncBlocked(uid)) prefs.edit().putString("cloud_pull:$uid",day).commit()
    }
    fun acknowledged(uid: String, pkg: String): Set<String> =
        prefs.getStringSet("acked:$uid:$pkg", emptySet()).orEmpty().toSet()
    fun acknowledge(uid: String, pkg: String, dates: Collection<String>) = synchronized(lock) {
        if (!syncBlocked(uid)) prefs.edit().putStringSet("acked:$uid:$pkg", dates.toSet()).commit()
    }
    fun lastRecovery(uid: String) = prefs.getString("recovered:$uid", "").orEmpty()
    fun markRecovered(uid: String, day: String) = synchronized(lock) {
        if (!syncBlocked(uid)) prefs.edit().putString("recovered:$uid",day).commit()
    }
    fun syncBlocked(uid: String) = prefs.getBoolean("sync_blocked:$uid",false)
    fun blockSync(uid: String, value: Boolean) = synchronized(lock) {
        prefs.edit().putBoolean("sync_blocked:$uid",value).commit()
    }
    fun record(report: JSONObject) {
        if (ManualReview.pending(report).isNotEmpty()) return
        val uid = report.optString("testerUid").takeIf { it.isNotBlank() } ?: return
        val targets = report.optJSONArray("targets") ?: return
        val end = report.optLong("endedAt").takeIf { it > 0 } ?: return
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
        if (syncBlocked(uid)) return
        for (i in 0 until targets.length()) {
            val target = targets.optJSONObject(i) ?: continue
            if (target.optString("accountUid") != uid || !QaProgressPolicy.qualifies(target)) continue
            val pkg = target.optString("packageName").takeIf { it.isNotBlank() } ?: continue
            val cases = target.optJSONArray("scenarios")
            val executed = if (cases != null && cases.length() > 0) {
                (0 until cases.length()).mapNotNull { j ->
                    val case = cases.optJSONObject(j) ?: return@mapNotNull null
                    if (case.optString("status") !in listOf("PASS","FAIL")) return@mapNotNull null
                    val at = case.optLong("endedAt").takeIf { it > 0 } ?: return@mapNotNull null
                    Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toString()
                }
            } else if (report.optString("reason") != "Process or Accessibility service interrupted") listOf(day.toString())
            else emptyList()
            merge(uid,pkg,executed)
        }
    }
    fun setJoined(uid: String, packages: List<String>, installed: Set<String>) {
        prefs.edit().putStringSet("joined:$uid", packages.filter { it in installed }.toSet()).apply()
    }
    fun pending(uid: String, day: String): Set<String> =
        prefs.getStringSet("joined:$uid", emptySet()).orEmpty().filter { day !in days(uid,it) }.toSet()
    fun enabled(uid: String) = prefs.getBoolean("reminder:$uid", false)
    fun minute(uid: String) = prefs.getInt("minute:$uid", 18*60).coerceIn(0,1439)
    fun lastSent(uid: String) = prefs.getString("sent:$uid","").orEmpty()
    fun setEnabled(uid: String, value: Boolean) { prefs.edit().putBoolean("reminder:$uid",value).apply() }
    fun setMinute(uid: String, value: Int) { prefs.edit().putInt("minute:$uid",value.coerceIn(0,1439)).apply() }
    fun markSent(uid: String, day: String) { prefs.edit().putString("sent:$uid",day).apply() }
    fun clear(uid: String) = synchronized(lock) {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.endsWith(":$uid") || it.startsWith("days:$uid:") || it.startsWith("acked:$uid:") }.forEach { editor.remove(it) }
        editor.commit()
        changed()
    }
}
