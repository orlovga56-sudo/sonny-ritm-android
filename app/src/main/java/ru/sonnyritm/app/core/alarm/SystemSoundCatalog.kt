package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log

data class SystemSoundOption(
    val uri: String,
    val title: String,
)

/**
 * Read-only view of the alarm sounds installed on the device. The system
 * picker is still offered because some vendors hide extra sounds there.
 */
object SystemSoundCatalog {
    private const val TAG = "SystemSoundCatalog"

    fun alarmSounds(context: Context, limit: Int = 24): List<SystemSoundOption> = runCatching {
        val manager = RingtoneManager(context).apply {
            setType(RingtoneManager.TYPE_ALARM)
        }
        val cursor = manager.cursor
        val result = LinkedHashMap<String, SystemSoundOption>()
        cursor.use {
            while (it.moveToNext() && result.size < limit) {
                val uri = manager.getRingtoneUri(it.position) ?: continue
                val title = runCatching { manager.getRingtone(it.position)?.getTitle(context) }.getOrNull()
                    ?: continue
                if (title.isBlank()) continue
                result[uri.toString()] = SystemSoundOption(uri.toString(), title)
            }
        }
        result.values.toList()
    }.onFailure {
        Log.w(TAG, "Cannot read system alarm sounds", it)
    }.getOrDefault(emptyList())

    fun pickerIntent(title: String = "Мелодия будильника"): Intent =
        Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)
        }

    fun title(context: Context, uriString: String): String? = runCatching {
        val uri = Uri.parse(uriString)
        RingtoneManager.getRingtone(context, uri)?.getTitle(context)
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Human-readable file name for a user-chosen SAF document. */
    fun userFileName(context: Context, uriString: String): String? = runCatching {
        val uri = Uri.parse(uriString)
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
