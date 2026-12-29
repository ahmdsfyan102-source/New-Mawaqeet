package com.example.platform

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * Optional Device Administrator receiver used exclusively for immediate screen locking
 * via [DevicePolicyManager.lockNow] when the user explicitly enables it for Sakinah.
 *
 * Play-policy & reliability notes:
 * - Declares only `<force-lock />` in `@xml/device_admin_policies`.
 * - Does NOT prevent uninstalling the app or block Android Settings.
 * - Does NOT act as Device Owner or kiosk lock.
 * - Activation intent MUST NOT set `FLAG_ACTIVITY_NEW_TASK` when launched from an Activity,
 *   because AOSP `DeviceAdminAdd` (especially Android 10/11 & OPPO ColorOS) closes immediately
 *   when launched out-of-task without a calling activity result context.
 */
class SakinahDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device Admin enabled by user for ${componentName(context).flattenToString()}")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "Device Admin disabled by user for ${componentName(context).flattenToString()}")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        Log.i(TAG, "Device Admin disable requested by user")
        return "سيتم إيقاف خيار قفل الشاشة الفوري داخل جلسات سكينة فقط."
    }

    companion object {
        private const val TAG = "SakinahDeviceAdmin"
        const val EXPLANATION_AR =
            "تُستخدم صلاحية مسؤول الجهاز فقط لقفل الشاشة فوراً عند تفعيل هذا الخيار في جلسات سكينة. لا تمنع هذه الصلاحية إلغاء تثبيت التطبيق أو تعديل إعدادات النظام."

        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, SakinahDeviceAdminReceiver::class.java)

        fun isActive(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: run {
                    Log.e(TAG, "DevicePolicyManager unavailable on this device")
                    return false
                }
            return try {
                dpm.isAdminActive(componentName(context))
            } catch (e: Exception) {
                Log.e(TAG, "Failed checking isAdminActive()", e)
                false
            }
        }

        /**
         * Builds the Android system Device Admin confirmation intent.
         * Never attaches `FLAG_ACTIVITY_NEW_TASK` when [forActivityResult] is true
         * or when [context] resolves to an [Activity].
         */
        fun buildActivationIntent(
            context: Context,
            forActivityResult: Boolean = false
        ): Intent {
            val hasActivityContext = context.findActivity() != null
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, EXPLANATION_AR)
                if (!forActivityResult && !hasActivityContext) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        /** Opens system Device Admin / Security settings as a transparent fallback or deactivation path. */
        fun buildSecuritySettingsIntent(context: Context): Intent {
            val hasActivityContext = context.findActivity() != null
            return Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                if (!hasActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        fun canResolveIntent(context: Context, intent: Intent): Boolean {
            return try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.resolveActivity(
                        intent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }
                info != null
            } catch (e: Exception) {
                Log.e(TAG, "Failed resolving Device Admin intent action=${intent.action}", e)
                false
            }
        }

        /**
         * Removes MAWAQEET's own Device Admin status cleanly when the user requests deactivation.
         * Returns true if the admin is no longer active afterwards.
         */
        fun deactivate(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: run {
                    Log.e(TAG, "Cannot deactivate Device Admin: DevicePolicyManager is null")
                    return false
                }
            val component = componentName(context)
            return try {
                if (dpm.isAdminActive(component)) {
                    dpm.removeActiveAdmin(component)
                    Log.i(TAG, "Requested removeActiveAdmin for ${component.flattenToString()}")
                }
                !dpm.isAdminActive(component)
            } catch (e: Exception) {
                Log.e(TAG, "Failed removing active Device Admin", e)
                false
            }
        }

        /**
         * Launches the Device Admin confirmation screen safely from a non-launcher Context
         * (keeping the caller Activity task whenever available).
         */
        fun launchActivation(context: Context): Result<Unit> {
            SystemIntentGuard.suppressNextRelock()
            val activity = context.findActivity()
            val intent = buildActivationIntent(activity ?: context, forActivityResult = false)
            if (!canResolveIntent(context, intent)) {
                Log.e(TAG, "No activity resolved for ACTION_ADD_DEVICE_ADMIN; attempting Security settings fallback")
                return launchSecuritySettingsFallback(activity ?: context)
            }
            return try {
                Log.i(
                    TAG,
                    "Launching ACTION_ADD_DEVICE_ADMIN component=${componentName(context).flattenToString()} " +
                        "hasActivity=${activity != null} flags=0x${intent.flags.toString(16)}"
                )
                (activity ?: context).startActivity(intent)
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Failed launching ACTION_ADD_DEVICE_ADMIN", e)
                Result.failure(e)
            }
        }

        fun launchSecuritySettingsFallback(context: Context): Result<Unit> {
            SystemIntentGuard.suppressNextRelock()
            val activity = context.findActivity()
            val fallback = buildSecuritySettingsIntent(activity ?: context)
            return try {
                (activity ?: context).startActivity(fallback)
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Failed launching ACTION_SECURITY_SETTINGS fallback", e)
                Result.failure(e)
            }
        }

        fun tryLockScreenNow(context: Context): Boolean {
            if (!isActive(context)) {
                Log.w(TAG, "tryLockScreenNow skipped: Device Admin is not active")
                return false
            }
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: run {
                    Log.e(TAG, "tryLockScreenNow failed: DevicePolicyManager unavailable")
                    return false
                }
            return try {
                dpm.lockNow()
                true
            } catch (e: Exception) {
                Log.e(TAG, "dpm.lockNow() failed", e)
                false
            }
        }
    }
}
