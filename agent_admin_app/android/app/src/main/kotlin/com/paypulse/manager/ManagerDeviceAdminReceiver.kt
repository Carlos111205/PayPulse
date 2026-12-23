package com.paypulse.manager

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log

/**
 * DeviceAdminReceiver for `com.paypulse.manager` so client devices remain
 * uninstall-protected until their financing contract is paid in full.
 */
class ManagerDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "PayPulseMgrAdmin"
        const val PREFS = "paypulse_manager_protection"
        const val KEY_CLIENT_PROTECTED = "client_protected"

        fun component(context: Context): ComponentName =
            ComponentName(context, ManagerDeviceAdminReceiver::class.java)

        fun applyProtection(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_CLIENT_PROTECTED, true)
                .apply()

            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = component(context)
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                try {
                    dpm.setUninstallBlocked(admin, context.packageName, true)
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                } catch (e: Exception) {
                    Log.w(TAG, "applyProtection failed: ${e.message}")
                }
            }
        }

        fun releaseProtection(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_CLIENT_PROTECTED, false)
                .apply()

            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = component(context)
            if (!dpm.isAdminActive(admin)) return

            if (dpm.isDeviceOwnerApp(context.packageName)) {
                try {
                    dpm.setUninstallBlocked(admin, context.packageName, false)
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                    @Suppress("DEPRECATION")
                    dpm.clearDeviceOwnerApp(context.packageName)
                } catch (e: Exception) {
                    Log.w(TAG, "releaseProtection (DO) failed: ${e.message}")
                }
            } else {
                try {
                    dpm.removeActiveAdmin(admin)
                } catch (e: Exception) {
                    Log.w(TAG, "removeActiveAdmin failed: ${e.message}")
                }
            }
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        applyProtection(context)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        applyProtection(context)
        try {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.w(TAG, "Could not launch MainActivity: ${e.message}")
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "PayPulse device financing protection is active. Uninstallation is blocked until your contract is paid in full."
    }
}
