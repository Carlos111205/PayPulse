package com.paypulse.dpc.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.paypulse.dpc.DevicePolicyController
import com.paypulse.dpc.MainActivity

/**
 * Primary [DeviceAdminReceiver] for Device Owner provisioning and PayPulse
 * DPC lifecycle events (uninstall blocking, kiosk lock task callbacks, and
 * admin revocation tamper alerts).
 */
class MyDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "MyDeviceAdminReceiver"
        const val ACTION_ADMIN_DISABLED = "com.paypulse.dpc.ACTION_ADMIN_DISABLED"
        const val ACTION_ADMIN_ENABLED = "com.paypulse.dpc.ACTION_ADMIN_ENABLED"
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device admin enabled — applying DPC policies")
        val controller = DevicePolicyController(context)
        controller.setContractCompleted(false)
        controller.applyPolicies()
        notifyApp(context, ACTION_ADMIN_ENABLED)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device provisioning complete — applying uninstall block & policies")
        val controller = DevicePolicyController(context)
        controller.setContractCompleted(false)
        controller.applyPolicies()
        notifyApp(context, ACTION_ADMIN_ENABLED)
        try {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.w(TAG, "Could not launch MainActivity after provisioning: ${e.message}")
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Log.w(TAG, "Device admin disabled")
        notifyApp(context, ACTION_ADMIN_DISABLED)
        super.onDisabled(context, intent)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        notifyApp(context, ACTION_ADMIN_DISABLED)
        return "PayPulse device financing protection is active. Uninstallation is blocked " +
            "until your financing contract is paid in full."
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Log.i(TAG, "Entered Kiosk Lock Task mode for $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        Log.i(TAG, "Exiting Kiosk Lock Task mode")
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
