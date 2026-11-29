package tn.dartv.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Certains serveurs Xtream écrivent l'heure locale dans l'horodatage comme si c'était l'heure
 * universelle : un match à 17:30 (heure de Paris) arrive avec un horodatage de 17:30 UTC,
 * soit 18:30 à Paris. L'heure en texte (« 2026-11-29 17:30:00 », dans le fuseau du serveur)
 * est juste : quand l'écart entre les deux vaut exactement le décalage du fuseau, on la prend.
 */
object EpgTime {
    fun fix(timestampMs: Long, text: String, serverZone: TimeZone?): Long {
        if (serverZone == null || text.isBlank()) return timestampMs
        val local = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = serverZone }.parse(text.trim())!!.time
        }.getOrNull() ?: return timestampMs
        val offset = serverZone.getOffset(local).toLong()
        return if (offset != 0L && timestampMs - local == offset) local else timestampMs
    }
}
