package cn.pxyb.mycontrol.data

import android.content.Context
import androidx.compose.runtime.Immutable

@Immutable
data class AssistantButtonPreferences(
    val visible: Boolean = true,
    val xRatio: Float = 1f,
    val yRatio: Float = 1f,
    val collapsedSide: Int = 0,
)

@Immutable
data class AssistantChatPreferences(
    val sendContext: Boolean = true,
    val answerStyle: String = "balanced",
    val autoSpeak: Boolean = false,
)

class AssistantPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun read(): AssistantButtonPreferences = AssistantButtonPreferences(
        visible = preferences.getBoolean(KEY_VISIBLE, true),
        xRatio = preferences.getFloat(KEY_X_RATIO, 1f).coerceIn(0f, 1f),
        yRatio = preferences.getFloat(KEY_Y_RATIO, 1f).coerceIn(0f, 1f),
        collapsedSide = preferences.getInt(KEY_COLLAPSED_SIDE, 0).coerceIn(0, 2),
    )

    fun write(preferencesValue: AssistantButtonPreferences) {
        preferences.edit()
            .putBoolean(KEY_VISIBLE, preferencesValue.visible)
            .putFloat(KEY_X_RATIO, preferencesValue.xRatio.coerceIn(0f, 1f))
            .putFloat(KEY_Y_RATIO, preferencesValue.yRatio.coerceIn(0f, 1f))
            .putInt(KEY_COLLAPSED_SIDE, preferencesValue.collapsedSide.coerceIn(0, 2))
            .apply()
    }

    fun readChat(): AssistantChatPreferences = AssistantChatPreferences(
        sendContext = preferences.getBoolean(KEY_SEND_CONTEXT, true),
        answerStyle = preferences.getString(KEY_ANSWER_STYLE, ANSWER_BALANCED)
            ?.takeIf { it in ANSWER_STYLES } ?: ANSWER_BALANCED,
        autoSpeak = preferences.getBoolean(KEY_AUTO_SPEAK, false),
    )

    fun writeChat(value: AssistantChatPreferences) {
        preferences.edit()
            .putBoolean(KEY_SEND_CONTEXT, value.sendContext)
            .putString(KEY_ANSWER_STYLE, value.answerStyle.takeIf { it in ANSWER_STYLES } ?: ANSWER_BALANCED)
            .putBoolean(KEY_AUTO_SPEAK, value.autoSpeak)
            .apply()
    }

    companion object {
        const val ANSWER_CONCISE = "concise"
        const val ANSWER_BALANCED = "balanced"
        const val ANSWER_DETAILED = "detailed"
        val ANSWER_STYLES = setOf(ANSWER_CONCISE, ANSWER_BALANCED, ANSWER_DETAILED)

        private const val PREFERENCES_NAME = "assistant_preferences"
        const val KEY_VISIBLE = "button_visible"
        const val KEY_X_RATIO = "button_x_ratio"
        const val KEY_Y_RATIO = "button_y_ratio"
        const val KEY_COLLAPSED_SIDE = "button_collapsed_side"
        const val KEY_SEND_CONTEXT = "chat_send_context"
        const val KEY_ANSWER_STYLE = "chat_answer_style"
        const val KEY_AUTO_SPEAK = "chat_auto_speak"
    }
}
