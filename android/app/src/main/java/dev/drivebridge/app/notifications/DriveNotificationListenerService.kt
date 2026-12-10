package dev.drivebridge.app.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import dev.drivebridge.app.DriveBridgeApp
import dev.drivebridge.app.settings.InfotainmentDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Live notification model captured from the phone via [DriveNotificationListenerService].
 * All fields come strictly from real [StatusBarNotification] payloads.
 */
data class CarNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val sender: String,
    val message: String,
    val timestampMs: Long,
    val appIcon: Bitmap?,
    val canDirectReply: Boolean,
    val canMarkAsRead: Boolean,
    val isSensitiveRedacted: Boolean = false,
)

internal data class NotificationActionHandles(
    val replyAction: PendingIntent?,
    val remoteInput: RemoteInput?,
    val markReadAction: PendingIntent?,
)

/**
 * Process-wide reactive bridge between [DriveNotificationListenerService] and the
 * DriveBridge Infotainment UI / Phone Dashboard.
 */
object NotificationBridge {
    private val _notifications = MutableStateFlow<List<CarNotification>>(emptyList())
    val notifications: StateFlow<List<CarNotification>> = _notifications.asStateFlow()

    private val _latestHeadsUp = MutableStateFlow<CarNotification?>(null)
    val latestHeadsUp: StateFlow<CarNotification?> = _latestHeadsUp.asStateFlow()

    private val _call = MutableStateFlow<CarCall?>(null)
    val call: StateFlow<CarCall?> = _call.asStateFlow()

    internal fun publishCall(call: CarCall?) {
        _call.value = call
    }

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val actionHandles = HashMap<String, NotificationActionHandles>()

    @Volatile
    private var serviceRef: DriveNotificationListenerService? = null

    private val otpKeywordsRegex = Regex(
        pattern = "(?i)(\\botp\\b|one[-\\s]?time|verification\\s+code|security\\s+code|passcode|auth\\s+code|2fa|cvv|pin\\s+code|رمز\\s*التحقق|كود\\s*التفعيل|رمز\\s*الأمان|كود\\s*التحقق|كلمة\\s*المرور\\s*المؤقتة|الرقم\\s*السري)",
    )
    private val standaloneCodeRegex = Regex("(?<!\\d)\\d{4,8}(?!\\d)")

    /**
     * Pure helper to detect OTP / sensitive banking verification alerts so they can be
     * hidden or redacted while driving.
     */
    fun isSensitiveOtpContent(title: String, body: String): Boolean {
        val combined = "$title $body"
        if (otpKeywordsRegex.containsMatchIn(combined)) return true
        val lower = combined.lowercase()
        val hasCodeHint = lower.contains("code") || lower.contains("verify") ||
            lower.contains("bank") || lower.contains("رمز") || lower.contains("كود") ||
            lower.contains("تأكيد") || lower.contains("بنك")
        return hasCodeHint && standaloneCodeRegex.containsMatchIn(combined)
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        return runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)
    }

    internal fun attachService(service: DriveNotificationListenerService) {
        serviceRef = service
        _isListenerConnected.value = true
    }

    internal fun detachService(service: DriveNotificationListenerService) {
        if (serviceRef === service) {
            serviceRef = null
            _isListenerConnected.value = false
            _call.value = null
        }
    }

    internal fun publishSnapshot(
        items: List<CarNotification>,
        handles: Map<String, NotificationActionHandles>,
        headsUpCandidate: CarNotification? = null,
    ) {
        synchronized(actionHandles) {
            actionHandles.clear()
            actionHandles.putAll(handles)
        }
        _notifications.value = items
        if (headsUpCandidate != null) {
            _latestHeadsUp.value = headsUpCandidate
        } else {
            val activeHeadsUp = _latestHeadsUp.value
            if (activeHeadsUp != null && items.none { it.key == activeHeadsUp.key }) {
                _latestHeadsUp.value = null
            }
        }
    }

    fun clearHeadsUp() {
        _latestHeadsUp.value = null
    }

    fun sendDirectReply(context: Context, key: String, replyText: String): Boolean {
        val text = replyText.trim()
        if (text.isEmpty()) return false
        val handle = synchronized(actionHandles) { actionHandles[key] } ?: return false
        val replyPi = handle.replyAction ?: return false
        val remoteInput = handle.remoteInput ?: return false

        return runCatching {
            val fillInIntent = Intent()
            val results = Bundle().apply {
                putCharSequence(remoteInput.resultKey, text)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillInIntent, results)
            replyPi.send(context, 0, fillInIntent)
            if (_latestHeadsUp.value?.key == key) {
                _latestHeadsUp.value = null
            }
            true
        }.getOrDefault(false)
    }

    fun markAsRead(context: Context, key: String): Boolean {
        val handle = synchronized(actionHandles) { actionHandles[key] }
        val sentRead = handle?.markReadAction?.let { pi ->
            runCatching {
                pi.send(context, 0, Intent())
                true
            }.getOrDefault(false)
        } ?: false
        dismiss(key)
        return sentRead
    }

    fun dismiss(key: String) {
        runCatching { serviceRef?.cancelNotification(key) }
        synchronized(actionHandles) { actionHandles.remove(key) }
        _notifications.value = _notifications.value.filterNot { it.key == key }
        if (_latestHeadsUp.value?.key == key) {
            _latestHeadsUp.value = null
        }
    }

    fun refreshNow() {
        serviceRef?.refreshActiveNotifications()
    }
}

