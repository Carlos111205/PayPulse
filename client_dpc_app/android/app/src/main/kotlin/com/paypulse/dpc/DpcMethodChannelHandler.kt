package com.paypulse.dpc

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * Native bridge implementing `com.paypulse.dpc/device_control` for the PAYG
 * DPC lifecycle: uninstall blocking, factory-reset restriction, persistent Kiosk
 * Lock Task mode, encrypted offline timestamp verification, and Device Owner release.
 */
class DpcMethodChannelHandler(
    private val context: Context,
    private val activityProvider: () -> Activity?,
) : MethodChannel.MethodCallHandler {

    companion object {
        const val CHANNEL = "com.paypulse.dpc/device_control"
    }

    private var channel: MethodChannel? = null
    private val policyController = DevicePolicyController(context)
    private val timestampStore = EncryptedTimestampStore(context)

    fun register(flutterEngine: FlutterEngine) {
        channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).also {
            it.setMethodCallHandler(this)
        }
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        try {
            when (call.method) {
                "enforceActivePolicies" -> {
                    policyController.applyPolicies()
                    result.success(policyController.isAdminActive() || policyController.isDeviceOwner())
                }
                "requestDeviceAdmin" -> {
                    if (!policyController.isAdminActive()) {
                        val intent = Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, policyController.admin)
                            putExtra(
                                android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "PayPulse protects this financed smartphone and keeps uninstall blocked until payments are completed.",
                            )
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    result.success(policyController.isAdminActive())
                }
                "setUninstallBlocked" -> {
                    val blocked = call.argument<Boolean>("blocked") ?: true
                    result.success(policyController.setUninstallBlocked(blocked))
                }
                "startKioskLock" -> {
                    val message = call.argument<String>("message")
                    result.success(policyController.startKioskLock(activityProvider(), message))
                }
                "stopKioskLock" -> {
                    result.success(policyController.stopKioskLock(activityProvider()))
                }
                "lockNow" -> {
                    policyController.lockNow(call.argument<String>("message"))
                    result.success(true)
                }
                "completeContractAndRelease" -> {
                    policyController.releaseDeviceOwner(activityProvider())
                    result.success(true)
                }
                "getHardwareDeviceId" -> {
                    result.success(resolveHardwareDeviceId())
                }
                "syncEncryptedTimestamp" -> {
                    val serverEpochMillis = call.argument<Number>("serverEpochMillis")?.toLong()
                        ?: throw IllegalArgumentException("serverEpochMillis is required")
                    val nextDueEpochMillis = call.argument<Number>("nextDueEpochMillis")?.toLong()
                    result.success(timestampStore.sync(serverEpochMillis, nextDueEpochMillis))
                }
                "getEncryptedTimestamp" -> {
                    result.success(timestampStore.getState())
                }
                "getPolicyStatus" -> {
                    result.success(
                        mapOf(
                            "isDeviceAdmin" to policyController.isAdminActive(),
                            "isDeviceOwner" to policyController.isDeviceOwner(),
                            "isInLockTaskMode" to policyController.isInLockTaskMode(),
                            "isUninstallBlocked" to policyController.isUninstallBlocked(),
                        ),
                    )
                }
                "openEmergencyDialer" -> {
                    val number = call.argument<String>("number") ?: "+263774664666"
                    openDialer(number)
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        } catch (e: Exception) {
            result.error("dpc_control_error", e.message, null)
        }
    }

    @SuppressLint("HardwareIds")
    private fun resolveHardwareDeviceId(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && policyController.isDeviceOwner()) {
            try {
                val serial = Build.getSerial()
                if (!serial.isNullOrBlank() && !serial.equals(Build.UNKNOWN, ignoreCase = true)) {
                    return serial
                }
            } catch (_: SecurityException) {
                // Fall back to ANDROID_ID when hardware serial is restricted.
            }
        }
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        if (!androidId.isNullOrBlank()) {
            return androidId
        }
        return "UNKNOWN-DEVICE"
    }

    private fun openDialer(rawNumber: String) {
        val number = rawNumber.trim().ifEmpty { "+263774664666" }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
