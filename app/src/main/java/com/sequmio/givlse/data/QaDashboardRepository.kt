package com.sequmio.givlse.data

import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import com.sequmio.givlse.account.SequmioAccount
import kotlinx.coroutines.tasks.await

data class QaStep(
    val step: Int, val action: String, val status: String,
    val ms: Long, val detail: String, val scenario: String
)
data class QaRun(
    val id: String, val appId: String, val status: String,
    val build: String, val model: String, val androidApi: Int,
    val suite: String, val scenario: String, val versions: String,
    val endedAt: Long, val testerUid: String, val steps: List<QaStep>,
    val runId: String = "", val elapsedSeconds: Long = -1L, val buildCode: Long = 0L,
    val sessionStatus: String = "", val startedAt: Long = 0L
)
data class QaDigest(
    val day: String, val total: Int, val pass: Int, val fail: Int,
    val stopped: Int, val incomplete: Int, val devices: Int,
    val testers: Int, val emailed: Boolean
)
data class QaDashboardData(val runs: List<QaRun>, val digests: List<QaDigest>,
    val joined: Long? = null, val publishedCases: List<QaCaseKey>? = null, val limited: Boolean = false,
    val nextCursor: DocumentSnapshot? = null, val digestsAvailable: Boolean = false,
    val digestCursor: DocumentSnapshot? = null, val windowDay: String? = null) {
    val total: Int get() = runs.size
    val pass: Int get() = runs.count { it.status == "PASS" }
    val fail: Int get() = runs.count { it.status == "FAIL" }
    val devices: Int get() = runs.map { it.model + "|" + it.androidApi }.distinct().size
    val byBuild: Map<String, List<QaRun>> get() = runs.groupBy { it.build }
    val bySuite: Map<String, List<QaRun>> get() = runs.groupBy { it.suite }
}

/**
 * Owner-only queries. Uses an equality filter already covered by Firestore
 * security rules; never downloads another developer's private test results.
 */
internal data class QaRosterEntry(val testerUid: String, val apps: List<PublishedApp>, val joinedAt: Long,
    val displayName: String = "")
internal data class QaRosterMemberships(val joined: Set<String>, val verified: Boolean)
internal data class QaRoster(val entries: List<QaRosterEntry>, val nextCursor: DocumentSnapshot?,
    val memberships: QaRosterMemberships = QaRosterMemberships(emptySet(), false))
internal object QaRosterPolicy {
    fun externalIds(owner: String, ids: List<String>): List<String> =
        ids.filter { it.isNotBlank() && it != owner }.distinct()
    fun externalCount(total: Long, self: Long): Long = (total - self).coerceAtLeast(0L)
    fun displayName(shared: String?, publicOwnerName: String?, position: Int): String =
        shared?.takeIf { it.isNotBlank() } ?: publicOwnerName?.takeIf { it.isNotBlank() } ?: "QA tester " + position
}

