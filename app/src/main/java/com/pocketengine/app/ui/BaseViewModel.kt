package com.pocketengine.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketengine.core.Engine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Thin base for all ViewModels: no money math here, only calls into :core.
 */
abstract class BaseViewModel(protected val engine: Engine) : ViewModel() {

    var message by mutableStateOf<String?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    protected fun <T> background(block: () -> T, then: (T) -> Unit = {}) {
        val scope = testDispatcher?.let { CoroutineScope(SupervisorJob() + it) } ?: viewModelScope
        scope.launch {
            try {
                loading = true
                val result = withContext(Dispatchers.IO) { block() }
                then(result)
            } catch (e: Exception) {
                message = e.message ?: "Có lỗi xảy ra."
            } finally {
                loading = false
            }
        }
    }

    fun clearMessage() {
        message = null
    }

    companion object {
        internal var testDispatcher: CoroutineDispatcher? = null
    }
}
