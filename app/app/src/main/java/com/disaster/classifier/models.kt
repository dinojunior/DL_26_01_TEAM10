package com.disaster.classifier

data class ClassifyRequest(
    val message: String,
    val lang: String = "ko"
)

data class WikiLink(
    val term: String,
    val url: String
)

data class ClassifyResponse(
    val label: String,
    val priority: String,
    val confidence: Double,
    val stage: String,
    val uncertain: Boolean,
    val ood: Boolean,
    val probs: Map<String, Double>,
    val message_translated: String?,
    val wiki_links: List<WikiLink>,
    val llm_provider: String?
)

data class HistoryItem(
    val id: Long = System.currentTimeMillis(),
    val originalText: String,
    val label: String,
    val priority: String,
    val confidence: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val stage: String = "model",
    val uncertain: Boolean = false,
    val ood: Boolean = false,
    val probs: Map<String, Double>? = null,
    val message_translated: String? = null,
    val wiki_links: List<WikiLink>? = null,
    val llm_provider: String? = null
)
