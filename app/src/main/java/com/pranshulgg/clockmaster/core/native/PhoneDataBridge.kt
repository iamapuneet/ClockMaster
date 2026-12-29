package com.pranshulgg.clockmaster.core.native

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Reads SIM details, Contacts, and Call Logs strictly for local display & local snapshot diffing.
 */
class PhoneDataBridge(private val context: Context) {

    fun hasPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

    fun hasPhoneNumbersPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_PHONE_NUMBERS
            ) == PackageManager.PERMISSION_GRANTED || hasPhoneStatePermission()
        } else {
            hasPhoneStatePermission()
        }

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

    fun hasSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED

    fun getPermissionStatuses(): Map<String, Any> {
        val phoneState = hasPhoneStatePermission()
        val phoneNumbers = hasPhoneNumbersPermission()
        val contacts = hasContactsPermission()
        val callLog = hasCallLogPermission()
        val sms = hasSmsPermission()
        return mapOf(
            "phoneState" to phoneState,
            "phoneNumbers" to phoneNumbers,
            "contacts" to contacts,
            "callLog" to callLog,
            "sms" to sms,
            "allGranted" to (phoneState && contacts && callLog && sms)
        )
    }

    fun requiredPermissions(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            perms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        return perms.toTypedArray()
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    fun getSimDetails(): List<Map<String, Any?>> {
        if (!hasPhoneStatePermission()) {
            throw SecurityException("READ_PHONE_STATE permission not granted")
        }

        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val subManager =
            context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

        val results = mutableListOf<Map<String, Any?>>()

        val activeList: List<SubscriptionInfo> = try {
            subManager?.activeSubscriptionInfoList ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val defaultDataSubId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            SubscriptionManager.getDefaultDataSubscriptionId()
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        val defaultVoiceSubId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            SubscriptionManager.getDefaultVoiceSubscriptionId()
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        val defaultSmsSubId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            SubscriptionManager.getDefaultSmsSubscriptionId()
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }

        if (activeList.isNotEmpty()) {
            for (info in activeList) {
                val slotTm = try {
                    telephony?.createForSubscriptionId(info.subscriptionId) ?: telephony
                } catch (_: Exception) {
                    telephony
                }

                val phoneNumber = resolvePhoneNumber(subManager, info, slotTm)
                val mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.mccString ?: ""
                } else {
                    @Suppress("DEPRECATION")
                    info.mcc.takeIf { it > 0 }?.toString() ?: ""
                }
                val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.mncString ?: ""
                } else {
                    @Suppress("DEPRECATION")
                    info.mnc.takeIf { it > 0 }?.toString() ?: ""
                }

                val simStateCode = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        telephony?.getSimState(info.simSlotIndex) ?: TelephonyManager.SIM_STATE_UNKNOWN
                    } else {
                        telephony?.simState ?: TelephonyManager.SIM_STATE_UNKNOWN
                    }
                } catch (_: Exception) {
                    TelephonyManager.SIM_STATE_UNKNOWN
                }

                val networkType = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        networkTypeName(slotTm?.dataNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN)
                    } else {
                        @Suppress("DEPRECATION")
                        networkTypeName(slotTm?.networkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN)
                    }
                } catch (_: SecurityException) {
                    "Restricted"
                } catch (_: Exception) {
                    "Unknown"
                }

                results.add(
                    mapOf(
                        "subscriptionId" to info.subscriptionId,
                        "slotIndex" to (info.simSlotIndex + 1),
                        "carrierName" to (info.carrierName?.toString() ?: ""),
                        "displayName" to (info.displayName?.toString() ?: ""),
                        "countryIso" to (info.countryIso ?: ""),
                        "phoneNumber" to phoneNumber,
                        "mcc" to mcc,
                        "mnc" to mnc,
                        "dataRoaming" to (info.dataRoaming == SubscriptionManager.DATA_ROAMING_ENABLE),
                        "simState" to simStateName(simStateCode),
                        "networkType" to networkType,
                        "networkOperatorName" to (slotTm?.networkOperatorName ?: ""),
                        "isDefaultData" to (info.subscriptionId == defaultDataSubId),
                        "isDefaultVoice" to (info.subscriptionId == defaultVoiceSubId),
                        "isDefaultSms" to (info.subscriptionId == defaultSmsSubId)
                    )
                )
            }
        } else if (telephony != null) {
            // Fallback when SubscriptionManager returns empty (e.g., single SIM or no active sub)
            val simStateCode = try {
                telephony.simState
            } catch (_: Exception) {
                TelephonyManager.SIM_STATE_UNKNOWN
            }
            val operatorName = telephony.simOperatorName?.takeIf { it.isNotBlank() }
                ?: telephony.networkOperatorName
                ?: ""
            val operatorCode = telephony.simOperator ?: ""
            val mcc = if (operatorCode.length >= 3) operatorCode.substring(0, 3) else ""
            val mnc = if (operatorCode.length > 3) operatorCode.substring(3) else ""
            val line1 = try {
                if (hasPhoneNumbersPermission()) telephony.line1Number ?: "" else ""
            } catch (_: Exception) {
                ""
            }
            val networkType = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    networkTypeName(telephony.dataNetworkType)
                } else {
                    @Suppress("DEPRECATION")
                    networkTypeName(telephony.networkType)
                }
            } catch (_: Exception) {
                "Unknown"
            }

            results.add(
                mapOf(
                    "subscriptionId" to -1,
                    "slotIndex" to 1,
                    "carrierName" to operatorName,
                    "displayName" to (operatorName.ifBlank { "SIM 1" }),
                    "countryIso" to (telephony.simCountryIso ?: ""),
                    "phoneNumber" to line1,
                    "mcc" to mcc,
                    "mnc" to mnc,
                    "dataRoaming" to telephony.isNetworkRoaming,
                    "simState" to simStateName(simStateCode),
                    "networkType" to networkType,
                    "networkOperatorName" to (telephony.networkOperatorName ?: ""),
                    "isDefaultData" to true,
                    "isDefaultVoice" to true,
                    "isDefaultSms" to true
                )
            )
        }

        return results.sortedBy { (it["slotIndex"] as? Int) ?: 0 }
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun resolvePhoneNumber(
        subManager: SubscriptionManager?,
        info: SubscriptionInfo,
        slotTm: TelephonyManager?
    ): String {
        if (!hasPhoneNumbersPermission()) return ""
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && subManager != null) {
                val num = subManager.getPhoneNumber(info.subscriptionId)
                if (!num.isNullOrBlank()) return num
            }
        } catch (_: Exception) {
        }
        try {
            @Suppress("DEPRECATION")
            val num = info.number
            if (!num.isNullOrBlank()) return num
        } catch (_: Exception) {
        }
        try {
            @Suppress("DEPRECATION")
            val num = slotTm?.line1Number
            if (!num.isNullOrBlank()) return num
        } catch (_: Exception) {
        }
        return ""
    }

    fun getContacts(): List<Map<String, Any?>> {
        if (!hasContactsPermission()) {
            throw SecurityException("READ_CONTACTS permission not granted")
        }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED,
            ContactsContract.CommonDataKinds.Phone.LAST_TIME_CONTACTED
        )

        val contacts = mutableListOf<Map<String, Any?>>()
        val seenKeys = HashSet<String>()

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val normIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
            val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
            val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
            val timesIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED)
            val lastIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LAST_TIME_CONTACTED)

            while (cursor.moveToNext()) {
                val contactId = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)?.trim() ?: ""
                val number = (if (numIdx >= 0) cursor.getString(numIdx) else null)?.trim() ?: ""
                val normalized = (if (normIdx >= 0) cursor.getString(normIdx) else null)?.trim()
                    ?: number.replace(Regex("[\\s\\-()]+"), "")

                if (number.isBlank()) continue
                val dedupeKey = "$contactId::$normalized"
                if (!seenKeys.add(dedupeKey)) continue

                val typeInt = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                    context.resources,
                    typeInt,
                    customLabel
                ).toString()

                val timesContacted = if (timesIdx >= 0) cursor.getInt(timesIdx) else 0
                val lastTimeContacted = if (lastIdx >= 0) cursor.getLong(lastIdx) else 0L

                contacts.add(
                    mapOf(
                        "contactId" to contactId.toString(),
                        "name" to name.ifBlank { number },
                        "phoneNumber" to number,
                        "normalizedNumber" to normalized,
                        "typeLabel" to typeLabel,
                        "timesContacted" to timesContacted,
                        "lastTimeContactedMs" to lastTimeContacted
                    )
                )
            }
        }

        return contacts
    }

    fun getCallLogs(limit: Int = 500): List<Map<String, Any?>> {
        if (!hasCallLogPermission()) {
            throw SecurityException("READ_CALL_LOG permission not granted")
        }

        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID
        )

        val logs = mutableListOf<Map<String, Any?>>()
        val safeLimit = limit.coerceIn(1, 2000)

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
            val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
            val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
            val acctIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)

            while (cursor.moveToNext() && logs.size < safeLimit) {
                val id = if (idIdx >= 0) cursor.getLong(idIdx).toString() else ""
                val number = (if (numIdx >= 0) cursor.getString(numIdx) else null)?.trim() ?: ""
                val cachedName = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)?.trim() ?: ""
                val typeCode = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                val dateMs = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                val duration = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                val accountId = (if (acctIdx >= 0) cursor.getString(acctIdx) else null) ?: ""

                logs.add(
                    mapOf(
                        "id" to id,
                        "number" to number.ifBlank { "Unknown" },
                        "cachedName" to cachedName,
                        "type" to callTypeName(typeCode),
                        "dateMs" to dateMs,
                        "durationSeconds" to duration,
                        "phoneAccountId" to accountId
                    )
                )
            }
        }

        return logs
    }

    fun getSmsMessages(limit: Int = 500): List<Map<String, Any?>> {
        if (!hasSmsPermission()) {
            throw SecurityException("READ_SMS permission not granted")
        }

        val projection = mutableListOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.TYPE,
            Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT,
            Telephony.Sms.READ
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            projection.add(Telephony.Sms.SUBSCRIPTION_ID)
        }

        val messages = mutableListOf<Map<String, Any?>>()
        val safeLimit = limit.coerceIn(1, 2000)

        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection.toTypedArray(),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val dateSentIdx = cursor.getColumnIndex(Telephony.Sms.DATE_SENT)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val subIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                    cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
                } else {
                    -1
                }

                while (cursor.moveToNext() && messages.size < safeLimit) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx).toString() else ""
                    val threadId = if (threadIdx >= 0) cursor.getLong(threadIdx).toString() else ""
                    val address = (if (addrIdx >= 0) cursor.getString(addrIdx) else null)?.trim() ?: ""
                    val body = (if (bodyIdx >= 0) cursor.getString(bodyIdx) else null) ?: ""
                    val typeCode = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val dateMs = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val dateSentMs = if (dateSentIdx >= 0) cursor.getLong(dateSentIdx) else 0L
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1

                    messages.add(
                        mapOf(
                            "id" to id,
                            "threadId" to threadId,
                            "address" to address.ifBlank { "Unknown" },
                            "body" to body,
                            "type" to smsTypeName(typeCode),
                            "dateMs" to dateMs,
                            "dateSentMs" to dateSentMs,
                            "isRead" to isRead,
                            "subscriptionId" to subId
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            throw RuntimeException("Failed to read SMS messages: ${e.message}", e)
        }

        return messages
    }

    private fun smsTypeName(typeCode: Int): String {
        return when (typeCode) {
            Telephony.Sms.MESSAGE_TYPE_INBOX -> "inbox"
            Telephony.Sms.MESSAGE_TYPE_SENT -> "sent"
            Telephony.Sms.MESSAGE_TYPE_DRAFT -> "draft"
            Telephony.Sms.MESSAGE_TYPE_OUTBOX -> "outbox"
            Telephony.Sms.MESSAGE_TYPE_FAILED -> "failed"
            Telephony.Sms.MESSAGE_TYPE_QUEUED -> "queued"
            else -> "other"
        }
    }

    private fun callTypeName(typeCode: Int): String {
        return when (typeCode) {
            CallLog.Calls.INCOMING_TYPE -> "incoming"
            CallLog.Calls.OUTGOING_TYPE -> "outgoing"
            CallLog.Calls.MISSED_TYPE -> "missed"
            CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
            CallLog.Calls.REJECTED_TYPE -> "rejected"
            CallLog.Calls.BLOCKED_TYPE -> "blocked"
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> "answered_externally"
            else -> "other"
        }
    }

    private fun simStateName(state: Int): String {
        return when (state) {
            TelephonyManager.SIM_STATE_READY -> "Ready"
            TelephonyManager.SIM_STATE_ABSENT -> "Absent"
            TelephonyManager.SIM_STATE_PIN_REQUIRED -> "PIN Required"
            TelephonyManager.SIM_STATE_PUK_REQUIRED -> "PUK Required"
            TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "Network Locked"
            TelephonyManager.SIM_STATE_NOT_READY -> "Not Ready"
            TelephonyManager.SIM_STATE_PERM_DISABLED -> "Disabled"
            TelephonyManager.SIM_STATE_CARD_IO_ERROR -> "IO Error"
            TelephonyManager.SIM_STATE_CARD_RESTRICTED -> "Restricted"
            else -> "Unknown"
        }
    }

    private fun networkTypeName(type: Int): String {
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA -> "3G HSPA"
            TelephonyManager.NETWORK_TYPE_UMTS -> "3G UMTS"
            TelephonyManager.NETWORK_TYPE_EDGE -> "2G EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS -> "2G GPRS"
            TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_EVDO_0,
            TelephonyManager.NETWORK_TYPE_EVDO_A,
            TelephonyManager.NETWORK_TYPE_EVDO_B -> "3G CDMA"
            TelephonyManager.NETWORK_TYPE_IWLAN -> "Wi-Fi Calling"
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "Unknown"
            else -> "Mobile ($type)"
        }
    }
}

