package com.paypulse.dpc.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.paypulse.dpc.DevicePolicyController
import com.paypulse.dpc.DpcPlugin
import com.paypulse.dpc.MainActivity

/**
 * Triggered by an exact [AlarmManager] alarm when an offline policy-lease
 * deadline (`lock_at` / `grace_until`) is reached.
 */
class LockAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PayPulseLockAlarm"
        const val ACTION_LOCK_ALARM = "com.paypulse.dpc.ACTION_LOCK_ALARM"
        const val EXTRA_MESSAGE = "message"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.getStringExtra(EXTRA_MESSAGE)
            ?: "PayPulse: this device payment is overdue."
        Log.w(TAG, "Exact lock alarm fired — engaging device lock")
        val controller = DevicePolicyController(context)
        controller.applyPolicies()
        controller.lockNow(message)
        context.sendBroadcast(Intent(DpcPlugin.ACTION_REARM).setPackage(context.packageName))
        try {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.w(TAG, "Could not foreground MainActivity on lock alarm: ${e.message}")
        }
    }
}
