package com.example.kayara

import java.text.SimpleDateFormat
import java.util.Locale

data class StudentOrganizationActivity(val id: String, val title: String, val date: String, val time: String, val location: String) {
    fun startsAt(): Long? {
        for (locale in listOf(Locale.getDefault(), Locale.ENGLISH).distinct()) {
            val parser = SimpleDateFormat("MMMM dd, yyyy h:mm a", locale).apply { isLenient = false }
            val position = java.text.ParsePosition(0)
            val value = "$date $time"
            val parsed = parser.parse(value, position)
            if (parsed != null && position.index == value.length) return parsed.time
        }
        return null
    }
    companion object {
        fun upcoming(records: List<StudentOrganizationActivity>, now: Long): StudentOrganizationActivity? = records
            .mapNotNull { record -> record.startsAt()?.takeIf { it >= now }?.let { it to record } }
            .minByOrNull { it.first }?.second
    }
}