class QaDashboardRepository(private val account: SequmioAccount) {
    /** Explicit owner-only action; no roster downloads during normal dashboard refresh. */
    internal suspend fun roster(appId: String, previous: QaRoster? = null): QaRoster {
        val uid = requireNotNull(account.profile?.uid) { "Sign in first" }
        val db = requireNotNull(account.cloudStore()) { "Cloud backend unavailable" }
        val app = CommunityRepository(account).myPublishedApp(appId)
        require(app?.ownerUid == uid) { "Only the listing owner can view QA" }
        val query = db.collection("memberships").whereEqualTo("packageName", appId)
            .whereEqualTo("selfConfirmed", true).orderBy(com.google.firebase.firestore.FieldPath.documentId())
        val cursor = previous?.nextCursor
        require(previous == null || cursor != null) { "No more memberships" }
        val docs = (if (cursor == null) query else query.startAfter(cursor))
            .limit(51).get(Source.SERVER).await().documents
        val page = docs.take(50)
        val memberships = page.groupBy { it.getString("userUid").orEmpty() }
        val ids = QaRosterPolicy.externalIds(uid, memberships.keys.toList())
            .filterNot { id -> previous?.entries.orEmpty().any { it.testerUid == id } }
        val apps = CommunityRepository(account).publishedByOwners(ids).groupBy { it.ownerUid }
        require(account.profile?.uid == uid) { "Account changed" }
        val entries = ids.map { id ->
            val rows = memberships[id].orEmpty()
            QaRosterEntry(id, apps[id].orEmpty(), rows
                .mapNotNull { it.getTimestamp("joinedAt")?.toDate()?.time }.minOrNull() ?: 0L,
                rows.mapNotNull { it.getString("testerDisplayName")?.takeIf { name -> name.isNotBlank() } }.firstOrNull().orEmpty())
        }
        val ownMemberships = previous?.memberships ?: try {
            QaRosterMemberships(CommunityRepository(account).joined().filter { it.selfConfirmed }.map { it.packageName }.toSet(), true)
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { QaRosterMemberships(emptySet(), false) }
        require(account.profile?.uid == uid) { "Account changed" }
        return QaRoster(previous?.entries.orEmpty() + entries, page.lastOrNull()?.takeIf { docs.size > 50 }, ownMemberships)
    }
    /** Count confirmed external accounts; subtract any legacy self-membership. */
    suspend fun joinedCount(appId: String, force: Boolean = false): Long {
        val db = requireNotNull(account.cloudStore()) { "Cloud backend unavailable" }
        val uid = requireNotNull(account.profile?.uid) { "Sign in first" }
        val key = "joined-count:" + appId
        if (!force) CloudReadCache.get<Long>(uid, key)?.let { return it }
        val token = CloudReadCache.token()
        val total = db.collection("memberships").whereEqualTo("packageName", appId)
            .whereEqualTo("selfConfirmed", true).count().get(AggregateSource.SERVER).await().count
        val self = db.collection("memberships").whereEqualTo("userUid", uid)
            .whereEqualTo("packageName", appId).whereEqualTo("selfConfirmed", true)
            .count().get(AggregateSource.SERVER).await().count
        val result = QaRosterPolicy.externalCount(total, self)
        require(account.profile?.uid == uid) { "Account changed" }
        CloudReadCache.put(uid,key,result,token)
        return result
    }

    /** One session per tester/runId, not one row per uploaded test case. */
    suspend fun today(appId: String, force: Boolean = false): QaTodaySummary {
        val uid = requireNotNull(account.profile?.uid) { "Sign in first" }
        val db = requireNotNull(account.cloudStore()) { "Cloud backend unavailable" }
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone)
        val key = "today:" + appId + ":" + day
        if (!force) CloudReadCache.get<QaTodaySummary>(uid,key)?.let { return it }
        val token = CloudReadCache.token()
        val start = Timestamp(Date.from(day.atStartOfDay(zone).toInstant()))
        val end = Timestamp(Date.from(day.plusDays(1).atStartOfDay(zone).toInstant()))
        val docs = db.collection("testRuns").whereEqualTo("ownerUid", uid)
            .whereEqualTo("appId", appId).whereGreaterThanOrEqualTo("endedAt", start)
            .whereLessThan("endedAt", end).get(Source.SERVER).await().documents
        val cases = docs.mapNotNull { doc ->
            val tester = doc.getString("testerUid").orEmpty()
            val run = doc.getString("runId").orEmpty()
            if (tester.isBlank() || tester == uid || run.isBlank()) null
            else QaPreviewCase(tester, run, doc.getString("status").orEmpty())
        }
        require(account.profile?.uid == uid) { "Account changed" }
        val result = QaTodaySummary.fromCases(cases)
        CloudReadCache.put(uid,key,result,token)
        return result
    }

