package cn.pxyb.mycontrol.ui.components.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator

@Composable
internal fun AppWebVerificationDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    error: String?,
    loading: Boolean = false,
    dismissLabel: String = "取消验证",
    content: @Composable () -> Unit,
) {
    AppDialog(
        title = title,
        subtitle = subtitle,
        onDismissRequest = onDismiss,
        footer = { AppDialogSecondaryButton(dismissLabel, onDismiss, modifier = Modifier.fillMaxWidth()) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) AppLinearProgressIndicator(Modifier.fillMaxWidth())
            content()
            error?.let { AppFeedbackBanner(it, error = true, onRetry = onRetry) }
        }
    }
}
