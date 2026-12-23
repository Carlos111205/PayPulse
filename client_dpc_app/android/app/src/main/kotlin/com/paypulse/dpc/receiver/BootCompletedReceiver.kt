package com.paypulse.dpc.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.paypulse.dpc.DevicePolicyController
import com.paypulse.dpc.MainActivity

/**
 * Re-arms enforcement after a reboot or app update.
 *
 * Sends an app-internal `ACTION_REARM` broadcast (observed by [DpcPlugin], which
 * re-applies policy and signals Dart) and best-effort brings the DPC to the
 * foreground so the Dart layer can re-evaluate the cached lease. Background
 * activity launches are restricted on modern Android, so the broadcast is the
 * primary re-arm path.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PayPulseBoot"
        const val ACTION_REARM = "com.paypulse.dpc.ACTION_REARM"
    }

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "Received ${intent.action} — re-arming enforcement")
        val policyController = DevicePolicyController(context)
        policyController.enforceProtectionIfActive()
        policyController.rearmPersistedLockAlarm()
        context.sendBroadcast(Intent(ACTION_REARM).setPackage(context.packageName))
        try {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.w(TAG, "Could not auto-launch DPC: ${e.message}")
        }
    }
}
