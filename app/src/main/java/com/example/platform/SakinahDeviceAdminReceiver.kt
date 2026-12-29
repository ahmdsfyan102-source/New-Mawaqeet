package com.example.platform

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Optional Device Administrator receiver used exclusively for immediate screen locking
 * via [DevicePolicyManager.lockNow] when the user explicitly enables it for Sakinah.
 *
 * Play-policy & honesty notes:
 * - Declares only `<force-lock />`.
 * - Does NOT prevent uninstalling the app or block Android Settings.
 * - Does NOT act as Device Owner or kiosk lock.
 */
class SakinahDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Sakinah Device Admin enabled by user")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "Sakinah Device Admin disabled by user")
    }

    companion object {
        private const val TAG = "SakinahDeviceAdmin"

        fun componentName(context: Context): ComponentName =
            ComponentName(context, SakinahDeviceAdminReceiver::class.java)

        fun isActive(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            return runCatching { dpm.isAdminActive(componentName(context)) }.getOrDefault(false)
        }

        fun buildActivationIntent(context: Context): Intent =
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "تُستخدم صلاحية مسؤول الجهاز فقط لقفل الشاشة فوراً عند تفعيل هذا الخيار في جلسات سكينة. لا تمنع هذه الصلاحية إلغاء تثبيت التطبيق أو تعديل إعدادات النظام."
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        fun tryLockScreenNow(context: Context): Boolean {
            if (!isActive(context)) return false
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            return runCatching {
                dpm.lockNow()
                true
            }.getOrDefault(false)
        }
    }
}
