package com.paypulse.dpc

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.paypulse.dpc.receiver.PayPulseDeviceAdminReceiver
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * The native bridge exposed to Dart as MethodChannel
 * `com.paypulse.dpc/bridge`.
 *
 * Wraps the hardware-backed keystore, the [DevicePolicyController] and the
 * trusted-clock primitives. It also observes app-internal broadcasts so the
 * Dart layer is re-armed after a reboot or when device-admin removal is
 * attempted.
 */
class DpcPlugin(private val context: Context) : MethodChannel.MethodCallHandler {

    companion object {
        private const val TAG = "PayPulseDpcPlugin"
        const val CHANNEL = "com.paypulse.dpc/bridge"
        const val ACTION_REARM = "com.paypulse.dpc.ACTION_REARM"
        const val ACTION_ADMIN_DISABLED = "com.paypulse.dpc.ACTION_ADMIN_DISABLED"
    }

    private var channel: MethodChannel? = null
    private val keystore = KeystoreBridge()
    private val policyController = DevicePolicyController(context)

    private val internalReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_REARM -> {
                    policyController.enforceProtectionIfActive()
                    channel?.invokeMethod("onRearm", null)
                }
                ACTION_ADMIN_DISABLED -> channel?.invokeMethod("onAdminDisabledAttempt", null)
                else -> return
            }
        }
    }

    fun register(flutterEngine: FlutterEngine) {
        channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).also {
            it.setMethodCallHandler(this)
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_REARM)
            addAction(ACTION_ADMIN_DISABLED)
        }
        ContextCompat.registerReceiver(
            context,
            internalReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        try {
            when (call.method) {
                "generateKeyPair" -> result.success(keystore.generateKeyPair())
                "getPublicKeyPem" -> result.success(keystore.getPublicKeyPem())
                "sign" -> {
                    val data = Base64.decode(call.argument<String>("data"), Base64.DEFAULT)
                    result.success(keystore.sign(data))
                }
                "verify" -> {
                    val pem = call.argument<String>("publicKeyPem").orEmpty()
                    val data = Base64.decode(call.argument<String>("data"), Base64.DEFAULT)
                    val signature = call.argument<String>("signature").orEmpty()
                    result.success(keystore.verify(pem, data, signature))
                }
                "getAttestationChain" -> result.success(keystore.getAttestationChain())
                "isDeviceAdminActive" -> result.success(policyController.isAdminActive())
                "isDeviceOwner" -> result.success(policyController.isDeviceOwner())
                "requestDeviceAdmin" -> {
                    requestDeviceAdmin()
                    result.success(null)
                }
                "lockNow" -> {
                    policyController.lockNow(call.argument<String>("message"))
                    result.success(null)
                }
                "scheduleLockAlarm" -> {
                    val triggerAtMillis = call.argument<Number>("triggerAtMillis")?.toLong()
                        ?: throw IllegalArgumentException("triggerAtMillis is required")
                    policyController.scheduleLockAlarm(triggerAtMillis, call.argument<String>("message"))
                    result.success(null)
                }
                "cancelLockAlarm" -> {
                    policyController.cancelLockAlarm()
                    result.success(null)
                }
                "releaseDeviceOwner" -> {
                    policyController.releaseDeviceOwner()
                    result.success(null)
                }
                "openDialer" -> {
                    val number = call.argument<String>("number").orEmpty()
                    openDialer(number)
                    result.success(null)
                }
                "getElapsedRealtimeMillis" -> result.success(SystemClock.elapsedRealtime())
                "getWallClockMillis" -> result.success(System.currentTimeMillis())
                "getBootCount" -> result.success(bootCount())
                "isAutoTimeEnabled" -> result.success(isAutoTimeEnabled())
                else -> result.notImplemented()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Method ${call.method} failed: ${e.message}")
            result.error("DPC_ERROR", e.message ?: "unknown error", null)
        }
    }

    private fun requestDeviceAdmin() {
        val admin = ComponentName(context, PayPulseDeviceAdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "PayPulse uses device administration to protect this financed device.",
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openDialer(number: String) {
        val intent = Intent(Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:${Uri.encode(number)}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun bootCount(): Int = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    } catch (e: Exception) {
        0
    }

    private fun isAutoTimeEnabled(): Boolean = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 1) == 1
    } catch (e: Exception) {
        true
    }
}
