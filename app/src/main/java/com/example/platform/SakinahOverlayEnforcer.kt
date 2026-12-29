package com.example.platform

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.domain.format.FormatUtils

/**
 * Full-screen system overlay enforcer (`TYPE_APPLICATION_OVERLAY`) used ONLY when the user
 * has explicitly granted the Overlay permission (`SYSTEM_ALERT_WINDOW`).
 *
 * Why this matters:
 * - Split-screen, freeform pop-up windows, and Picture-in-Picture overlays can keep a blocked
 *   app visible alongside SakinahBlockActivity.
 * - A full-screen `TYPE_APPLICATION_OVERLAY` window covers multi-window panes cleanly while
 *   still providing direct access to Emergency Calling (`ACTION_DIAL`) and returning to MAWAQEET.
 */
object SakinahOverlayEnforcer {

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var overlayView: View? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var isShowing: Boolean = false

    fun show(context: Context, decision: SakinahBlockDecision) {
        if (!runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)) return
        val ctx = context.applicationContext
        appContext = ctx
        mainHandler.post {
            runCatching {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
                if (isShowing && overlayView != null) {
                    updateText(overlayView!!, decision)
                    return@post
                }

                val view = buildOverlayView(ctx, decision)
                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                }

                wm.addView(view, params)
                overlayView = view
                isShowing = true
            }
        }
    }

    fun dismiss() {
        mainHandler.post {
            val view = overlayView ?: return@post
            val ctx = appContext
            if (ctx != null) {
                runCatching {
                    val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.removeView(view)
                }
            }
            overlayView = null
            isShowing = false
        }
    }

    fun currentlyVisible(): Boolean = isShowing

    private fun buildOverlayView(context: Context, decision: SakinahBlockDecision): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            // Opaque background prevents the underlying Activity from appearing as a second layer.
            setBackgroundColor(Color.parseColor("#FF101F1C"))
            setPadding(dp(context, 24), dp(context, 48), dp(context, 24), dp(context, 48))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 24), dp(context, 28), dp(context, 24), dp(context, 24))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF182C28"))
                cornerRadius = dp(context, 20).toFloat()
                setStroke(dp(context, 1), Color.parseColor("#99D4AF37"))
            }
        }

        val titleView = TextView(context).apply {
            tag = "title"
            text = decision.title.ifBlank { "وضع سكينة نشط" }
            setTextColor(Color.parseColor("#FFF5EAD6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val msgView = TextView(context).apply {
            tag = "message"
            text = buildMessageText(decision)
            setTextColor(Color.parseColor("#FFC7D5D1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 10), 0, dp(context, 12))
        }
        val countdownView = TextView(context).apply {
            tag = "countdown"
            text = decision.endEpochMillis?.let {
                "الوقت المتبقي: ${FormatUtils.formatCountdown((it - System.currentTimeMillis()).coerceAtLeast(0L))}"
            } ?: "جلسة مفتوحة المدة"
            setTextColor(Color.parseColor("#FFE8CA69"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(context, 18))
        }

        val openAppBtn = Button(context).apply {
            text = if (decision.fullPhone) "فتح شاشة سكينة" else "العودة إلى الرئيسية"
            minHeight = dp(context, 48)
            setBackgroundColor(Color.parseColor("#FFD4AF37"))
            setTextColor(Color.parseColor("#FF101F1C"))
            setOnClickListener {
                if (decision.fullPhone) {
                    val intent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
                    }
                    runCatching { context.startActivity(intent) }
                } else {
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    runCatching { context.startActivity(home) }
                }
                dismiss()
            }
        }

        val dialerBtn = Button(context).apply {
            text = "الهاتف / مكالمات الطوارئ"
            minHeight = dp(context, 48)
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.parseColor("#FFF5EAD6"))
            setOnClickListener {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                dismiss()
            }
        }

        card.addView(titleView)
        card.addView(msgView)
        card.addView(countdownView)
        card.addView(
            openAppBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(context, 8) }
        )
        card.addView(
            dialerBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return root
    }

    private fun updateText(view: View, decision: SakinahBlockDecision) {
        view.findViewWithTag<TextView>("title")?.text = decision.title.ifBlank { "وضع سكينة نشط" }
        view.findViewWithTag<TextView>("message")?.text = buildMessageText(decision)
        view.findViewWithTag<TextView>("countdown")?.text = decision.endEpochMillis?.let {
            "الوقت المتبقي: ${FormatUtils.formatCountdown((it - System.currentTimeMillis()).coerceAtLeast(0L))}"
        } ?: "جلسة مفتوحة المدة"
    }

    private fun buildMessageText(decision: SakinahBlockDecision): String {
        val domainLine = decision.blockedDomain?.let { "النطاق المحظور: $it\n" }.orEmpty()
        return domainLine + decision.message.ifBlank { "توقف قليلاً وركّز على ما ينفعك" }
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
