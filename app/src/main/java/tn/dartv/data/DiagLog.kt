package tn.dartv.data

import androidx.compose.runtime.mutableStateListOf

/** Journal des derniers évènements, affiché dans l'écran Diagnostic. À appeler depuis le thread principal. */
object DiagLog {
    data class Entry(val time: Long, val error: Boolean, val message: String)

    val entries = mutableStateListOf<Entry>()

    fun info(message: String) = add(false, message)
    fun error(message: String) = add(true, message)

    private fun add(error: Boolean, message: String) {
        entries.add(0, Entry(System.currentTimeMillis(), error, message))
        while (entries.size > 30) entries.removeAt(entries.lastIndex)
    }
}
