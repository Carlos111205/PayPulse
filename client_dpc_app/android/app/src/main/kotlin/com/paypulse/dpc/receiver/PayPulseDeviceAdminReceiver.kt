package com.paypulse.dpc.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.paypulse.dpc.DevicePolicyController

/**
 * Device administrator component for the PayPulse DPC.
 *
 * The OS shows the string returned by [onDisableRequested] as a confirmation
 * prompt whenever the user attempts to revoke device admin. Enabling or
 * disabling the admin is re-broadcast app-internally so the Dart layer can
 * react (re-arm enforcement / raise an ADMIN_REMOVED_ATTEMPT event).
 */
class PayPulseDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "PayPulseAdmin"
        const val ACTION_ADMIN_DISABLED = "com.paypulse.dpc.ACTION_ADMIN_DISABLED"
        const val ACTION_ADMIN_ENABLED = "com.paypulse.dpc.ACTION_ADMIN_ENABLED"
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device admin enabled — applying policy set")
        val controller = DevicePolicyController(context)
        controller.setContractCompleted(false)
        controller.applyPolicies()
        notifyApp(context, ACTION_ADMIN_ENABLED)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device provisioning complete — applying policy set")
        val controller = DevicePolicyController(context)
        controller.setContractCompleted(false)
        controller.applyPolicies()
        notifyApp(context, ACTION_ADMIN_ENABLED)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.w(TAG, "Device admin disabled")
        notifyApp(context, ACTION_ADMIN_DISABLED)
        super.onDisabled(context, intent)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        notifyApp(context, ACTION_ADMIN_DISABLED)
        return "Removing PayPulse protection may lock this device or report the attempt to " +
            "PayPulse. Continue only if you are authorised to do so."
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        Log.i(TAG, "Exiting lock-task mode")
        super.onLockTaskModeExiting(context, intent)
    }

    private fun notifyApp(context: Context, action: String) {
        try {
            context.sendBroadcast(Intent(action).setPackage(context.packageName))
        } catch (e: Exception) {
            Log.w(TAG, "Broadcast $action failed: ${e.message}")
        }
    }
}
