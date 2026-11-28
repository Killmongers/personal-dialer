package com.swastik.dialer.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.swastik.dialer.core.ContactMatchCandidate
import com.swastik.dialer.core.PhoneFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class RecentCallType {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
}

data class RecentCallEntry(
    val id: Long,
    val number: String,
    val displayName: String,
    val photoUri: String?,
    val type: RecentCallType,
    val timestampMs: Long,
    val durationSec: Long,
    val simSlotLabel: String?,
)

data class CallingAccountInfo(
    val handle: PhoneAccountHandle,
    val label: String,
)

class DialerRepository(private val context: Context) {
    suspend fun loadContacts(): List<ContactMatchCandidate> = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return@withContext emptyList()

        val contacts = ArrayList<ContactMatchCandidate>()
        val seenPairs = HashSet<String>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.STARRED,
            ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED,
        )

        val sortOrder = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                sortOrder,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val customLabelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
                val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                val countIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED)

                while (cursor.moveToNext()) {
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    if (number.isEmpty()) continue
                    val contactId = cursor.getLong(idIdx)
                    val normalized = PhoneFormatter.normalizeDigits(number)
                    val key = "$contactId:${normalized.ifEmpty { number }}"
                    if (!seenPairs.add(key)) continue

                    val name = cursor.getString(nameIdx)?.trim().orEmpty().ifEmpty { number }
                    val phoneType = cursor.getInt(typeIdx)
                    val customLabel = cursor.getString(customLabelIdx)
                    val typeLabel = ContactsContract.CommonDataKinds.Phone
                        .getTypeLabel(context.resources, phoneType, customLabel)
                        .toString()

                    contacts.add(
                        ContactMatchCandidate(
                            id = contactId,
                            name = name,
                            phoneNumber = number,
                            typeLabel = typeLabel,
                            photoUri = cursor.getString(photoIdx),
                            isFavorite = cursor.getInt(starIdx) == 1,
                            timesContacted = cursor.getInt(countIdx),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
        }

        contacts
    }

    suspend fun loadRecentCalls(
        contacts: List<ContactMatchCandidate>,
        limit: Int = 200,
    ): List<RecentCallEntry> = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_CALL_LOG)) return@withContext emptyList()

        val contactByTail = HashMap<String, ContactMatchCandidate>()
        for (c in contacts) {
            val digits = PhoneFormatter.normalizeDigits(c.phoneNumber)
            if (digits.length >= 7) {
                contactByTail.putIfAbsent(digits.takeLast(10), c)
            }
        }

        val simLabelsById = loadCallingAccounts().associate { it.handle.id to it.label }
        val recents = ArrayList<RecentCallEntry>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID,
        )

        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val accIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)

                while (cursor.moveToNext() && recents.size < limit) {
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    val tail = PhoneFormatter.normalizeDigits(number).takeLast(10)
                    val matched = if (tail.isNotEmpty()) contactByTail[tail] else null
                    val cachedName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val displayName = when {
                        cachedName.isNotEmpty() -> cachedName
                        matched != null -> matched.name
                        number.isNotEmpty() -> number
                        else -> "Private number"
                    }

                    val mappedType = when (cursor.getInt(typeIdx)) {
                        CallLog.Calls.INCOMING_TYPE -> RecentCallType.INCOMING
                        CallLog.Calls.OUTGOING_TYPE -> RecentCallType.OUTGOING
                        CallLog.Calls.MISSED_TYPE -> RecentCallType.MISSED
                        CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE -> RecentCallType.REJECTED
                        else -> RecentCallType.INCOMING
                    }

                    val accountId = if (accIdx >= 0) cursor.getString(accIdx) else null
                    recents.add(
                        RecentCallEntry(
                            id = cursor.getLong(idIdx),
                            number = number,
                            displayName = displayName,
                            photoUri = matched?.photoUri,
                            type = mappedType,
                            timestampMs = cursor.getLong(dateIdx),
                            durationSec = cursor.getLong(durIdx),
                            simSlotLabel = accountId?.let { simLabelsById[it] },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
        }

        recents
    }

    fun loadCallingAccounts(): List<CallingAccountInfo> {
        if (!hasPermission(Manifest.permission.READ_PHONE_STATE)) return emptyList()
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return emptyList()
        return try {
            telecom.callCapablePhoneAccounts.mapIndexed { idx, handle ->
                val account = telecom.getPhoneAccount(handle)
                val label = account?.label?.toString()?.takeIf { it.isNotBlank() } ?: "SIM ${idx + 1}"
                CallingAccountInfo(handle = handle, label = label)
            }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun toggleFavorite(contactId: Long, starred: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.WRITE_CONTACTS)) return@withContext false
        return@withContext try {
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteCallLogEntry(callLogId: Long): Boolean = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.WRITE_CALL_LOG)) return@withContext false
        return@withContext try {
            val uri = ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, callLogId)
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
