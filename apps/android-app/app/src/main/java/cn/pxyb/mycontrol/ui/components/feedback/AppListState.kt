package cn.pxyb.mycontrol.ui.components.feedback

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

/** Adds the initial list state as a single lazy item. The caller owns existing data and refresh policy. */
internal fun LazyListScope.appListState(
    key: String,
    initialLoading: Boolean,
    empty: Boolean,
    emptyContent: (@Composable () -> Unit)? = null,
    errorContent: (@Composable () -> Unit)? = null,
    loadingContent: @Composable () -> Unit = { GlassShimmerList() },
    content: LazyListScope.() -> Unit = {},
) {
    when {
        initialLoading -> item(key = "$key-loading", contentType = "list-loading") { loadingContent() }
        empty && errorContent != null -> item(key = "$key-error", contentType = "list-error") { errorContent() }
        empty && emptyContent != null -> item(key = "$key-empty", contentType = "list-empty") { emptyContent() }
        else -> content()
    }
}