    suspend fun load(appId: String, days: Int = 7, previous: QaDashboardData? = null,
        force: Boolean = false): QaDashboardData {
        val uid = requireNotNull(account.profile?.uid) { "Sign in first" }
        val db = requireNotNull(account.cloudStore()) { "Cloud backend unavailable" }
        require(days in listOf(0, 1, 7, 30))
        val zone = java.time.ZoneOffset.UTC
        val today = LocalDate.now(zone)
        val key = "dashboard:" + appId + ":" + days + ":" + today
        if (previous == null && !force) CloudReadCache.get<QaDashboardData>(uid,key)?.let { return it }
        val token = CloudReadCache.token()
        val end = Timestamp(Date.from(today.plusDays(1).atStartOfDay(zone).toInstant()))
        require(previous == null || previous.windowDay == today.toString()) { "UTC day changed; refresh the dashboard" }
        // Use the descending owner/app/time index; never mix other apps.
        val base = db.collection("testRuns").whereEqualTo("ownerUid", uid)
            .whereEqualTo("appId", appId).whereLessThan("endedAt", end)
        val query = if (days == 0) base else base.whereGreaterThanOrEqualTo("endedAt",
            Timestamp(Date.from(today.minusDays(days.toLong() - 1).atStartOfDay(zone).toInstant())))
        val ordered = query.orderBy("endedAt", Query.Direction.DESCENDING)
        val cursor = previous?.nextCursor
        require(previous == null || cursor != null) { "No more reports" }
        val page = (if (cursor == null) ordered else ordered.startAfter(cursor))
            .limit(101).get(Source.SERVER).await().documents
        val runDocs = page.take(100)
        val runs = runDocs.map { doc ->
            val steps = (doc.get("stepResults") as? List<*>).orEmpty()
                .mapNotNull { row ->
                    val item = row as? Map<*, *> ?: return@mapNotNull null
                    QaStep(
                        (item["stepIndex"] as? Number)?.toInt() ?: 0,
                        item["action"] as? String ?: "",
                        item["status"] as? String ?: "",
                        (item["durationMs"] as? Number)?.toLong() ?: 0,
                        item["message"] as? String ?: "",
                        item["scenarioName"] as? String ?: ""
                    )
                }
            QaRun(
                doc.id,
                doc.getString("appId").orEmpty(),
                doc.getString("status").orEmpty(),
                doc.getString("appVersion") ?: "unknown",
                (doc.getString("deviceManufacturer").orEmpty() + " " +
                    doc.getString("deviceModel").orEmpty()).trim(),
                doc.getLong("androidApi")?.toInt() ?: 0,
                doc.getString("suite").orEmpty(),
                doc.getString("scenarioName").orEmpty(),
                doc.getString("scenarioVersions").orEmpty(),
                doc.getTimestamp("endedAt")?.toDate()?.time ?: 0,
                doc.getString("testerUid").orEmpty(),
                steps,
                doc.getString("runId").orEmpty(), doc.getLong("elapsedSeconds") ?: -1L,
                doc.getLong("appVersionCode") ?: 0L, doc.getString("sessionStatus").orEmpty(),
                doc.getTimestamp("startedAt")?.toDate()?.time ?: 0L
            )
        }.sortedByDescending { it.endedAt }
        suspend fun <T> optional(block: suspend () -> T): T? = try { block() }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { null }
        val reports = if (previous != null) null else optional {
            val daily = db.collection("dailyReports").whereEqualTo("ownerUid",uid)
                .whereEqualTo("appId",appId)
            val bounded = if (days == 0) daily else daily.whereGreaterThanOrEqualTo(
                "dayUtc", today.minusDays(days.toLong()-1).toString())
            bounded.orderBy("dayUtc", Query.Direction.DESCENDING).limit(31)
                .get(Source.SERVER).await().documents
        }
        val digests = previous?.digests ?: parseDigests(reports.orEmpty().take(30))
        val digestCursor = if (previous != null) previous.digestCursor else reports?.take(30)?.lastOrNull()
            ?.takeIf { (reports?.size ?: 0) > 30 }
        val joined = if (previous != null) previous.joined else optional { joinedCount(appId,force) }
        val publishedCases = if (previous != null) previous.publishedCases else optional {
            val app = CommunityRepository(account).myPublishedApp(appId)
            require(app != null && app.status == "published")
            ScenarioCodec.parseAll(app.scenarioJson, appId).map {
                QaCaseKey(it.suite, it.name, it.version.toString())
            }
        }
        require(account.profile?.uid == uid) { "Account changed" }
        val result = QaDashboardData(
            (previous?.runs.orEmpty() + runs).distinctBy { it.id }.sortedByDescending { it.endedAt },
            digests, joined, publishedCases, page.size > 100,
            runDocs.lastOrNull()?.takeIf { page.size > 100 }, previous?.digestsAvailable ?: (reports != null),
            digestCursor,today.toString())
        if (previous == null) CloudReadCache.put(uid,key,result,token)
        return result
    }

    suspend fun loadMoreDigests(appId: String, days: Int, previous: QaDashboardData): QaDashboardData {
        val uid = requireNotNull(account.profile?.uid) { "Sign in first" }
        val db = requireNotNull(account.cloudStore()) { "Cloud backend unavailable" }
        val today = LocalDate.now(java.time.ZoneOffset.UTC)
        require(previous.windowDay == today.toString()) { "UTC day changed; refresh the dashboard" }
        val cursor = requireNotNull(previous.digestCursor) { "No more daily summaries" }
        val daily = db.collection("dailyReports").whereEqualTo("ownerUid",uid)
            .whereEqualTo("appId",appId)
        val bounded = if (days == 0) daily else daily.whereGreaterThanOrEqualTo(
            "dayUtc",today.minusDays(days.toLong()-1).toString())
        val page = bounded.orderBy("dayUtc",Query.Direction.DESCENDING).startAfter(cursor)
            .limit(31).get(Source.SERVER).await().documents
        require(account.profile?.uid == uid) { "Account changed" }
        return previous.copy(
            digests=(previous.digests+parseDigests(page.take(30))).distinctBy { it.day }.sortedByDescending { it.day },
            digestCursor=page.take(30).lastOrNull()?.takeIf { page.size>30 })
    }

    private fun parseDigests(reports: List<DocumentSnapshot>): List<QaDigest> = reports.map { d ->
            QaDigest(
                d.getString("dayUtc") ?: "",
                d.getLong("total")?.toInt() ?: 0,
                d.getLong("pass")?.toInt() ?: 0,
                d.getLong("fail")?.toInt() ?: 0,
                d.getLong("stopped")?.toInt() ?: 0,
                d.getLong("incomplete")?.toInt() ?: 0,
                d.getLong("uniqueDevices")?.toInt() ?: 0,
                d.getLong("uniqueTesters")?.toInt() ?: 0,
                d.getBoolean("emailSent") == true
            )
        }.sortedByDescending { it.day }
}
