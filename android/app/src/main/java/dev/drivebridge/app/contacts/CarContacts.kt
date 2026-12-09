package dev.drivebridge.app.contacts

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

data class CarContact(val name: String, val number: String, val label: String, val starred: Boolean)

/** The phone's own contacts (read live, never copied or sent anywhere) and placing a call. */
object CarContacts {
    fun canRead(context: Context) = granted(context, Manifest.permission.READ_CONTACTS)
    fun canCall(context: Context) = granted(context, Manifest.permission.CALL_PHONE)
    fun canReadSims(context: Context) = granted(context, Manifest.permission.READ_PHONE_STATE)

    private fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Favourites first, then by name. Blocking. */
    fun load(context: Context): List<CarContact> {
        if (!canRead(context)) return emptyList()
        val out = LinkedHashMap<String, CarContact>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED),
            null, null, "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(1)?.trim().orEmpty()
                if (number.isEmpty()) continue
                val name = c.getString(0)?.trim().orEmpty().ifEmpty { number }
                // The same number saved by the SIM, Google and WhatsApp is one entry.
                val key = name + "|" + digits(number).takeLast(10)
                if (key !in out) out[key] = CarContact(name, number, Phone.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString(), c.getInt(4) == 1)
            }
        }
        return out.values.toList()
    }

    /** Name match that forgives Arabic spelling variants, or any run of the number's digits. */
    fun filter(all: List<CarContact>, query: String): List<CarContact> {
        val q = fold(query.trim())
        if (q.isEmpty()) return all
        val d = digits(query)
        return all.filter { c ->
            fold(c.name).let { n -> n.startsWith(q) || n.contains(" $q") || n.contains(q) } || (d.length >= 3 && digits(c.number).contains(d))
        }.sortedByDescending { fold(it.name).startsWith(q) }
    }

    internal fun digits(s: String): String = buildString {
        for (ch in s) when (ch) {
            in '0'..'9' -> append(ch)
            in '٠'..'٩' -> append('0' + (ch - '٠'))
        }
    }

    internal fun fold(s: String): String = buildString {
        for (ch in s.lowercase()) when (ch) {
            'أ', 'إ', 'آ', 'ٱ' -> append('ا')
            'ى', 'ئ' -> append('ي')
            'ة' -> append('ه')
            'ؤ' -> append('و')
            in 'ً'..'ْ', 'ـ' -> Unit // vowel marks, stretching
            else -> append(ch)
        }
    }

    /** Calls through the phone's own dialer, on [sim] when given. False when not allowed. */
    @SuppressLint("MissingPermission")
    fun call(context: Context, number: String, sim: android.telecom.PhoneAccountHandle? = null): Boolean {
        if (!canCall(context) || number.isBlank()) return false
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
        val extras = sim?.let { android.os.Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }
        return runCatching { tm.placeCall(Uri.fromParts("tel", number, null), extras) }.isSuccess
            .also { if (it && sim != null) prefs(context).edit().putString(simKey(number), sim.id).apply() }
    }

    /** The SIMs that can call, with the phone's own names (needs READ_PHONE_STATE; empty without it). Owner 2026-12-09. */
    @SuppressLint("MissingPermission")
    fun sims(context: Context): List<Pair<android.telecom.PhoneAccountHandle, String>> {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        val telecom = runCatching { tm.callCapablePhoneAccounts.map { h -> h to (tm.getPhoneAccount(h)?.label?.toString()?.takeIf { it.isNotBlank() } ?: h.id) } }
        // Owner 2026-12-09 (log 17:30:16): Telecom gave 0 SIMs with the permission granted. Second source: the active SIM cards.
        val subs = if (telecom.getOrNull().orEmpty().size >= 2 || android.os.Build.VERSION.SDK_INT < 30) Result.success(emptyList()) else runCatching {
            val sm = context.getSystemService(android.telephony.SubscriptionManager::class.java)
            val phone = context.getSystemService(android.telephony.TelephonyManager::class.java)
            sm.activeSubscriptionInfoList.orEmpty().mapNotNull { info ->
                val h = phone.createForSubscriptionId(info.subscriptionId).phoneAccountHandle ?: return@mapNotNull null
                h to (info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: "SIM ${info.simSlotIndex + 1}")
            }
        }
        simNote = "telecom ${telecom.fold({ "${it.size}" }, { it.toString() })}, sim cards ${subs.fold({ "${it.size}" }, { it.toString() })}"
        // The two sources may name the same SIM differently: take the longer list, never both.
        return listOf(telecom.getOrNull().orEmpty(), subs.getOrNull().orEmpty()).maxBy { it.size }
    }

    /** Where the last [sims] answer came from, for the log. */
    @Volatile var simNote = ""
        private set

    /** The SIM last used for this number (by its last 9 digits), if any. */
    fun lastSim(context: Context, number: String): String? = prefs(context).getString(simKey(number), null)

    private fun simKey(number: String) = "sim_" + digits(number).takeLast(9)
    private fun prefs(context: Context) = context.getSharedPreferences("car_calls", Context.MODE_PRIVATE)
}
