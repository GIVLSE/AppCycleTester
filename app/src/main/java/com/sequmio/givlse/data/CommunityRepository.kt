package com.sequmio.givlse.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.Source
import com.sequmio.givlse.account.SequmioAccount
import kotlinx.coroutines.tasks.await

data class PublishedApp(
    val packageName: String,
    val name: String,
    val description: String,
    val ownerUid: String,
    val ownerName: String,
    val googleGroupUrl: String,
    val optInUrl: String,
    val playStoreUrl: String,
    val scenarioJson: String,
    val status: String,
    val iconPng: String = "",
    val scenarioVersion: Long = 0L,
    val appType: AppType = AppType.APPLICATION
)

internal fun PublishedApp.toDraft() = MyAppDraft(
    appName = name, packageName = packageName, description = description,
    googleGroupUrl = googleGroupUrl, optInUrl = optInUrl,
    playStoreUrl = playStoreUrl, scenarioJson = scenarioJson, appType = appType
)

data class CatalogPage(val apps: List<PublishedApp>, val nextCursor: String?)

data class JoinedTest(
    val packageName: String,
    val joinedAt: Long,
    val selfConfirmed: Boolean
)

/**
 * Firebase-hosted community catalog; there are no fabricated local listings.
 * Joining is user self-attestation (not a Google Groups/Play verification).
 * Only app owners can write or unpublish their own listing (firestore.rules).
 */
class CommunityRepository(private val account: SequmioAccount) {
    private fun db(): FirebaseFirestore = account.cloudStore()
        ?: error("Google sign-in and Firebase configuration are required.")

    private fun requiredUid(): String = requireNotNull(account.profile?.uid) {
        "Sign in with Google first."
    }

    private fun cacheUid() = account.profile?.uid.orEmpty()
    suspend fun published(): List<PublishedApp> = publishedPage().apps

    suspend fun publishedPage(after: String? = null, force: Boolean = false): CatalogPage {
        val uid = cacheUid()
        val key = "catalog:" + after.orEmpty()
        if (!force) CloudReadCache.get<CatalogPage>(uid, key)?.let { return it }
        val token = CloudReadCache.token()
        val base = db().collection("apps").whereEqualTo("status", "published")
            .orderBy(FieldPath.documentId()).limit(20)
        val query = if (after == null) base else base.startAfter(after)
        val snapshot = query.get(Source.SERVER).await()
        require(cacheUid() == uid) { "Account changed" }
        val page = CatalogPage(snapshot.documents.mapNotNull { fromDocument(it.data.orEmpty()) },
            snapshot.documents.lastOrNull()?.id?.takeIf { snapshot.size() == 20 })
        CloudReadCache.put(uid, key, page, token)
        return page
    }

    suspend fun publishedApp(packageName: String): PublishedApp? =
        publishedByIds(listOf(packageName)).firstOrNull()

    suspend fun publishedByIds(packages: Collection<String>, force: Boolean = false): List<PublishedApp> {
        val uid = cacheUid()
        val token = CloudReadCache.token()
        val result = mutableListOf<PublishedApp>()
        val missing = packages.distinct().filter { pkg ->
            val cached = if (force) null else CloudReadCache.get<PublishedApp>(uid, "app:" + pkg)
            if (cached != null) result.add(cached)
            cached == null
        }
        for (chunk in missing.chunked(10)) {
            val snapshot = db().collection("apps").whereEqualTo("status", "published")
                .whereIn(FieldPath.documentId(), chunk).get(Source.SERVER).await()
            require(cacheUid() == uid) { "Account changed" }
            snapshot.documents.mapNotNull { fromDocument(it.data.orEmpty()) }.forEach {
                result += it
                CloudReadCache.put(uid, "app:" + it.packageName, it, token)
            }
        }
        require(cacheUid() == uid) { "Account changed" }
        return result
    }

    /** Include unpublished listings; server query must be scoped to the signed-in owner. */
    suspend fun myApps(uid: String): List<PublishedApp> {
        require(uid == requiredUid()) { "Account changed" }
        val snapshot = db().collection("apps").whereEqualTo("ownerUid", uid)
            .get(com.google.firebase.firestore.Source.SERVER).await()
        require(uid == requiredUid()) { "Account changed" }
        return snapshot.documents.mapNotNull { fromDocument(it.data.orEmpty()) }
            .filter { it.ownerUid == uid }
            .sortedWith(compareBy<PublishedApp> { it.name.lowercase() }.thenBy { it.packageName })
    }

    suspend fun myPublishedApp(packageName: String): PublishedApp? {
        val doc = db().collection("apps").document(packageName).get().await()
        val app = fromDocument(doc.data.orEmpty())
        return app?.takeIf { it.ownerUid == requiredUid() }
    }

