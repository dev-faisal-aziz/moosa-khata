package com.owesistudio.moosakhata

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.work.*
import java.io.File
import java.util.concurrent.TimeUnit

fun biometricAvailable(context: Context): Boolean =
    BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
        BiometricManager.BIOMETRIC_SUCCESS

fun promptBiometric(activity: FragmentActivity, onOk: () -> Unit, onFail: (String) -> Unit,
                    title: String = Lang.t("Open Moosa Khata"),
                    subtitle: String = Lang.t("Confirm with fingerprint or phone PIN")) {
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(code: Int, msg: CharSequence) = onFail(msg.toString())
        })
    prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        .build())
}

/** Rozana encrypted auto-backup phone ke andar (auto sync se alag). */
class AutoBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        return try {
            val store = Store(applicationContext)
            val key = SecretStore(applicationContext).get("workspaceKey") ?: return Result.success()
            val ws = store.meta("workspaceId") ?: return Result.success()
            if (store.meta("autoBackup") == "0") return Result.success()
            val bytes = Backup.export(store, key, ws)
            File(applicationContext.filesDir, "auto-backup.mkbackup").writeBytes(bytes)
            store.setMeta("lastAutoBackup", System.currentTimeMillis().toString())
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
}

fun scheduleAutoBackup(context: Context) {
    val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        "moosa-auto-backup", ExistingPeriodicWorkPolicy.KEEP, req)
}
