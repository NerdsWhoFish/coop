package fish.nerdswhofish.coop.child.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import fish.nerdswhofish.coop.child.MainActivity
import fish.nerdswhofish.coop.child.R
import fish.nerdswhofish.coop.child.data.ChildApiException
import fish.nerdswhofish.coop.child.data.ChildFailure
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.KeystoreCredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await

internal object ApprovalNotifications {
    private const val CHANNEL = "channel_approvals"
    private const val NOTICE_ID = 1
    private const val REGISTER_PUSH = "register-android-approval-push"
    private const val DELIVER_NOTICE = "deliver-android-approval"
    internal const val SENT_AT = "sent_at"
    private val mutableRevision = MutableStateFlow(0)
    val revision = mutableRevision.asStateFlow()

    fun configured(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    fun register(context: Context) {
        if (!configured(context) || !KeystoreCredentialStore(context).hasCredentialFile()) return
        val request = OneTimeWorkRequestBuilder<RegisterApprovalPush>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(REGISTER_PUSH, ExistingWorkPolicy.KEEP, request)
    }

    fun clear(context: Context) {
        if (configured(context)) {
            WorkManager.getInstance(context).apply {
                cancelUniqueWork(REGISTER_PUSH)
                cancelUniqueWork(DELIVER_NOTICE)
            }
        }
        context.getSystemService(NotificationManager::class.java).cancel(NOTICE_ID)
    }

    fun prepare(context: Context) {
        if (!configured(context)) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.approval_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    fun receive(context: Context, data: Map<String, String>, sentAt: Long) {
        if (data["kind"] != "request_decided" || !KeystoreCredentialStore(context).hasCredentialFile()) return
        val verification = OneTimeWorkRequestBuilder<DeliverApprovalNotice>()
            .setInputData(workDataOf(SENT_AT to sentAt))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(DELIVER_NOTICE, ExistingWorkPolicy.REPLACE, verification)
    }

    fun postNotice(context: Context) {
        if (!KeystoreCredentialStore(context).hasCredentialFile()) return
        refreshRequests()
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        prepare(context)
        val launch = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, NOTICE_ID, launch, PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.approval_notice)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.approval_changed))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(NOTICE_ID, notice)
    }

    fun refreshRequests() {
        mutableRevision.update { it + 1 }
    }
}

class ApprovalMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        ApprovalNotifications.register(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        ApprovalNotifications.receive(applicationContext, message.data, message.sentTime)
    }

    override fun onDeletedMessages() {
        ApprovalNotifications.refreshRequests()
    }
}

class DeliverApprovalNotice(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        val channel = "approval_verification"
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                channel,
                context.getString(R.string.approval_verification),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.approval_notice)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.approval_verification))
            .setOngoing(true)
            .build()
        return ForegroundInfo(2, notification)
    }

    override suspend fun doWork(): Result {
        val sentAt = inputData.getLong(ApprovalNotifications.SENT_AT, 0)
        if (System.currentTimeMillis() - sentAt > 300_000) return Result.success()
        val repository = ChildRepository.forApplication(applicationContext)
        return try {
            if (!repository.matchesPairingAt(sentAt)) return Result.success()
            val active = if (repository.session.value == null) repository.restore() != null else {
                repository.refreshProfile()
                true
            }
            if (active && repository.matchesPairingAt(sentAt)) ApprovalNotifications.postNotice(applicationContext)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: ChildApiException) {
            if (error.kind == ChildFailure.CONNECTION && runAttemptCount < 2) Result.retry() else Result.success()
        }
    }
}

class RegisterApprovalPush(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!ApprovalNotifications.configured(applicationContext)) return Result.success()
        val repository = ChildRepository.forApplication(applicationContext)
        return try {
            if (repository.restore() != null) {
                val token = FirebaseMessaging.getInstance().token.await()
                repository.registerAndroidPush(token)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: ChildApiException) {
            when (error.kind) {
                ChildFailure.INVALID_SESSION, ChildFailure.NOT_FOUND, ChildFailure.FORBIDDEN -> Result.success()
                else -> retryWithinLimit()
            }
        } catch (_: Exception) {
            retryWithinLimit()
        }
    }

    private fun retryWithinLimit(): Result = if (runAttemptCount < 3) Result.retry() else Result.failure()
}
