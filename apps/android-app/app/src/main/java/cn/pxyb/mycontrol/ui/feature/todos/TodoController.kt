package cn.pxyb.mycontrol.ui.feature.todos

import cn.pxyb.mycontrol.data.TodoMutation
import cn.pxyb.mycontrol.data.TodoRepository
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceStateHolder
import cn.pxyb.mycontrol.ui.state.handleFeatureRequestFailure
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class TodoSaveStatus { Saved, Synced, PendingSync, Failed }

/** result 在本机写入期间为 null，后续联网同步不再改变本次编辑的结果。 */
data class TodoEditorSave(val editorId: String, val result: TodoSaveStatus? = null)

internal class TodoController(
    parentScope: CoroutineScope,
    private val repository: TodoRepository,
    private val appState: MutableStateFlow<AppUiState>,
    private val personal: PersonalWorkspaceStateHolder,
    private val onSessionExpired: (String) -> Unit,
) {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    private val mutationMutex = Mutex()
    private var retryJob: Job? = null
    private val mutableEditorSave = MutableStateFlow<TodoEditorSave?>(null)
    val editorSave = mutableEditorSave.asStateFlow()

    init {
        parentScope.launch {
            repository.state.collect { workspace ->
                val current = appState.value
                if (workspace.username != null && current.user?.username == workspace.username && !current.locked) {
                    personal.updateTodos(workspace.snapshot, workspace.pendingCount)
                }
            }
        }
    }

    fun cancelPending() {
        scope.coroutineContext.cancelChildren()
        mutableEditorSave.value = null
    }

    suspend fun load() = repository.load()

    suspend fun refresh() = repository.sync(refresh = true)

    fun retryPending(onResult: ((TodoSaveStatus) -> Unit)? = null) {
        val current = appState.value
        if (current.user == null || current.locked || current.busyAction == "logout" || retryJob?.isActive == true) return
        if (personal.state.value.pendingTodoMutations == 0 && onResult == null) return
        onResult?.invoke(TodoSaveStatus.Saved)
        retryJob = scope.launch {
            try {
                repository.syncPending()
                onResult?.invoke(TodoSaveStatus.Synced)
                appState.update {
                    if (it.message == "已离线保存，联网后自动同步。") it.copy(message = "离线待办已同步。") else it
                }
            } catch (error: Throwable) {
                handleFeatureRequestFailure(error, onSessionExpired)
                onResult?.invoke(TodoSaveStatus.PendingSync)
                if (error !is IOException) appState.update {
                    it.copy(error = error.message ?: "待办暂未同步，请稍后重试。")
                }
            }
        }
    }

    fun save(task: TodoTask, onResult: ((TodoSaveStatus) -> Unit)? = null) {
        if (task.title.isBlank()) {
            onResult?.invoke(TodoSaveStatus.Failed)
            return
        }
        mutateLocal(onResult = onResult) {
            repository.enqueue(TodoMutation("upsert", task.copy(title = task.title.trim(), updatedAt = System.currentTimeMillis())))
        }
    }

    fun saveFromEditor(task: TodoTask, editorId: String) {
        val previous = mutableEditorSave.value
        if (previous?.editorId == editorId && previous.result != TodoSaveStatus.Failed) return
        val pending = TodoEditorSave(editorId)
        mutableEditorSave.value = pending
        save(task) { result ->
            if (result == TodoSaveStatus.Saved || result == TodoSaveStatus.Failed) {
                mutableEditorSave.compareAndSet(pending, pending.copy(result = result))
            }
        }
    }

    fun saveImported(task: TodoTask, onSaved: () -> Unit) {
        if (task.title.isBlank()) return
        mutateLocal(afterLocalSave = onSaved) { repository.enqueue(TodoMutation("upsert", task)) }
    }

    fun toggle(id: String) = mutateLocal { repository.updateTask(id, ::toggleTodoCompletion) }

    fun setCompleted(
        id: String,
        completed: Boolean,
        onResult: ((TodoSaveStatus) -> Unit)? = null,
        afterLocalSave: () -> Unit = {},
    ) = mutateLocal(afterLocalSave, onResult) {
        val found = repository.updateTask(id) { task ->
            if (task.completed == completed) task else toggleTodoCompletion(task)
        }
        if (!found && onResult != null) error("待办已不存在。")
    }

    fun delete(id: String, afterLocalSave: () -> Unit = {}) = mutateLocal(afterLocalSave) { repository.enqueue(TodoMutation("delete", id = id)) }

    private fun mutateLocal(
        afterLocalSave: () -> Unit = {},
        onResult: ((TodoSaveStatus) -> Unit)? = null,
        block: suspend () -> Unit,
    ) {
        val current = appState.value
        if (current.user == null || current.locked || current.busyAction == "logout") {
            onResult?.invoke(TodoSaveStatus.Failed)
            return
        }
        scope.launch {
            var saved = false
            try {
                mutationMutex.withLock { block() }
                saved = true
                onResult?.invoke(TodoSaveStatus.Saved)
                afterLocalSave()
                appState.update { it.copy(message = "待办已保存，正在同步。", error = null) }
                repository.syncPending()
                onResult?.invoke(TodoSaveStatus.Synced)
                appState.update { it.copy(message = "待办已同步。") }
            } catch (error: Throwable) {
                handleFeatureRequestFailure(error, onSessionExpired)
                onResult?.invoke(if (saved) TodoSaveStatus.PendingSync else TodoSaveStatus.Failed)
                appState.update {
                    if (saved && error is IOException) it.copy(message = "已离线保存，联网后自动同步。")
                    else it.copy(error = error.message ?: "待办暂未同步，请稍后重试。")
                }
            }
        }
    }
}