/**
 * Android [NotificationListenerService] capturing real messaging & communication notifications
 * from the phone and supporting smartwatch-style two-way Direct Reply, Mark-as-Read, and Dismiss.
 */
class DriveNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val iconCache = HashMap<String, Bitmap?>()

    @Volatile
    private var allowedPackages: Set<String> = InfotainmentDefaults.DEFAULT_NOTIFICATION_PACKAGES

    @Volatile
    private var hideSensitiveOtp: Boolean = true

    override fun onCreate() {
        super.onCreate()
        val app = application as? DriveBridgeApp ?: return
        serviceScope.launch {
            app.settingsRepository.settingsFlow.collectLatest { settings ->
                allowedPackages = settings.allowedNotificationPackages
                hideSensitiveOtp = settings.hideSensitiveOtpNotifications
                refreshActiveNotifications()
            }
        }
    }

    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private val onPhoneState: (PhoneCallState.State) -> Unit = { s ->
        (application as? DriveBridgeApp)?.logger?.i("Call", "phone call state: $s")
        refreshActiveNotifications()
    }
    private var lastCallLog: String? = null
    private var phonePermissionLogged = false
    private var ringingKey: String? = null

    /**
     * The owner's way of driving: car call Bluetooth off (with it on the head unit takes the whole screen for its own
     * call page, hiding the map and Android Auto), the caller heard on the phone's speaker. So once a phone call is
     * answered while the car is linked and the car offers no call device, the speaker goes on by itself.
     */
    private fun autoSpeaker(call: CarCall?) {
        // Owner 2026-12-09 (items 20, 22): every call, answered here, on the phone, or dialled from the phone, once per call.
        // Samsung posts every call under the same notification key: forget it when the call ends, or only the first
        // call of the run got the speaker (owner round 4 log: 22:04 and 22:05, no "answered while linked" line).
        if (call == null) { ringingKey = null; return }
        if (call.ringing) return
        if (ringingKey == call.key) return
        ringingKey = call.key
        if (!dev.drivebridge.app.safety.CarAudioKeepAlive.running || CallControl.carSpeakerOn()) return
        val log = (application as? DriveBridgeApp)?.logger
        // The phone sets up the call's sound just after the answer; switching earlier is undone.
        // Owner 2026-12-10 (1.33.8 log 15:08:57): deciding from the devices the phone COULD use said "car call
        // Bluetooth is on" while the call sound sat on the earpiece (calls were not connected to the car; a watch or a
        // passing device in that list was enough). Now: where the call sound really is, once it has been set up.
        android.os.Handler(mainLooper).postDelayed({
            runCatching { CallControl.logButtons(this, call) }
            val dev = if (Build.VERSION.SDK_INT >= 31) audio?.communicationDevice else null
            val onBluetooth = dev != null && (dev.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                dev.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
            if (onBluetooth) log?.i("Call", "answered: call sound is on Bluetooth ${dev?.productName}, speaker left alone")
            else log?.i("Call", "answered while linked: phone speaker on = ${CallControl.setSpeaker(this, call, true)} (call sound was on ${dev?.productName ?: "-"} type ${dev?.type ?: "-"})")
        }, 1200)
    }

    /** Ringing → answered often changes no notification; the phone's sound mode does. */
    private val modeListener by lazy {
        AudioManager.OnModeChangedListener { mode ->
            val dev = if (Build.VERSION.SDK_INT >= 31) audio?.communicationDevice else null
            // Could it go to the car at all? A car with phone calls on lists a Bluetooth call device (type 7).
            val can = if (Build.VERSION.SDK_INT >= 31) audio?.availableCommunicationDevices?.joinToString { "${it.productName}/${it.type}" } else null
            (application as? DriveBridgeApp)?.logger?.i("Call", "sound mode $mode, call sound on ${dev?.productName ?: "-"} (type ${dev?.type ?: "-"}), could use: ${can ?: "-"}")
            refreshActiveNotifications()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (Build.VERSION.SDK_INT >= 31) runCatching { audio?.addOnModeChangedListener(mainExecutor, modeListener) }
        NotificationBridge.attachService(this)
        (application as? DriveBridgeApp)?.let { app ->
            app.logger.i("Notifications", "DriveNotificationListenerService connected")
            app.mediaController.refreshSessions()
        }
        refreshActiveNotifications()
    }

    companion object {
        val notifications: StateFlow<List<CarNotification>>
            get() = NotificationBridge.notifications

        val latestHeadsUp: StateFlow<CarNotification?>
            get() = NotificationBridge.latestHeadsUp

        val isConnected: StateFlow<Boolean>
            get() = NotificationBridge.isListenerConnected
    }

    override fun onListenerDisconnected() {
        if (Build.VERSION.SDK_INT >= 31) runCatching { audio?.removeOnModeChangedListener(modeListener) }
        NotificationBridge.detachService(this)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val item = convertNotification(sbn)?.first
        // Apps re-post the same notice (WhatsApp live location): pop up only when its text changes.
        val text = item?.let { "${it.sender}\u0000${it.message}" }
        val repeat = item != null && (shownText[item.key] == text ||
            (sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0 && item.key in shownText)
        if (item != null) shownText[item.key] = text!!
        refreshActiveNotifications(headsUpKey = item?.key?.takeUnless { repeat })
    }

    private val shownText = HashMap<String, String>()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn?.key?.let { shownText.remove(it) }
        refreshActiveNotifications()
    }

    override fun onDestroy() {
        PhoneCallState.stop(this)
        NotificationBridge.detachService(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    internal fun refreshActiveNotifications(headsUpKey: String? = null) {
        val raw = runCatching { activeNotifications }.getOrNull() ?: return
        val list = ArrayList<CarNotification>()
        val handles = HashMap<String, NotificationActionHandles>()
        var headsUp: CarNotification? = null

        val mode = audio?.mode ?: AudioManager.MODE_NORMAL
        // Started here too: the permission may be granted after the listener connected.
        PhoneCallState.start(this, mainExecutor, onPhoneState)
        val phone = PhoneCallState.state
        val calls = raw.mapNotNull { sbn -> CallControl.read(sbn, resolveAppIcon(sbn.packageName), mode) }.map { c ->
            // A SIM call: the phone's call state wins over the notification and the sound mode.
            if (CallControl.isPhoneCall(this, c)) when (phone) {
                PhoneCallState.State.RINGING -> c.copy(ringing = true)
                PhoneCallState.State.TALKING -> c.copy(ringing = false)
                // No call state (permission not given, or not reported yet): Samsung keeps the sound mode normal while a
                // SIM call rings and switches to "in call" once it is answered (owner log 2026-12-08 18:57:56 → 18:58:17,
                // no Answer button because ringing=false). A live SIM call in normal mode is ringing.
                else -> when (mode) {
                    AudioManager.MODE_NORMAL, AudioManager.MODE_RINGTONE -> c.copy(ringing = true)
                    AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> c.copy(ringing = false)
                    else -> c
                }
            } else c
        }
        if (calls.isNotEmpty() && phone == PhoneCallState.State.UNKNOWN && !PhoneCallState.allowed(this) && !phonePermissionLogged) {
            phonePermissionLogged = true
            (application as? DriveBridgeApp)?.logger?.w("Call", "phone call state not readable: READ_PHONE_STATE not granted; ringing is guessed from the sound mode")
        }
        val call = calls.firstOrNull { it.ringing } ?: calls.firstOrNull()
        // Which buttons the call notification really carries (owner 2026-12-03: Samsung shows Speaker once expanded).
        val buttons = call?.let { c -> raw.firstOrNull { it.key == c.key }?.notification?.actions?.joinToString(",") { a -> a.title?.toString().orEmpty() } }
        val seen = call?.let { "${it.packageName} ringing=${it.ringing} phone=$phone mode=$mode buttons=[$buttons] speaker=${it.speaker != null}" }
        if (seen != lastCallLog) {
            lastCallLog = seen
            (application as? DriveBridgeApp)?.logger?.i("Call", seen ?: "no call")
        }
        CallControl.keep(calls.map { it.key }.toSet())
        autoSpeaker(call)
        NotificationBridge.publishCall(call)

        raw.sortedByDescending { it.postTime }.forEach { sbn ->
            val converted = convertNotification(sbn) ?: return@forEach
            val (item, handle) = converted
            list.add(item)
            handles[item.key] = handle
            if (headsUpKey != null && item.key == headsUpKey && !item.isSensitiveRedacted) {
                headsUp = item
            }
        }

        NotificationBridge.publishSnapshot(
            items = list.take(25),
            handles = handles,
            headsUpCandidate = headsUp,
        )
    }

    private fun convertNotification(
        sbn: StatusBarNotification,
    ): Pair<CarNotification, NotificationActionHandles>? {
        val pkg = sbn.packageName ?: return null
        if (pkg == packageName) return null

        val notif = sbn.notification ?: return null
        // Skip ongoing foreground service notices and group summaries without body.
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
        if (sbn.isOngoing) return null
        // Calls have their own card.
        if (notif.category == Notification.CATEGORY_CALL) return null

        val allowed = allowedPackages
        if (pkg !in allowed) return null

        val extras = notif.extras ?: Bundle.EMPTY
        val sender = extractSender(extras)
        val body = extractBody(extras)
        if (sender.isBlank() && body.isBlank()) return null

        val isOtp = NotificationBridge.isSensitiveOtpContent(sender, body)
        if (hideSensitiveOtp && isOtp) {
            return null
        }

        val (replyPi, remoteInput, markReadPi) = extractActions(notif)
        val appLabel = resolveAppLabel(pkg)
        val icon = resolveAppIcon(pkg)

        val item = CarNotification(
            key = sbn.key,
            packageName = pkg,
            appName = appLabel,
            sender = sender.ifBlank { appLabel },
            message = body,
            timestampMs = sbn.postTime,
            appIcon = icon,
            canDirectReply = replyPi != null && remoteInput != null,
            canMarkAsRead = markReadPi != null,
            isSensitiveRedacted = false,
        )
        val handle = NotificationActionHandles(
            replyAction = replyPi,
            remoteInput = remoteInput,
            markReadAction = markReadPi,
        )
        return item to handle
    }

    private fun extractSender(extras: Bundle): String = MessageSpeech.sender(
        extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
        extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
    )

    private fun extractBody(extras: Bundle): String {
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        if (!bigText.isNullOrBlank()) return bigText
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (!text.isNullOrBlank()) return text
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lines != null && lines.isNotEmpty()) {
            return lines.last().toString().trim()
        }
        return ""
    }

    private fun extractActions(notif: Notification): Triple<PendingIntent?, RemoteInput?, PendingIntent?> {
        var replyPi: PendingIntent? = null
        var replyInput: RemoteInput? = null
        var markReadPi: PendingIntent? = null

        // Many messengers keep the reply on the watch or hidden (Android Auto) action list only.
        val actions = notif.actions.orEmpty().toList() +
            Notification.WearableExtender(notif).actions +
            runCatching {
                androidx.core.app.NotificationCompat.getInvisibleActions(notif).mapNotNull { a ->
                    val inputs = a.remoteInputs.orEmpty().map { r ->
                        RemoteInput.Builder(r.resultKey).setLabel(r.label).setAllowFreeFormInput(r.allowFreeFormInput).build()
                    }
                    Notification.Action.Builder(null, a.title, a.actionIntent).apply { inputs.forEach { addRemoteInput(it) } }.build()
                }
            }.getOrDefault(emptyList())
        for (action in actions) {
            val inputs = action.remoteInputs
            if (replyPi == null && inputs != null && inputs.any { it.allowFreeFormInput }) {
                replyPi = action.actionIntent
                replyInput = inputs.first { it.allowFreeFormInput }
                continue
            }
            val title = action.title?.toString()?.lowercase().orEmpty()
            if (markReadPi == null && (
                    title.contains("read") ||
                    title.contains("مقروء") ||
                    title.contains("قراءة")
                )
            ) {
                markReadPi = action.actionIntent
            }
        }
        return Triple(replyPi, replyInput, markReadPi)
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))
    }

    private fun resolveAppIcon(pkg: String): Bitmap? {
        synchronized(iconCache) {
            if (iconCache.containsKey(pkg)) return iconCache[pkg]
        }
        val bmp = runCatching {
            val drawable = packageManager.getApplicationIcon(pkg)
            drawableToBitmap(drawable, 96)
        }.getOrNull()
        synchronized(iconCache) {
            iconCache[pkg] = bmp
        }
        return bmp
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }
}
