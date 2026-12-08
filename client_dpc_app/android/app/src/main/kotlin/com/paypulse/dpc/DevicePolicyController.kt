package com.paypulse.dpc

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log
import com.paypulse.dpc.receiver.LockAlarmReceiver
import com.paypulse.dpc.receiver.PayPulseDeviceAdminReceiver

/**
 * Applies the DPC's enforcement policies through [DevicePolicyManager] and
 * manages exact-alarm offline deadline persistence across reboots.
 *
 * Some calls (uninstall-blocking, user restrictions, lock-screen message,
 * clearDeviceOwnerApp) require the app to be device owner / profile owner;
 * they are best-effort and fail gracefully so the baseline still runs on a
 * plain managed device.
 */
class DevicePolicyController(private val context: Context) {

    companion object {
        private const val TAG = "PayPulsePolicy"
        private const val PREFS = "paypulse_dpc_alarm"
        private const val KEY_DEADLINE_MILLIS = "deadline_millis"
        private const val KEY_LOCK_MESSAGE = "lock_message"
        private const val ALARM_REQUEST_CODE = 4201
    }

    private val devicePolicyManager: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val admin: ComponentName
        get() = ComponentName(context, PayPulseDeviceAdminReceiver::class.java)

    fun isAdminActive(): Boolean = devicePolicyManager.isAdminActive(admin)

    fun isDeviceOwner(): Boolean = devicePolicyManager.isDeviceOwnerApp(context.packageName)

    /** Apply the baseline policy set. No-op unless the app is an active admin. */
    fun applyPolicies() {
        if (!isAdminActive()) {
            Log.i(TAG, "Device admin not active; skipping policy application")
            return
        }
        try {
            devicePolicyManager.setUninstallBlocked(admin, context.packageName, true)
        } catch (e: Exception) {
            Log.w(TAG, "setUninstallBlocked unavailable: ${e.message}")
        }
        addUserRestriction(UserManager.DISALLOW_FACTORY_RESET)
        addUserRestriction(UserManager.DISALLOW_SAFE_BOOT)
        addUserRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES)
    }

    /** Lock the screen immediately, optionally updating the lock-screen message. */
    fun lockNow(message: String?) {
        if (!message.isNullOrBlank()) {
            setLockMessage(message)
        }
        if (!isAdminActive()) {
            Log.w(TAG, "lockNow requested but device admin is not active")
            return
        }
        try {
            devicePolicyManager.lockNow()
        } catch (e: Exception) {
            Log.w(TAG, "lockNow failed: ${e.message}")
        }
    }

    /** Update the device-owner lock-screen message (best effort). */
    fun setLockMessage(message: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        try {
            devicePolicyManager.setDeviceOwnerLockScreenInfo(admin, message)
        } catch (e: Exception) {
            Log.w(TAG, "setDeviceOwnerLockScreenInfo failed: ${e.message}")
        }
    }

    /**
     * Persist and arm an exact alarm for the lease lock deadline so offline
     * enforcement fires even if the app process is killed.
     */
    fun scheduleLockAlarm(triggerAtMillis: Long, message: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_DEADLINE_MILLIS, triggerAtMillis)
            .putString(KEY_LOCK_MESSAGE, message)
            .apply()

        val intent = Intent(context, LockAlarmReceiver::class.java).apply {
            action = LockAlarmReceiver.ACTION_LOCK_ALARM
            putExtra(LockAlarmReceiver.EXTRA_MESSAGE, message)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed scheduling lock alarm: ${e.message}")
        }
    }

    /** Cancel any armed lock deadline alarm and clear persisted alarm state. */
    fun cancelLockAlarm() {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        val intent = Intent(context, LockAlarmReceiver::class.java).apply {
            action = LockAlarmReceiver.ACTION_LOCK_ALARM
        }
        val pending = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    /** Re-arm the persisted lock deadline after reboot or package update. */
    fun rearmPersistedLockAlarm() {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_DEADLINE_MILLIS)) return
        val deadline = prefs.getLong(KEY_DEADLINE_MILLIS, 0L)
        val message = prefs.getString(KEY_LOCK_MESSAGE, null)
        if (deadline <= 0L) return
        if (System.currentTimeMillis() >= deadline) {
            lockNow(message)
        } else {
            scheduleLockAlarm(deadline, message)
        }
    }

    /**
     * Permanently release the device on contract settlement (`PERMANENT_RELEASE`).
     * Clears restrictions, unblocks uninstall, and releases Device Owner if held.
     */
    fun releaseDeviceOwner() {
        cancelLockAlarm()
        if (!isAdminActive()) return
        clearUserRestriction(UserManager.DISALLOW_FACTORY_RESET)
        clearUserRestriction(UserManager.DISALLOW_SAFE_BOOT)
        clearUserRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES)
        try {
            devicePolicyManager.setUninstallBlocked(admin, context.packageName, false)
        } catch (e: Exception) {
            Log.w(TAG, "setUninstallBlocked(false) failed: ${e.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                devicePolicyManager.setDeviceOwnerLockScreenInfo(admin, null)
            } catch (e: Exception) {
                Log.w(TAG, "Clearing lock-screen info failed: ${e.message}")
            }
        }
        if (isDeviceOwner()) {
            try {
                @Suppress("DEPRECATION")
                devicePolicyManager.clearDeviceOwnerApp(context.packageName)
                Log.i(TAG, "Device owner permanently released")
            } catch (e: Exception) {
                Log.w(TAG, "clearDeviceOwnerApp failed: ${e.message}")
            }
        }
    }

    private fun addUserRestriction(restriction: String) {
        try {
            devicePolicyManager.addUserRestriction(admin, restriction)
        } catch (e: Exception) {
            Log.w(TAG, "addUserRestriction($restriction) failed: ${e.message}")
        }
    }

    private fun clearUserRestriction(restriction: String) {
        try {
            devicePolicyManager.clearUserRestriction(admin, restriction)
        } catch (e: Exception) {
            Log.w(TAG, "clearUserRestriction($restriction) failed: ${e.message}")
        }
    }
}
