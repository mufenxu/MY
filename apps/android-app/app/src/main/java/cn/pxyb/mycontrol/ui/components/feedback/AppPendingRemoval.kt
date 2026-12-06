package cn.pxyb.mycontrol.ui.components.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

internal const val AppRemovalUndoMillis = 5_000L

internal class AppPendingRemoval {
    var id by mutableStateOf<String?>(null)
        private set
    private var commitPending: (() -> Unit)? = null

    fun stage(nextId: String, onCommit: (String) -> Unit) {
        if (id == nextId) return
        commit()
        commitPending = { onCommit(nextId) }
        id = nextId
    }

    fun undo() {
        commitPending = null
        id = null
    }

    fun commit() {
        val commit = commitPending ?: return
        undo()
        commit()
    }
}

@Composable
internal fun rememberAppPendingRemoval(): AppPendingRemoval {
    val pending = remember { AppPendingRemoval() }
    val id = pending.id
    LaunchedEffect(id) {
        if (id != null) {
            delay(AppRemovalUndoMillis)
            if (pending.id == id) pending.commit()
        }
    }
    DisposableEffect(pending) {
        onDispose { pending.commit() }
    }
    return pending
}
