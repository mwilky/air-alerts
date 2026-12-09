package com.mwilky.airalerts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

/** Whether a display name is saved in Contacts and/or starred. [saved] is null without Contacts access. */
internal data class ContactMatch(val saved: Boolean?, val favourite: Boolean)

/**
 * Contacts lookups by display name. Calls and notifications only carry the
 * name the phone shows, so that's what rules, favourites and saved contacts are matched on; two
 * contacts sharing a name count as one.
 */
internal object Contacts {
    fun hasAccess(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Looks up saved and favourite status in one query. Returns `saved = null` without Contacts access. */
    fun lookup(context: Context, name: String): ContactMatch {
        if (!hasAccess(context)) return ContactMatch(saved = null, favourite = false)
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ContactMatch(saved = false, favourite = false)
        return runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.STARRED),
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} = ? COLLATE NOCASE",
                arrayOf(trimmed),
                null
            )?.use { cursor ->
                var saved = false
                var favourite = false
                while (cursor.moveToNext()) {
                    saved = true
                    if (cursor.getInt(0) != 0) {
                        favourite = true
                        break
                    }
                }
                ContactMatch(saved = saved, favourite = favourite)
            }
        }.getOrNull() ?: ContactMatch(saved = false, favourite = false)
    }

    /** The display name of a contact picked with the system picker, which needs no permission. */
    fun pickedName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
