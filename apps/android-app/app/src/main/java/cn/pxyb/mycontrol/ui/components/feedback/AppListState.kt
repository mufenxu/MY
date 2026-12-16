package cn.pxyb.mycontrol.ui.components.feedback

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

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
