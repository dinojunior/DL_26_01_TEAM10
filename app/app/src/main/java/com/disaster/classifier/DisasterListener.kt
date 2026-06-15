package com.disaster.classifier

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DisasterListener : NotificationListenerService() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    companion object {
        private val DISASTER_PACKAGES = setOf(
            "com.android.cellbroadcastreceiver",
            "com.android.cellbroadcastreceiver.module",
            "com.samsung.android.cmas",
            "com.google.android.cellbroadcastreceiver"
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in DISASTER_PACKAGES) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        val fullText = buildString {
            if (title.isNotBlank()) append(title).append("\n")
            if (text.isNotBlank()) append(text)
        }.trim()

        if (fullText.isBlank()) return

        scope.launch {
            ClassifierRepository.classify(applicationContext, fullText)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }
}
