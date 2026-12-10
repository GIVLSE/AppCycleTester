package com.sequmio.givlse

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.sequmio.givlse.account.SequmioAccount
import com.sequmio.givlse.data.QaLocalAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit

/** Local notifications on Spark: no FCM credentials, function or device token needed. */
internal object SupportPush {
    private const val CHANNEL = "sequmio_support"
    private const val PREFS = "sequmio_support_local"
    private const val WORK = "sequmio_support_poll"
    private const val ID = 8153
    private val lock = Any()

    suspend fun isAdmin(account: SequmioAccount): Boolean {
        val uid = account.profile?.uid ?: return false
        return try {
            account.cloudStore()?.collection("supportConfig")?.document("admin")?.get(Source.SERVER)?.await()
                ?.getString("uid") == uid
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    fun query(db: FirebaseFirestore): Query =
        db.collection("supportThreads").orderBy("updatedAt", Query.Direction.DESCENDING).limit(100)

    suspend fun registerIfAdmin(context: Context, account: SequmioAccount) {
        val uid = account.profile?.uid ?: return
        if (!isAdmin(account) || QaLocalAccount.uid(context) != uid) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(lock) {
            prefs.edit().putString("uid", uid).commit()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SupportPollWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build())
        }
    }
    fun registered(context: Context, uid: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("uid", null) == uid

    fun unregister(context: Context, account: SequmioAccount) {
        synchronized(lock) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("uid").commit()
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK)
            NotificationManagerCompat.from(context).cancel(ID)
        }
    }

    /** Only server-confirmed latest user messages; deduplicate worker and live listener. */
    fun inspect(context: Context, uid: String, snapshot: QuerySnapshot) {
        if (snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()) return
        synchronized(lock) {
            if (!registered(context, uid) || QaLocalAccount.uid(context) != uid) return
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                    Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, AppLanguage.activityContext(context).getString(R.string.final_support_channel), NotificationManager.IMPORTANCE_HIGH))
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val unseen = snapshot.documents.mapNotNull { doc ->
                if (doc.getBoolean("lastFromSupport") != false) return@mapNotNull null
                val messageId = doc.getString("lastMessageId") ?: return@mapNotNull null
                val key = "seen:" + uid + ":" + doc.id
                if (prefs.getString(key, null) == messageId) null else key to messageId
            }
            if (unseen.isEmpty()) return
            val open = PendingIntent.getActivity(context, ID,
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_SUPPORT)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(ID, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(AppLanguage.activityContext(context).getString(R.string.extra_support_name))
                .setContentText(AppLanguage.activityContext(context).getString(R.string.final_new_support_message))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true).setContentIntent(open).build())
            val edit = prefs.edit()
            unseen.forEach { (key, id) -> edit.putString(key, id) }
            edit.apply()
        }
    }
}

class SupportPollWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val uid = QaLocalAccount.uid(applicationContext) ?: return Result.success()
        if (!SupportPush.registered(applicationContext, uid)) return Result.success()
        val app = QaLocalAccount.app(applicationContext) ?: return Result.success()
        val db = FirebaseFirestore.getInstance(app)
        return try {
            withTimeout(30_000L) {
                val config = db.collection("supportConfig").document("admin").get(Source.SERVER).await()
                if (config.getString("uid") == uid) {
                    val snap = SupportPush.query(db).get(Source.SERVER).await()
                    SupportPush.inspect(applicationContext, uid, snap)
                }
            }
            Result.success()
        } catch (e: TimeoutCancellationException) { Result.retry() }
        catch (e: CancellationException) { throw e }
        catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                e.code == FirebaseFirestoreException.Code.UNAUTHENTICATED) Result.success() else Result.retry()
        } catch (_: Exception) { Result.retry() }
    }
}
