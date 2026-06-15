package com.disaster.classifier

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.gson.Gson

class ResultActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_RESPONSE = "extra_response"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockScreenFlags()
        setContentView(R.layout.activity_result)

        val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
        val responseJson = intent.getStringExtra(EXTRA_RESPONSE) ?: return
        val response = Gson().fromJson(responseJson, ClassifyResponse::class.java)
        setupViews(text, response)
    }

    private fun applyLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun localizedContext(): Context {
        val lang = SettingsManager(this).lang
        val locale = if (lang == "en") Locale.ENGLISH else Locale("ko")
        val config = Configuration(resources.configuration)
        config.setLocale(locale)
        return createConfigurationContext(config)
    }

    private fun setupViews(text: String, response: ClassifyResponse) {
        val lCtx = localizedContext()
        val isUrgent = response.priority.contains("긴급") ||
                response.priority.equals("Urgent", ignoreCase = true)
        val isCaution = response.priority.contains("주의") ||
                response.priority.equals("Caution", ignoreCase = true)

        val priorityColor = when {
            isUrgent -> getColor(R.color.priority_urgent)
            isCaution -> getColor(R.color.priority_caution)
            else -> getColor(R.color.priority_normal)
        }
        val priorityLabel = when {
            isUrgent -> lCtx.getString(R.string.priority_urgent)
            isCaution -> lCtx.getString(R.string.priority_caution)
            else -> lCtx.getString(R.string.priority_normal)
        }

        findViewById<LinearLayout>(R.id.headerLayout).setBackgroundColor(priorityColor)
        findViewById<TextView>(R.id.tvPriority).text = priorityLabel
        findViewById<TextView>(R.id.tvLabel).text = response.label
        findViewById<TextView>(R.id.tvOriginalLabel).text = lCtx.getString(R.string.original_message)
        findViewById<TextView>(R.id.tvOriginalText).text = text
        findViewById<TextView>(R.id.tvConfidence).text =
            lCtx.getString(R.string.confidence_format, (response.confidence * 100).toInt())

        val stageText = when (response.stage) {
            "llm"      -> lCtx.getString(R.string.stage_llm, response.llm_provider ?: "")
            "ondevice" -> lCtx.getString(R.string.stage_ondevice)
            else       -> lCtx.getString(R.string.stage_model)
        }
        findViewById<TextView>(R.id.tvStage).text = stageText

        val tvTranslated = findViewById<TextView>(R.id.tvTranslated)
        val translated = response.message_translated
        if (!translated.isNullOrBlank() && translated != text) {
            tvTranslated.visibility = View.VISIBLE
            tvTranslated.text = translated
        } else {
            tvTranslated.visibility = View.GONE
        }

        val tvOod = findViewById<TextView>(R.id.tvOod)
        tvOod.text = lCtx.getString(R.string.ood_warning)
        tvOod.visibility = if (response.ood) View.VISIBLE else View.GONE

        val wikiGroup = findViewById<ChipGroup>(R.id.wikiChipGroup)
        wikiGroup.removeAllViews()
        response.wiki_links.forEach { link ->
            val chip = Chip(this).apply {
                setText(link.term)
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                }
            }
            wikiGroup.addView(chip)
        }

        val wikiCard = findViewById<View>(R.id.wikiCard)
        wikiCard.visibility = if (response.wiki_links.isEmpty()) View.GONE else View.VISIBLE
        if (response.wiki_links.isNotEmpty()) {
            findViewById<TextView>(R.id.tvWikiLabel).text = lCtx.getString(R.string.wiki_links)
        }

        val btnClose = findViewById<Button>(R.id.btnClose)
        btnClose.text = lCtx.getString(R.string.confirm)
        btnClose.setOnClickListener { finish() }
    }
}