    suspend fun savePublished(draft: MyAppDraft, scenarioJson: String, iconPng: String? = null) {
        val uid = requiredUid()
        val errors = draft.validateForPublish()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        val testCases = ScenarioCodec.parseAll(scenarioJson, draft.packageName)
        require(scenarioJson.length <= 48_000) { "Scenario is too large." }
        val doc = db().collection("apps").document(draft.packageName)
        db().runTransaction { transaction ->
            val existing = transaction.get(doc)
            if (existing.exists() && existing.getString("ownerUid") != uid) {
                error("This package name belongs to another developer")
            }
            val changed = !existing.exists() ||
                existing.getString("scenarioJson") != scenarioJson
            val oldVersion = existing.getLong("scenarioVersion")?.toInt() ?: 0
            val version = if (changed) oldVersion + 1 else maxOf(oldVersion, 1)
            val fields = mutableMapOf<String, Any>(
                "packageName" to draft.packageName,
                "name" to draft.appName,
                "description" to draft.description,
                "ownerUid" to uid,
                "ownerName" to (account.profile?.name.orEmpty().ifBlank { "Developer" }),
                "googleGroupUrl" to draft.googleGroupUrl,
                "optInUrl" to draft.optInUrl,
                "playStoreUrl" to draft.playStoreUrl,
                "scenarioJson" to scenarioJson,
                "appType" to draft.appType.name,
                "scenarioVersion" to version,
                "status" to "published",
                "updatedAt" to Timestamp.now()
            )
            // Keep a previous icon if the developer's app is temporarily unavailable locally.
            val publishedIcon = iconPng ?: existing.getString("iconPng")
            if (!publishedIcon.isNullOrBlank() && publishedIcon.length <= AppIconCodec.MAX_ENCODED)
                fields["iconPng"] = publishedIcon
            transaction.set(doc, fields)
            if (changed) {
                val history = doc.collection("scenarioVersions")
                    .document("v" + version.toString().padStart(6, '0'))
                transaction.set(history, mapOf(
                    "ownerUid" to uid,
                    "appId" to draft.packageName,
                    "version" to version,
                    "scenarioJson" to scenarioJson,
                    "suiteNames" to testCases.map { it.suite }.distinct(),
                    "updatedAt" to Timestamp.now()
                ))
            }
        }.await()
        CloudReadCache.invalidateAll()
    }

    suspend fun unpublish(packageName: String) {
        val uid = requiredUid()
        val doc = db().collection("apps").document(packageName)
        val data = doc.get().await()
        require(data.getString("ownerUid") == uid) { "Only the owner may unpublish." }
        doc.update("status", "draft", "updatedAt", Timestamp.now()).await()
        CloudReadCache.invalidateAll()
    }

    /** Archive a previously unpublished template without deleting ownership, history or QA reports. */
    suspend fun archiveTemplate(packageName: String) {
        val uid = requiredUid()
        require(packageName.isNotBlank()) { "Template package is required." }
        val doc = db().collection("apps").document(packageName)
        db().runTransaction { transaction ->
            val existing = transaction.get(doc)
            if (existing.exists()) {
                require(existing.getString("ownerUid") == uid) { "Only the owner may delete a template." }
                val status = existing.getString("status")
                require(status == "draft" || status == "archived") { "Unpublish before deleting." }
                if (status == "draft") transaction.update(doc, "status", "archived", "updatedAt", Timestamp.now())
            }
            Unit
        }.await()
        CloudReadCache.invalidateAll()
        require(cacheUid() == uid) { "Account changed." }
    }

