package io.github.coppsary.skylight

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** Hears of notifications, calls and what plays, once the user allows it. */
class Listener : NotificationListenerService() {
    private val sessions by lazy { service<MediaSessionManager>(MEDIA_SESSION_SERVICE) }
    private val me by lazy { ComponentName(this, Listener::class.java) }
    private var players = listOf<MediaController>()
    /** The app of the call going on, with its notification. */
    private var call: Pair<String, JSONObject>? = null
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
    private val heard = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = tellMedia()
        override fun onMetadataChanged(data: MediaMetadata?) = tellMedia()
        override fun onSessionDestroyed() = tellMedia()
    }

    override fun onListenerConnected() {
        Host.listener = this
        try {
            sessions.addOnActiveSessionsChangedListener(changed, me, Host.main)
            follow(sessions.getActiveSessions(me))
        } catch (e: SecurityException) {
            Log.w("Skylight", "no media sessions", e)
        }
        call = activeNotifications.orEmpty().firstNotNullOfOrNull(::callOf)
        tellAll()
        // Android starts this one by itself, so the island can come back with it.
        if (IslandService.isWanted(this) && Host.island == null) IslandService.start(this)
    }

    override fun onListenerDisconnected() = gone()

    /** Before Android 7 this is all there is to hear of the end. */
    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        if (Host.listener != this) return
        sessions.removeOnActiveSessionsChangedListener(changed)
        players.forEach { it.unregisterCallback(heard) }
        players = listOf()
        Host.listener = null
    }

    fun tellAll() {
        Host.tell("apps", names().joinToString("\n"))
        tellMedia()
        tellCall()
    }

    private fun follow(all: List<MediaController>) {
        players.forEach { it.unregisterCallback(heard) }
        players = all
        players.forEach { it.registerCallback(heard, Host.main) }
        tellMedia()
    }

    fun tellMedia() {
        val all = JSONArray()
        for (player in players) {
            val data = player.metadata ?: continue
            val state = player.playbackState
            val text = { keys: Array<String> -> keys.firstNotNullOfOrNull { data.getText(it)?.toString()?.ifBlank { null } } ?: "" }
            val title = text(arrayOf(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
            val artist = text(arrayOf(
                MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
            ))
            val length = data.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0)
            val playing = state?.state in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING)
            all.put(JSONObject()
                .put("app", player.packageName)
                .put("title", title)
                .put("artist", artist)
                .put("length", length)
                .put("position", state?.let { position(it, length) } ?: 0)
                .put("seekable", (state?.actions ?: 0) and PlaybackState.ACTION_SEEK_TO != 0L)
                .put("playing", playing)
                .put("art", key(data, title)))
        }
        Host.tell("media", all.toString())
    }

    /** Where the song is now. Players tell where it was some time ago. */
    private fun position(state: PlaybackState, length: Long): Long {
        var at = state.position.coerceAtLeast(0)
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
            at += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        }
        return if (length > 0) at.coerceIn(0, length) else at.coerceAtLeast(0)
    }

    private fun bitmap(data: MediaMetadata): Bitmap? =
        data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: data.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: data.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    private fun address(data: MediaMetadata): String? =
        listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull(data::getString)

    /** Changes with the artwork, which often comes a little after the title. */
    private fun key(data: MediaMetadata, title: String): String {
        val art = bitmap(data) ?: return address(data)?.let { "$title $it" } ?: ""
        return "$title ${Host.bytes(Host.square(art, 8)).contentHashCode()}"
    }

    /** On a thread of the Rust side. */
    fun art(app: String): Bitmap? {
        val data = players.firstOrNull { it.packageName == app }?.metadata ?: return null
        bitmap(data)?.let { return it }
        // Artwork from the web is left alone: only the player should ask for it.
        val at = address(data)?.let(Uri::parse)?.takeIf { it.scheme == "content" || it.scheme == "android.resource" } ?: return null
        return contentResolver.openInputStream(at)?.use(BitmapFactory::decodeStream)
    }

    fun control(words: List<String>) {
        val player = players.firstOrNull { it.packageName == words.getOrNull(1) } ?: return
        val keys = player.transportControls
        when (words[0]) {
            "next" -> keys.skipToNext()
            "previous" -> keys.skipToPrevious()
            "seek" -> words.getOrNull(2)?.toLongOrNull()?.let(keys::seekTo)
            else -> {
                val on = player.playbackState?.state in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING)
                if (on) keys.pause() else keys.play()
            }
        }
    }

    /** Apps with a notification now, to choose from in the settings. */
    fun names(): List<String> =
        activeNotifications.orEmpty().filter(::counts).map { Host.label(it.packageName) }.filter { it.isNotEmpty() }.distinct()

    /** Something new for the user to read, not a player, a download or a group of others. */
    private fun counts(one: StatusBarNotification): Boolean {
        val it = one.notification
        val silent = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE
        return one.packageName != packageName && it.flags and silent == 0 &&
            it.category !in listOf(Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE) &&
            !it.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
    }

    /** What the last notification of an app opens, and which one it was. */
    private val leads = object : LinkedHashMap<String, StatusBarNotification>() {
        override fun removeEldestEntry(oldest: MutableMap.MutableEntry<String, StatusBarNotification>) = size > 40
    }

    /** Opens what the notification is about, such as one chat. False if that is not known. */
    fun follow(app: String): Boolean {
        val one = leads[app] ?: return false
        if (!send(one.notification.contentIntent)) return false
        if (one.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) runCatching { cancelNotification(one.key) }
        return true
    }

    private fun send(to: PendingIntent?): Boolean {
        to ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val how = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                to.send(this, 0, null, null, null, null, how.toBundle())
            } else {
                to.send()
            }
        }.onFailure { Log.w("Skylight", "could not open it", it) }.isSuccess
    }

    /** What the user lets Android show of this one before the device is unlocked. */
    private fun secret(one: StatusBarNotification, rank: Ranking?): Boolean {
        if (!Host.locked()) return false
        if (one.notification.visibility == Notification.VISIBILITY_SECRET) return true
        val here = rank?.lockscreenVisibilityOverride
        if (here == Notification.VISIBILITY_PRIVATE || here == Notification.VISIBILITY_SECRET) return true
        if (one.notification.visibility == Notification.VISIBILITY_PUBLIC) return false
        // Where Android does not tell, nothing is shown.
        return runCatching { Settings.Secure.getInt(contentResolver, "lock_screen_allow_private_notifications") }.getOrDefault(0) != 1
    }

    private val seen = object : LinkedHashMap<String, Unit>() {
        override fun removeEldestEntry(oldest: MutableMap.MutableEntry<String, Unit>) = size > 200
    }

    override fun onNotificationPosted(one: StatusBarNotification, order: RankingMap) {
        callOf(one)?.let {
            call = it
            return tellCall()
        }
        if (call?.first == one.key) {
            call = null
            tellCall()
        }
        if (!counts(one)) return
        val again = seen.put(one.key, Unit) != null && one.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
        val rank = Ranking()
        val known = order.getRanking(one.key, rank)
        @Suppress("DEPRECATION")
        val low = if (Build.VERSION.SDK_INT >= 24) {
            known && rank.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT
        } else {
            one.notification.priority < Notification.PRIORITY_DEFAULT
        }
        val hushed = known && !rank.matchesInterruptionFilter()
        val more = one.notification.extras
        val secret = secret(one, rank.takeIf { known })
        leads[one.packageName] = one
        if (one.notification.category == Notification.CATEGORY_MESSAGE) notes.edit().putString(CHAT, one.packageName).apply()
        Host.tell("notice", JSONObject()
            .put("app", one.packageName)
            .put("name", Host.label(one.packageName))
            .put("title", if (secret) "" else more.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
            .put("body", if (secret) "New message" else more.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "")
            .put("quiet", again || low || hushed)
            .put("chat", one.notification.category == Notification.CATEGORY_MESSAGE)
            .toString())
    }

    override fun onNotificationRemoved(one: StatusBarNotification) {
        seen.remove(one.key)
        if (call?.first == one.key) {
            call = null
            tellCall()
        }
    }

    /** A call that was answered. While it rings, the phone shows it itself. */
    private fun callOf(one: StatusBarNotification): Pair<String, JSONObject>? {
        val it = one.notification
        if (it.category != Notification.CATEGORY_CALL || one.packageName == packageName) return null
        val answered = it.extras.getInt("android.callType") == 2 || it.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        if (!answered) return null
        val now = System.currentTimeMillis()
        end = ending(it)
        val since = it.`when`.takeIf { w -> w in 1..now } ?: one.postTime
        return one.key to JSONObject()
            .put("app", one.packageName)
            .put("name", who(it).ifEmpty { Host.label(one.packageName) }.ifEmpty { one.packageName })
            .put("ends", end != null)
            .put("since", (since + 500) / 1000)
    }

    /** Ends the call going on. */
    private var end: PendingIntent? = null

    fun hangUp() = send(end)

    private fun who(it: Notification): String = it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()

    /** Android has a place for it since 12. Before that, only the word on the button tells. */
    @Suppress("DEPRECATION")
    private fun ending(it: Notification): PendingIntent? =
        it.extras.getParcelable("android.hangUpIntent")
            ?: it.actions?.firstOrNull { one -> one.title?.toString()?.trim()?.lowercase() in ENDS }?.actionIntent

    private val notes by lazy { getSharedPreferences("app", MODE_PRIVATE) }

    fun tellCall() {
        Host.tell("call", (call?.second ?: JSONObject()).toString())
    }

    companion object {
        private val ENDS = listOf("hang up", "end call", "end", "decline", "k\u1ebft th\u00fac", "k\u1ebft th\u00fac cu\u1ed9c g\u1ecdi", "g\u00e1c m\u00e1y")
        /** The app the last message came from. */
        const val CHAT = "last-chat"

        /** The user allowed it. */
        fun allowed(context: Context): Boolean {
            val all = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return all.split(":").any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
        }

        /** After an update or a crash some phones forget to start it again. */
        fun wake(context: Context) {
            if (Host.listener != null || !allowed(context)) return
            val me = ComponentName(context, Listener::class.java)
            if (Build.VERSION.SDK_INT >= 24) return requestRebind(me)
            val apps = context.packageManager
            for (state in listOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)) {
                apps.setComponentEnabledSetting(me, state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
