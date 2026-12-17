package com.example.engine

import com.example.model.DiagnosticLogEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

class DiagnosticLogBuffer(private val capacity: Int = 100) {
    private val lock = Any()
    private val entries = ArrayDeque<DiagnosticLogEntry>(capacity)
    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    fun add(message: String, timestampMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (entries.size >= capacity) {
                entries.removeFirst()
            }
            entries.addLast(DiagnosticLogEntry(timestampMs = timestampMs, message = message))
            _logs.value = entries.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _logs.value = emptyList()
        }
    }
}
