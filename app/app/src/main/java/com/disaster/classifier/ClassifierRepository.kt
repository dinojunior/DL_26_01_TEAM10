package com.disaster.classifier

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

object ClassifierRepository {

    private const val CHANNEL_URGENT = "channel_urgent"
    private const val CHANNEL_CAUTION = "channel_caution"
    private const val CHANNEL_NORMAL = "channel_normal"
    private const val HISTORY_PREFS = "history_prefs"
    private const val HISTORY_KEY = "history_json"
    private const val MAX_HISTORY = 50

    private val gson = Gson()
    private val notifIdCounter = AtomicInteger(1)
    private val listeners = mutableListOf<() -> Unit>()
    private val httpClient = OkHttpClient()

    @Volatile private var onDeviceClassifier: OnDeviceClassifier? = null

    private fun getOrInitOnDevice(context: Context): OnDeviceClassifier =
        onDeviceClassifier ?: synchronized(this) {
            onDeviceClassifier ?: OnDeviceClassifier(context.applicationContext).also {
                onDeviceClassifier = it
            }
        }

    fun warmup(context: Context) {
        android.util.Log.d("ClassifierRepo", "warmup start")
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            runCatching {
                android.util.Log.d("ClassifierRepo", "OnDevice init start")
                getOrInitOnDevice(context.applicationContext)
                android.util.Log.d("ClassifierRepo", "OnDevice init complete")
            }.onFailure {
                android.util.Log.e("ClassifierRepo", "OnDevice init failed: ${it.message}", it)
            }
        }
    }

    fun addHistoryListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeHistoryListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun getHistory(context: Context): List<HistoryItem> {
        val prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        val json = prefs.getString(HISTORY_KEY, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<HistoryItem>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveHistory(context: Context, items: List<HistoryItem>) {
        context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
            .edit().putString(HISTORY_KEY, gson.toJson(items)).apply()
    }

    fun clearHistory(context: Context) {
        saveHistory(context, emptyList())
        listeners.forEach { it() }
    }

    suspend fun classify(context: Context, text: String): ClassifyResponse? =
        withContext(Dispatchers.IO) {
            android.util.Log.d("ClassifierRepo", "classify start: ${text.take(20)}")
            val settings = SettingsManager(context)
            val lang = settings.lang
            val classifyText = stripHeader(text)   // 머리말 제거(분류용)
            val onDevice = runCatching {
                getOrInitOnDevice(context).classify(classifyText, lang)
            }.onFailure {
                android.util.Log.e("ClassifierRepo", "OnDevice failed: ${it.message}", it)
            }.getOrNull()

            android.util.Log.d(
                "ClassifierRepo",
                "OnDevice result: stage=${onDevice?.stage}, label=${onDevice?.label}, " +
                    "conf=${onDevice?.confidence}, ood=${onDevice?.ood}, knn=${onDevice?.knnScore}"
            )

            if (onDevice != null && onDevice.stage == "ondevice") {
                val translated = if (lang == "en") translateToEnglish(text) else null
                val wikiLinks = extractWikiLinks(classifyText, lang)
                val response = ClassifyResponse(
                    label = onDevice.label,
                    priority = onDevice.priority,
                    confidence = onDevice.confidence.toDouble(),
                    stage = "ondevice",
                    uncertain = false,
                    ood = false,
                    probs = emptyMap(),
                    message_translated = translated,
                    wiki_links = wikiLinks,
                    llm_provider = null
                )
                addToHistory(context, text, response)
                notifyByPriority(context, text, response)
                return@withContext response
            }

            val api = ApiService.create(settings.serverUrl)
            try {
                val response = api.classify(ClassifyRequest(classifyText, lang))
                addToHistory(context, text, response)
                notifyByPriority(context, text, response)
                response
            } catch (e: Exception) {
                if (onDevice != null) {
                    val translated = if (lang == "en") translateToEnglish(text) else null
                    val wikiLinks = extractWikiLinks(text, lang)
                    val fallback = ClassifyResponse(
                        label = onDevice.label,
                        priority = onDevice.priority,
                        confidence = onDevice.confidence.toDouble(),
                        stage = "ondevice",
                        uncertain = true,
                        ood = onDevice.ood,
                        probs = emptyMap(),
                        message_translated = translated,
                        wiki_links = wikiLinks,
                        llm_provider = null
                    )
                    addToHistory(context, text, fallback)
                    notifyByPriority(context, text, fallback)
                    fallback
                } else {
                    null
                }
            }
        }

    private fun addToHistory(context: Context, text: String, response: ClassifyResponse) {
        val history = getHistory(context).toMutableList()
        history.add(0, HistoryItem(
            originalText = text,
            label = response.label,
            priority = response.priority,
            confidence = response.confidence,
            stage = response.stage,
            uncertain = response.uncertain,
            ood = response.ood,
            probs = response.probs,
            message_translated = response.message_translated,
            wiki_links = response.wiki_links,
            llm_provider = response.llm_provider
        ))
        if (history.size > MAX_HISTORY) history.removeAt(history.lastIndex)
        saveHistory(context, history)

        android.os.Handler(android.os.Looper.getMainLooper()).post {
            listeners.forEach { it() }
        }
    }

    private fun notifyByPriority(context: Context, text: String, response: ClassifyResponse) {
        ensureChannels(context)
        val lang = SettingsManager(context).lang
        val notifBody = if (lang == "en" && !response.message_translated.isNullOrBlank()) {
            response.message_translated
        } else {
            text
        }

        when {
            isUrgent(response.priority) -> {
                vibrateStrong(context)
                launchResultActivity(context, text, response)
            }
            isCaution(response.priority) -> {
                postNotification(context, notifBody, response, CHANNEL_CAUTION)
            }
            else -> {
                postNotification(context, notifBody, response, CHANNEL_NORMAL)
            }
        }
    }

    private fun isUrgent(priority: String) =
        priority.contains("긴급", ignoreCase = true) || priority.equals("Urgent", ignoreCase = true)

    private fun isCaution(priority: String) =
        priority.contains("주의", ignoreCase = true) || priority.equals("Caution", ignoreCase = true)

    private fun launchResultActivity(context: Context, text: String, response: ClassifyResponse) {
        val intent = Intent(context, ResultActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ResultActivity.EXTRA_TEXT, text)
            putExtra(ResultActivity.EXTRA_RESPONSE, gson.toJson(response))
        }
        context.startActivity(intent)
    }

    private fun postNotification(
        context: Context,
        text: String,
        response: ClassifyResponse,
        channel: String
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifIdCounter.get(),
            Intent(context, ResultActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(ResultActivity.EXTRA_TEXT, text)
                putExtra(ResultActivity.EXTRA_RESPONSE, gson.toJson(response))
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val priority = if (channel == CHANNEL_CAUTION) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_LOW
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("${response.priority}: ${response.label}")
            .setContentText(text.take(100))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(priority)
            .build()
        nm.notify(notifIdCounter.getAndIncrement(), notification)
    }

    private fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_URGENT,
                context.getString(R.string.channel_urgent),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { enableVibration(true) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CAUTION,
                context.getString(R.string.channel_caution),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { enableVibration(true) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NORMAL,
                context.getString(R.string.channel_normal),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    @Suppress("DEPRECATION")
    private fun vibrateStrong(context: Context) {
        val pattern = longArrayOf(0, 500, 200, 500, 200, 1000)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(pattern, -1)
        }
    }

    private fun stripHeader(text: String): String {
        val headers = listOf(
            "위급재난문자", "위급 재난문자",
            "긴급재난문자", "긴급 재난문자",
            "안전안내문자", "안전 안내문자",
            "실종경보문자", "실종 경보문자"
        )
        var result = text.trim()
        for (h in headers) {
            if (result.startsWith(h)) {
                result = result.removePrefix(h).trim()
                // 헤더 뒤 줄바꿈도 제거
                result = result.trimStart('\n', ' ')
                break
            }
        }
        return result
    }

    private suspend fun translateToEnglish(text: String): String {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single" +
                "?client=gtx&sl=ko&tl=en&dt=t&q=$encoded"
            val body = httpClient.newCall(Request.Builder().url(url).build())
                .execute()
                .use { it.body?.string() }
                ?: return text

            val parts = JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                sb.append(parts.getJSONArray(i).getString(0))
            }
            sb.toString().ifBlank { text }
        } catch (e: Exception) {
            android.util.Log.w("ClassifierRepo", "translation failed: ${e.message}")
            text
        }
    }

    private fun extractWikiLinks(text: String, lang: String): List<WikiLink> {
        val terms = mapOf(
            "지진" to "Earthquake",
            "해일" to "Tsunami",
            "쓰나미" to "Tsunami",
            "태풍" to "Typhoon",
            "호우" to "Heavy_rain",
            "홍수" to "Flood",
            "산사태" to "Landslide",
            "폭염" to "Heat_wave",
            "한파" to "Cold_wave",
            "황사" to "Asian_dust",
            "미세먼지" to "Particulates",
            "대설" to "Snowstorm",
            "강풍" to "High_wind",
            "낙뢰" to "Lightning",
            "가뭄" to "Drought",
            "해수면" to "Sea_level_rise",
            "조류인플루엔자" to "Avian_influenza",
            "적조" to "Red_tide",
            "산불" to "Wildfire",
            "화재" to "Fire",
            "가스" to "Gas_leak",
            "방사능" to "Radioactive_contamination",
            "방사성" to "Radioactive_contamination",
            "핵" to "Nuclear_accident",
            "감염병" to "Infectious_disease",
            "바이러스" to "Virus",
            "전력망" to "Electrical_grid",
            "정전" to "Power_outage",
            "사이버" to "Cyberattack",
            "댐" to "Dam",
            "화학물질" to "Hazardous_material",
            "독성" to "Toxic_substance",
            "폭발" to "Explosion",
            "붕괴" to "Building_collapse",
            "침수" to "Flooding",
            "지하철" to "Subway",
            "지자기" to "Geomagnetic_storm",
            "태양폭풍" to "Solar_storm",
            "소행성" to "Asteroid",
            "민방위" to "Civil_defense",
            "대피소" to "Emergency_shelter",
            "대피" to "Evacuation",
            "경보" to "Emergency_alert",
            "훈련" to "Civil_defense_drill",
            "사이렌" to "Air_raid_siren",
            "방공" to "Air_defense",
            "비상" to "Emergency",
            "재난문자" to "Emergency_alert_system",
            "안전안내" to "Public_safety",
            "응급" to "Emergency_medical_services",
            "구조" to "Search_and_rescue",
            "대설주의보" to "Winter_storm_warning",
            "풍랑" to "Storm_surge",
            "오존" to "Ozone",
            "미세먼지주의보" to "Air_quality_index"
        )

        val seen = mutableSetOf<String>()
        val result = mutableListOf<WikiLink>()
        for ((ko, en) in terms) {
            if (result.size >= 3) break
            if (!text.contains(ko)) continue
            if (!seen.add(en)) continue

            result += if (lang == "ko") {
                WikiLink(term = ko, url = "https://ko.wikipedia.org/wiki/$ko")
            } else {
                WikiLink(term = en.replace("_", " "), url = "https://en.wikipedia.org/wiki/$en")
            }
        }
        return result
    }
}
