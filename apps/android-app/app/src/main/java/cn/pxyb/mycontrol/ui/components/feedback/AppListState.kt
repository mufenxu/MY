package cn.pxyb.mycontrol.ui.components.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton

/** 刷新失败时保留已有列表，只有请求成功且没有记录才展示空态。 */
internal fun LazyListScope.appListState(
    key: String,
    initialLoading: Boolean,
    empty: Boolean,
    emptyContent: (@Composable () -> Unit)? = null,
    error: String?,
    onRetry: () -> Unit,
    loadingContent: @Composable () -> Unit = { GlassShimmerList() },
    content: LazyListScope.() -> Unit = {},
) {
    when {
        !empty -> {
            if (error != null) item(key = "$key-error", contentType = "list-error") {
                AppFeedbackBanner(message = error, error = true, onRetry = onRetry)
            }
            content()
        }
        initialLoading -> item(key = "$key-loading", contentType = "list-loading") { loadingContent() }
        error != null -> item(key = "$key-error", contentType = "list-error") {
            AppErrorState(message = error, onRetry = onRetry)
        }
        emptyContent != null -> item(key = "$key-empty", contentType = "list-empty") { emptyContent() }
    }
}

@Composable
internal fun AppLoadMore(
    text: String,
    onClick: () -> Unit,
    loading: Boolean = false,
    enabled: Boolean = true,
    retry: Boolean = false,
    detail: String? = null,
    icon: ImageVector? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppSecondaryButton(
            text = if (retry) "重试 · $text" else text,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            icon = icon,
            enabled = enabled,
            loading = loading,
            height = 36.dp,
            compact = true,
        )
    }
}
