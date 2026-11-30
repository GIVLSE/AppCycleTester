package com.sequmio.givlse

import android.Manifest
import android.app.Application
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
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sequmio.givlse.account.SequmioAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/** The default Firebase app is used only for FCM; existing named Auth/Firestore stay unchanged. */
class SequmioSupportApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SupportPush.initMessaging(this)
    }
}

internal object SupportPush {
    private const val CHANNEL = "sequmio_support"
    private const val PREFS = "sequmio_support_push"
    private const val AUTH_APP = "SequmioCloud"
    private fun options(): FirebaseOptions? {
        if (BuildConfig.FIREBASE_APP_ID.isBlank() || BuildConfig.FIREBASE_API_KEY.isBlank() ||
            BuildConfig.FIREBASE_PROJECT_ID.isBlank()) return null
        val sender = BuildConfig.FIREBASE_APP_ID.split(':').getOrNull(1)?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            ?: return null
        return FirebaseOptions.Builder().setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY).setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
            .setGcmSenderId(sender).build()
    }
    fun initMessaging(context: Context) {
        val opts = options() ?: return
        synchronized(com.sequmio.givlse.data.QaLocalAccount) {
            if (FirebaseApp.getApps(context).none { it.name == FirebaseApp.DEFAULT_APP_NAME })
                FirebaseApp.initializeApp(context, opts)
        }
    }
    private fun authUid(context: Context): String? {
        val opts = options() ?: return null
        val app = synchronized(com.sequmio.givlse.data.QaLocalAccount) {
            FirebaseApp.getApps(context).firstOrNull { it.name == AUTH_APP }
                ?: FirebaseApp.initializeApp(context, opts, AUTH_APP)
        }
        return FirebaseAuth.getInstance(app).currentUser?.uid
    }
    private fun tokenId(token: String) = MessageDigest.getInstance("SHA-256")
        .digest(token.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }

    suspend fun isAdmin(account: SequmioAccount): Boolean {
        val uid = account.profile?.uid ?: return false
        return try {
            account.cloudStore()?.collection("supportConfig")?.document("admin")?.get(Source.SERVER)?.await()
                ?.getString("uid") == uid
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
    }
    suspend fun registerIfAdmin(context: Context, account: SequmioAccount) {
        val uid = account.profile?.uid ?: return
        if (!isAdmin(account)) return
        val db = account.cloudStore() ?: return
        try {
            initMessaging(context)
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = true
            val token = messaging.token.await()
            if (account.profile?.uid != uid || authUid(context) != uid || account.busy) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val id = tokenId(token)
            val devices = db.collection("supportConfig").document("admin").collection("devices")
            val previous = prefs.getString("tokenId", null)
            if (previous != null && previous != id) devices.document(previous).delete().await()
            devices.document(id).set(mapOf("uid" to uid, "token" to token,
                "updatedAt" to FieldValue.serverTimestamp())).await()
            if (account.profile?.uid != uid || authUid(context) != uid || account.busy) {
                runCatching { devices.document(id).delete().await() }
                return
            }
            prefs.edit().putString("uid", uid).putString("tokenId", id).apply()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { android.util.Log.w("SequmioSupport", "Push registration unavailable") }
    }
    suspend fun unregister(context: Context, account: SequmioAccount) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString("tokenId", null)
        // Disable local delivery immediately, even when backend cleanup is offline.
        prefs.edit().clear().commit()
        if (id != null) {
            try {
                account.cloudStore()?.collection("supportConfig")?.document("admin")?.collection("devices")
                    ?.document(id)?.let { kotlinx.coroutines.withTimeoutOrNull(3000L) { it.delete().await() } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
        // Data-only messages are also checked against the live authenticated UID on receipt.
        runCatching { FirebaseMessaging.getInstance().isAutoInitEnabled = false }
        NotificationManagerCompat.from(context).cancel(8153)
    }
    fun registered(context: Context, uid: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("uid", null) == uid

    fun show(context: Context, recipient: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (recipient.isBlank() || prefs.getString("uid", null) != recipient || authUid(context) != recipient) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Support messages", NotificationManager.IMPORTANCE_HIGH))
        val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_SUPPORT)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 8153, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Sequmio Support")
            .setContentText("New support message. Open the app to reply.")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(pending).build()
        notifications.notify(8153, notification)
    }
}

class SupportMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["kind"] == "support") SupportPush.show(this, message.data["recipientUid"].orEmpty())
    }
}
