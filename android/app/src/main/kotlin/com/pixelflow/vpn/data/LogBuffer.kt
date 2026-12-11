package com.pixelflow.vpn.data

import com.pixelflow.vpn.model.LogEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LogBuffer {
    private const val MAX_LOGS = 500
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lock = Any()
    private val entries = ArrayDeque<LogEntry>(MAX_LOGS)

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    fun add(level: String, message: String) {
        val ts = synchronized(timeFmt) { timeFmt.format(Date()) }
        val entry = LogEntry(timestamp = ts, level = level.uppercase(Locale.US), message = message)
        synchronized(lock) {
            if (entries.size >= MAX_LOGS) {
                entries.removeFirst()
            }
            entries.addLast(entry)
            _logs.value = entries.toList()
        }
    }

    fun info(message: String) = add("INFO", message)
    fun warn(message: String) = add("WARN", message)
    fun error(message: String) = add("ERROR", message)

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _logs.value = emptyList()
        }
    }
}
