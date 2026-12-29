package com.pranshulgg.clockmaster.features.tracker.shortform

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.pranshulgg.clockmaster.MainActivity

/**
 * Calm, transparent restriction screen shown when a configured Shorts/Reels limit is reached.
 * Provides clear reason, measured usage, temporary override (if enabled), and exit route.
 */
class ShortFormRestrictionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val feedType = intent.getStringExtra("feedType") ?: "SHORT_FORM"
        val reason = intent.getStringExtra("reason") ?: "Configured limit reached"
        val measured = intent.getStringExtra("measuredText") ?: ""
        val overrideEnabled = intent.getBooleanExtra("overrideEnabled", true)
        val overrideMinutes = intent.getIntExtra("overrideMinutes", 5)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B0F17"))
            setPadding(64, 96, 64, 96)
        }

        val title = TextView(this).apply {
            text = if (feedType == "SHORTS") "YouTube Shorts Paused" else "Instagram Reels Paused"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val reasonView = TextView(this).apply {
            text = reason
            textSize = 16f
            setTextColor(Color.parseColor("#93C5FD"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 12)
        }

        val measuredView = TextView(this).apply {
            text = if (measured.isNotEmpty()) "Measured: $measured" else ""
            textSize = 14f
            setTextColor(Color.parseColor("#9CA3AF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 48)
        }

        val openAppBtn = Button(this).apply {
            text = "Open Clock & Wellbeing Settings"
            setOnClickListener {
                startActivity(
                    Intent(this@ShortFormRestrictionActivity, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                )
                finish()
            }
        }

        root.addView(title)
        root.addView(reasonView)
        root.addView(measuredView)
        root.addView(openAppBtn)

        if (overrideEnabled) {
            val overrideBtn = Button(this).apply {
                text = "Temporary Override ($overrideMinutes min)"
                setOnClickListener {
                    val storage = ShortFormStorage(applicationContext)
                    storage.setOverrideUntilMs(
                        System.currentTimeMillis() + overrideMinutes * 60_000L
                    )
                    finish()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24 }
            root.addView(overrideBtn, lp)
        }

        val closeBtn = Button(this).apply {
            text = "Go to Home Screen"
            setOnClickListener {
                startActivity(
                    Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                )
                finish()
            }
        }
        val closeLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 }
        root.addView(closeBtn, closeLp)

        setContentView(root)
    }
}

