package io.github.coppsary.skylight

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Only a window of an accessibility service may lie over the status bar, where the camera is.
 * This one also hears which app comes to the front, for the island to make way. It cannot read
 * the screen.
 */
class OverCamera : AccessibilityService() {
    /** An app is open, as was told last. */
    private var over: Boolean? = null
    private val notes by lazy { getSharedPreferences("app", MODE_PRIVATE) }

    override fun onServiceConnected() {
        Host.overCamera = this
        // Android does not say what is open already, such as after an update of this app.
        if (over == null && notes.contains(OVER)) over = notes.getBoolean(OVER, false)
        val island = Host.island
        // During the start, this may be what the island waited for.
        val first = !notes.getBoolean("set-up", false) && Rival.ours(this) == true
        if (island != null) island.moveWindow() else if (first || IslandService.isWanted(this)) IslandService.start(this)
        if (island != null) tellOver()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        gone()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        if (Host.overCamera != this) return
        Host.overCamera = null
        if (over == true) Host.tell("over", "no")
        forget(this)
        Host.island?.moveWindow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        val what = event.className?.toString().orEmpty()
        // Only a part of a window: the home screen tells of its own search bar going
        // away, after the app is open already.
        if (event.contentChangeTypes != 0) return
        val now = when {
            // Its own pages are about the island, so it stays.
            app == packageName -> if (what.endsWith("Activity")) false else return
            app in homes() -> false
            // The notification shade, the lock screen and the keyboard lie over what is open.
            app == "android" || app == "com.android.systemui" || app == keyboard() -> return
            // A bubble or a small window of an app, not the app.
            what.startsWith("android.widget.") || what.startsWith("android.view.") -> return
            else -> true
        }
        if (now == over) return
        over = now
        notes.edit().putBoolean(OVER, now).apply()
        tellOver()
    }

    /** The island lies where one pulls it down, so it passes that on. */
    fun shade() = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    /** Tells the island whether an app is open, once that is known. */
    fun tellOver() {
        over?.let { Host.tell("over", if (it) "yes" else "no") }
    }

    private fun homes(): List<String> {
        val to = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val one = packageManager.resolveActivity(to, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        // With two of them and no choice made, it is Android that asks which one.
        if (one != null && one != "android") return listOf(one)
        // The settings have an empty one for the time before the device is unlocked.
        return packageManager.queryIntentActivities(to, 0).map { it.activityInfo.packageName } - "com.android.settings"
    }

    private fun keyboard() = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')

    override fun onInterrupt() {}

    companion object {
        private const val OVER = "over"

        /** Nothing is open after a restart of the device. */
        fun forget(context: Context) = context.getSharedPreferences("app", MODE_PRIVATE).edit().remove(OVER).apply()

        /** It is switched on, though it may not have started yet. */
        fun allowed(context: Context): Boolean {
            if (Host.overCamera != null) return true
            val all = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return all.split(':').any { ComponentName.unflattenFromString(it) == ComponentName(context, OverCamera::class.java) }
        }
    }
}
