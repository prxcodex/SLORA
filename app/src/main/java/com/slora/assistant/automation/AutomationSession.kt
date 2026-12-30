package com.slora.assistant.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ephemeral, in-memory-only automation gate. It is never persisted, so a crash or
 * process restart always leaves automation closed (fail closed).
 */
object AutomationSession {
    @Volatile
    private var token: String? = null

    @Volatile
    var approvedPackage: String? = null
        private set

    @Volatile
    var currentStepLabel: String? = null
        private set

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun open(taskToken: String, packageName: String, stepLabel: String) {
        token = taskToken
        approvedPackage = packageName
        currentStepLabel = stepLabel
        _active.value = true
    }

    fun isOpenFor(taskToken: String): Boolean = token == taskToken && _active.value

    fun close(reason: String = "") {
        token = null
        approvedPackage = null
        currentStepLabel = null
        _active.value = false
    }
}
