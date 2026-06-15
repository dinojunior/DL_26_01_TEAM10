package com.disaster.classifier

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var settings: SettingsManager
    private lateinit var historyAdapter: HistoryAdapter
    private lateinit var progressBar: ProgressBar
    private var currentLang: String = ""

    private val testMessages = listOf(
        "호우경보 발령. 오늘 밤부터 내일 새벽까지 강원 영동 지역에 시간당 50mm 이상의 집중호우가 예상됩니다. 저지대 침수 및 산사태에 주의하시기 바랍니다.",
        "기상청은 오늘 오후 2시 34분 경북 포항시 인근 해역에서 규모 4.5의 지진이 발생했다고 발표했습니다. 현재까지 인명피해 보고는 없으며 여진에 주의하시기 바랍니다.",
        "전국 전력망 이상으로 일부 지역에 정전이 발생하고 있습니다. 전기 복구까지 2~3시간이 소요될 예정이니 양해 바랍니다.",
        "태풍 제3호 카눈이 오늘 밤 제주도 남쪽 해상을 지나갈 예정입니다. 강풍과 높은 파도에 대비하시기 바랍니다.",
        "산불 경보 발령: 경기도 가평 지역 산불이 확산 중입니다. 해당 지역 주민은 즉시 대피하시기 바랍니다.",
        "양자 컴퓨터 해킹으로 전력망 마비. 병원 비상전원 가동 중."
    )

    private val historyListener: () -> Unit = { refreshHistory() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsManager(this)
        SettingsManager.applyLanguage(this, settings.lang)
        currentLang = settings.lang
        setContentView(R.layout.activity_main)

        setupViews()
        setupHistory()
        ClassifierRepository.addHistoryListener(historyListener)
        ClassifierRepository.warmup(this)
    }

    override fun onResume() {
        super.onResume()
        val newLang = settings.lang
        if (newLang != currentLang) {
            currentLang = newLang
            SettingsManager.applyLanguage(this, newLang)
            recreate()
            return
        }
        refreshHistory()
    }

    override fun onDestroy() {
        super.onDestroy()
        ClassifierRepository.removeHistoryListener(historyListener)
    }

    private fun setupViews() {
        progressBar = findViewById(R.id.progressBar)

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            showTestMessagePicker()
        }
    }

    private fun showTestMessagePicker() {
        val labels = testMessages.map { it.take(30) + "…" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.test_select_message))
            .setItems(labels) { _, which ->
                runClassification(testMessages[which])
            }
            .show()
    }

    private fun runClassification(message: String) {
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = ClassifierRepository.classify(this@MainActivity, message)
            progressBar.visibility = View.GONE
            if (result == null) {
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.classify_fail),
                    Toast.LENGTH_LONG
                ).show()
            }
            refreshHistory()
        }
    }

    private fun openHistoryDetail(item: HistoryItem) {
        val response = ClassifyResponse(
            label = item.label,
            priority = item.priority,
            confidence = item.confidence,
            stage = item.stage,
            uncertain = item.uncertain,
            ood = item.ood,
            probs = item.probs ?: emptyMap(),
            message_translated = item.message_translated,
            wiki_links = item.wiki_links ?: emptyList(),
            llm_provider = item.llm_provider
        )
        startActivity(Intent(this, ResultActivity::class.java).apply {
            putExtra(ResultActivity.EXTRA_TEXT, item.originalText)
            putExtra(ResultActivity.EXTRA_RESPONSE, Gson().toJson(response))
        })
    }

    private fun setupHistory() {
        historyAdapter = HistoryAdapter(emptyList()) { item -> openHistoryDetail(item) }
        val rv = findViewById<RecyclerView>(R.id.rvHistory)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = historyAdapter
        refreshHistory()

        findViewById<Button>(R.id.btnClearHistory).setOnClickListener {
            ClassifierRepository.clearHistory(this)
        }
    }

    private fun refreshHistory() {
        val history = ClassifierRepository.getHistory(this)
        historyAdapter.updateItems(history)
        val tvEmpty = findViewById<TextView>(R.id.tvHistoryEmpty)
        tvEmpty.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE
    }
}
