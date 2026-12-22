package cn.pxyb.mycontrol

import android.content.Context
import android.content.Intent
import android.net.Uri
import cn.pxyb.mycontrol.ui.navigation.MainTab

object DeepLinks {
    const val SCHEME = "mycontrol"
    const val HOST_OPEN = "open"
    const val EXTRA_TAB = "tab"
    const val EXTRA_TASK_ID = "taskId"
    const val EXTRA_DESTINATION = "destination"
    const val EXTRA_SCENE_ID = "sceneId"
    const val EXTRA_CAPTURE_ID = "captureId"
    const val DESTINATION_EXPENSE_RECORD = "expense-record"
    const val DESTINATION_EXPENSE_CAPTURE = "expense-capture"
    const val DESTINATION_LIBRARY_SEAT = "library-seat-reservation"

    fun openIntent(
        context: Context,
        tab: MainTab? = null,
        taskId: String? = null,
        destination: String? = null,
        sceneId: String? = null,
        captureId: String? = null,
    ): Intent {
        val uri = Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST_OPEN)
            .apply {
                tab?.let { appendQueryParameter(EXTRA_TAB, it.name.lowercase()) }
                taskId?.takeIf { it.isNotBlank() }?.let { appendQueryParameter(EXTRA_TASK_ID, it) }
                destination?.takeIf { it.isNotBlank() }?.let { appendQueryParameter(EXTRA_DESTINATION, it) }
                sceneId?.takeIf { it.isNotBlank() }?.let { appendQueryParameter(EXTRA_SCENE_ID, it) }
                captureId?.takeIf { it.isNotBlank() }?.let { appendQueryParameter(EXTRA_CAPTURE_ID, it) }
            }
            .build()
        return Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = uri
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    fun parseTab(raw: String?): MainTab? = when (raw?.trim()?.lowercase()) {
        "overview" -> MainTab.Overview
        "notifications", "events", "incidents", "event" -> MainTab.Notifications
        "operations", "tasks", "ops" -> MainTab.Operations
        "tools" -> MainTab.Tools
        "profile" -> MainTab.Profile
        else -> null
    }
}
