package com.sequmio.givlse.data

import android.content.Context
import android.util.Log
import androidx.work.*
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.concurrent.TimeUnit

/** A durable private date sync, independent of the QA-report-sharing switch. */
internal object QaProgressSync {
    private fun name(uid: String) = "qa_progress_sync_" + uid
    fun enqueue(context: Context, uid: String, forceRecovery: Boolean = false, forcePull: Boolean = false) {
        if (uid.isBlank() || QaLocalAccount.uid(context) != uid) return
        val store = QaProgressStore(context)
        if (store.syncBlocked(uid)) return
        val today = LocalDate.now()
        if (!forceRecovery && !forcePull && store.lastCloudPull(uid) == today.toString() &&
            store.lastRecovery(uid).isNotBlank() && store.allDays(uid).none { (pkg,dates) ->
                QaProgressPolicy.needsPush(today,QaProgressPolicy.mergeDays(today,dates),store.acknowledged(uid,pkg))
            }) return
        store.setSyncStatus(uid,"Sync pending")
        val request=OneTimeWorkRequestBuilder<QaProgressSyncWorker>()
            .setInputData(workDataOf("uid" to uid, "forceRecovery" to forceRecovery, "forcePull" to forcePull))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS)
            .build()
        // Serialize local syncs. An update made during a running sync gets a successor.
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            name(uid),if(forceRecovery) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,request)
        Log.d("SequmioProgress","Progress sync queued (manual=$forceRecovery)")
    }
    fun cancel(context: Context,uid: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(name(uid))
    }
}

class QaProgressSyncWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
    private val store=QaProgressStore(applicationContext)
    private val uid get()=inputData.getString("uid").orEmpty()
    private fun current()=uid.isNotBlank() && QaLocalAccount.uid(applicationContext)==uid && !store.syncBlocked(uid) && !isStopped
    private fun requireCurrent() { if(!current()) throw CancellationException("Account changed") }
    private fun readDays(value: Any?): List<String> = (value as? List<*>)?.filterIsInstance<String>().orEmpty()
    private fun validPackage(pkg: String) = pkg.length <= 255 && pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))

    override suspend fun doWork(): Result {
        if(!current()) return Result.success()
        val app=QaLocalAccount.app(applicationContext) ?: return Result.success()
        val db=FirebaseFirestore.getInstance(app)
        val today=LocalDate.now()
        val forceRecovery=inputData.getBoolean("forceRecovery",false)
        Log.d("SequmioProgress","Progress sync started (manual=$forceRecovery, attempt=$runAttemptCount)")
        val collection=db.collection("users").document(uid).collection("qaProgress")
        try {
            withTimeout(60_000L) {
                // Reprocess only this account's retained terminal local reports.
                val before = store.allDays(uid).values.sumOf { it.size }
                for (report in RunReportStore(applicationContext).recent()) {
                    requireCurrent()
                    val json=org.json.JSONObject(report.rawJson)
                    if(report.endedAt > 0 && json.optString("testerUid")==uid) store.record(json)
                }
                // Server reads, never overwrite local dates with an empty cached snapshot.
                val pull = forceRecovery || inputData.getBoolean("forcePull",false) || store.lastCloudPull(uid) != today.toString()
                if (pull) {
                    val cloud = collection.get(Source.SERVER).await().documents
                    requireCurrent()
                    val remotePackages = cloud.map { it.id }.toSet()
                    for (pkg in store.allDays(uid).keys - remotePackages) store.acknowledge(uid,pkg,emptyList())
                    for (doc in cloud) {
                        if (!validPackage(doc.id)) continue
                        val days = readDays(doc.get("days"))
                        store.merge(uid, doc.id, days, today)
                        store.acknowledge(uid, doc.id, days)
                    }
                }
                // Restore from local cache first; migrate legacy dates even if the old
                // shared-report query/index is unavailable.
                suspend fun push() {
                    for((pkg,dates) in store.allDays(uid)) {
                        requireCurrent()
                        if(!validPackage(pkg)) continue
                        val local=QaProgressPolicy.mergeDays(today,dates)
                        val acked = store.acknowledged(uid, pkg)
                        if (!QaProgressPolicy.needsPush(today, local, acked)) continue
                        val doc=collection.document(pkg)
                        val merged=db.runTransaction { tx ->
                            val previous=readDays(tx.get(doc).get("days"))
                            val union=QaProgressPolicy.mergeDays(today,previous,local)
                            if(union!=previous.toSet()) tx.set(doc,mapOf("days" to union.sorted()))
                            union.toList()
                        }.await()
                        requireCurrent()
                        store.merge(uid,pkg,merged,today)
                        store.acknowledge(uid,pkg,merged)
                    }
                }
                push()
                // Shared testRuns are a migration/recovery fallback, not a daily feed.
                if(forceRecovery || store.lastRecovery(uid).isBlank()) {
                    // Previously shared PASS/FAIL cases can recover lost dates.
                    // Use current verified membership and exclude the user's own apps.
                    val joined=db.collection("memberships").whereEqualTo("userUid",uid)
                        .get(Source.SERVER).await().documents.filter { it.getBoolean("selfConfirmed")==true }
                        .mapNotNull { it.getString("packageName") }.toSet()
                    requireCurrent()
                    if(joined.isNotEmpty()) {
                        val zone=ZoneId.systemDefault()
                        val cutoff=Timestamp(Date.from(today.minusDays(14).atStartOfDay(zone).toInstant()))
                        val query=db.collection("testRuns").whereEqualTo("testerUid",uid)
                            .whereGreaterThanOrEqualTo("endedAt",cutoff).orderBy("endedAt").limit(250)
                        var page=query.get(Source.SERVER).await()
                        while(true) {
                            requireCurrent()
                            val recovered=mutableMapOf<String,MutableSet<String>>()
                            for(doc in page.documents) {
                                val pkg=doc.getString("appId") ?: continue
                                if(pkg !in joined || !validPackage(pkg) || doc.getString("ownerUid")==uid ||
                                    doc.getString("testerUid")!=uid || doc.getString("status") !in listOf("PASS","FAIL")) continue
                                val date=doc.getTimestamp("endedAt")?.toDate()?.toInstant()?.atZone(zone)?.toLocalDate() ?: continue
                                recovered.getOrPut(pkg){mutableSetOf()}.add(date.toString())
                            }
                            recovered.forEach { (pkg,days) -> store.merge(uid,pkg,days,today) }
                            if(page.size()<250) break
                            page=query.startAfter(page.documents.last()).get(Source.SERVER).await()
                        }
                        push()
                    }
                    requireCurrent()
                    store.markRecovered(uid,today.toString())
                }
                requireCurrent()
                val total = store.allDays(uid).values.sumOf { it.size }
                if (pull) store.markCloudPull(uid, today.toString())
                store.markSyncSuccess(uid, System.currentTimeMillis())
                store.setSyncStatus(uid,"Progress synced — $total saved app-days (+${(total-before).coerceAtLeast(0)} restored)")
                Log.i("SequmioProgress","Progress synced: $total saved app-days")
            }
            return Result.success()
        } catch(e: kotlinx.coroutines.TimeoutCancellationException) {
            if(current()) { store.setSyncStatus(uid,"Sync pending — timed out"); Log.w("SequmioProgress","Progress sync timed out") }
            return if(current() && runAttemptCount<8) Result.retry() else Result.success()
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) {
            if(!current()) return Result.success()
            Log.w("SequmioProgress","Private progress sync incomplete",e)
            val reason = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code?.name ?: e.javaClass.simpleName
            store.setSyncStatus(uid,"Sync pending — $reason")
            return if(runAttemptCount<8) Result.retry() else Result.success()
        }
    }
}