    suspend fun joined(force: Boolean = false): List<JoinedTest> {
        val uid = requiredUid()
        if (!force) CloudReadCache.get<List<JoinedTest>>(uid, "memberships")?.let { return it }
        val token = CloudReadCache.token()
        val docs = db().collection("memberships")
            .whereEqualTo("userUid", uid).get(Source.SERVER).await().documents
        val result = docs.mapNotNull { document ->
                val packageName = document.getString("packageName") ?: return@mapNotNull null
                val time = document.getTimestamp("joinedAt")?.toDate()?.time ?: 0L
                JoinedTest(packageName, time, document.getBoolean("selfConfirmed") == true)
            }
        require(uid == requiredUid()) { "Account changed" }
        CloudReadCache.put(uid, "memberships", result, token)
        // Use the existing membership snapshot: no new reads or periodic listener.
        // A missing name must never prevent an otherwise valid plan from syncing.
        try { syncRosterNames(uid, docs) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { android.util.Log.w("SequmioSync", "QA name sync unavailable") }
        require(uid == requiredUid()) { "Account changed" }
        return result
    }

    /** Only the signed-in tester can edit their own membership display names. */
    internal suspend fun setRosterNameSharing(uid: String, share: Boolean) {
        require(requiredUid() == uid) { "Account changed" }
        if (QaNameSharing(account.evidenceContext()).decision(uid) != share) return
        val docs = db().collection("memberships").whereEqualTo("userUid", uid).get(Source.SERVER).await().documents
        syncRosterNames(uid, docs)
        CloudReadCache.invalidate(uid)
    }

    private suspend fun syncRosterNames(uid: String, docs: List<com.google.firebase.firestore.DocumentSnapshot>) {
        require(requiredUid() == uid) { "Account changed" }
        val decision = QaNameSharing(account.evidenceContext()).decision(uid) ?: return
        val desired = if (decision) account.profile?.name.orEmpty().takeIf { it.isNotBlank() && it.length <= 120 } else null
        val changed = docs.filter { it.getString("userUid") == uid && it.getBoolean("selfConfirmed") == true &&
            (if (desired == null) it.contains("testerDisplayName") else it.getString("testerDisplayName") != desired) }
        // Bound batched rule lookups: every name is checked against the owner's profile.
        for (chunk in changed.chunked(10)) {
            require(requiredUid() == uid && QaNameSharing(account.evidenceContext()).decision(uid) == decision) { "Account or sharing preference changed" }
            val batch = db().batch()
            for (doc in chunk) batch.update(doc.reference, "testerDisplayName",
                desired ?: com.google.firebase.firestore.FieldValue.delete())
            batch.commit().await()
        }
    }

    /** Authoritative account snapshot, independent of the 50-entry discovery catalog.
     * Query published status explicitly: private drafts are not readable by testers.
     * Do not turn a partial/failed fetch into an empty authoritative snapshot.
     */
    suspend fun joinedPublishedApps(uid: String, force: Boolean = true): List<PublishedApp> {
        require(uid == requiredUid()) { "Account changed" }
        // A plan restore must never treat a stale cache as an authoritative
        // server snapshot. The caller throttles repeated foreground refreshes.
        val packages = joined(force).filter { it.selfConfirmed }.map { it.packageName }.distinct()
        val result = publishedByIds(packages, force).filter { it.ownerUid != uid }
        require(uid == requiredUid()) { "Account changed" }
        return result.sortedWith(compareBy<PublishedApp> { it.name.lowercase() }.thenBy { it.packageName })
    }

    suspend fun confirmJoin(app: PublishedApp, group: Boolean, optIn: Boolean, install: Boolean) {
        val uid = requiredUid()
        require(CloudUploadPrefs(account.evidenceContext()).enabledFor(uid)) { "Enable QA Reports to join community tests." }
        require(group && optIn && install) {
            "Complete the Group, Become a Tester and Install steps first."
        }
        require(app.ownerUid != uid) { "You cannot join your own app." }
        val current = db().collection("apps").document(app.packageName).get().await()
        require(current.getString("ownerUid") != uid) { "You cannot join your own app." }
        require(current.getString("status") == "published") {
            "The developer has unpublished this app."
        }
        db().collection("memberships").document(uid + "_" + app.packageName)
            .set(mapOf(
                "userUid" to uid,
                "packageName" to app.packageName,
                "selfConfirmed" to true,
                "joinedAt" to Timestamp.now()
            )).await()
        CloudReadCache.invalidate(uid)
        // The base join works with both old and new rules; name sync is optional.
        if (QaNameSharing(account.evidenceContext()).decision(uid) == true) {
            try { joined(force = true) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { android.util.Log.w("SequmioSync", "QA name sync unavailable") }
        }
    }

    internal suspend fun publishedByOwners(owners: Collection<String>): List<PublishedApp> {
        val uid = requiredUid()
        val result = mutableListOf<PublishedApp>()
        for (chunk in owners.distinct().chunked(10)) {
            val docs = db().collection("apps").whereEqualTo("status", "published")
                .whereIn("ownerUid", chunk).get(Source.SERVER).await().documents
            require(requiredUid() == uid) { "Account changed" }
            result += docs.mapNotNull { fromDocument(it.data.orEmpty()) }
                .filter { it.status == "published" && it.ownerUid in chunk }
        }
        return result.distinctBy { it.packageName }.sortedBy { it.name.lowercase() }
    }

    private fun fromDocument(map: Map<String, Any?>): PublishedApp? {
        fun field(key: String) = map[key] as? String ?: ""
        val id = field("packageName")
        if (id.isBlank()) return null
        return PublishedApp(
            id, field("name"), field("description"), field("ownerUid"), field("ownerName"),
            field("googleGroupUrl"), field("optInUrl"), field("playStoreUrl"),
            field("scenarioJson"), field("status"), field("iconPng"),
            (map["scenarioVersion"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            AppType.fromStored(field("appType"))
        )
    }
}
