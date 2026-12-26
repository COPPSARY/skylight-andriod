package io.github.coppsary.skylight

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout

/** What the app may do, and the switch for the island. */
class MainActivity : Sheet() {
    private class Wish(
        val title: String, val why: String, val needed: Boolean = false, val has: () -> Boolean?, val ask: () -> Unit,
        /** Where Android has the switch to turn it off again. Asking for what is there already does nothing. */
        val off: () -> Unit = ask,
    )

    /** Too little memory for windows over other apps, says Android. */
    private val small by lazy { Compat.refusesOverlays(this) }

    private val wishes by lazy {
        listOfNotNull(
            if (Build.VERSION.SDK_INT >= 23 && !small) Wish("Show over other apps", "The island is a window on top of the others.", needed = true,
                { Compat.mayOverlay(this) },
                { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) else null,
            Wish("Read notifications", "For music, calls, and messages from the apps you choose. Synced lyrics send the title and artist to a lyrics service; you can turn that off in Settings.", false,
                { Listener.allowed(this) },
                // Android 5.0 has the page, but no name for it yet.
                ::askNews),
            if (Build.VERSION.SDK_INT >= 31) Wish("Bluetooth devices", "Shows earbuds and other devices when they connect.", false,
                { granted(Manifest.permission.BLUETOOTH_CONNECT) },
                { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1) },
                { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) else null,
            if (Build.VERSION.SDK_INT >= 33) Wish("Its own notification", "A quiet one, with a button that stops the island.", false,
                { granted(Manifest.permission.POST_NOTIFICATIONS) },
                { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2) },
                { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) else null,
            Wish(if (Compat.plainOver) "Hide while an app is open" else "Sit at the top, and hide over apps",
                (if (small) "This device has little memory, and shows windows over other apps only this way. " else "") +
                    // Older ones let every window lie there.
                    (if (Compat.plainOver) "Puts the island away while you use an app. " else "Puts the island in the status bar, and away while you use an app. ") +
                    "Android calls it an accessibility service: it hears which app you open, but cannot read the screen.", small,
                { OverCamera.allowed(this) },
                ::askTop),
            if (Build.VERSION.SDK_INT >= 23) Wish("Keep running", "Asks Android not to put the island to sleep.", false,
                { Compat.kept(this) },
                { open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true) },
                { open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, false) }) else null,
            Wish("Messages show twice?", "Android puts its own pop-up under the island, and no app can turn that off for you. Tap here, then turn off the pop-up of your chat app (\u201cPop-up\u201d or \u201cPop on screen\u201d). It still shows on the island.", false,
                { null }, ::askPopups),
            if (Makers.strict) Wish("Start by itself", "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} stops apps in the background. Allow Skylight there if the island goes away.", false,
                { null },
                { if (!Makers.open(this)) open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) else null,
        )
    }

    /** One thing to allow, on a page of its own at the start. */
    private class Step(
        val name: String, val scene: Scene, val title: String, val why: String, val how: String, val press: String,
        val needed: Boolean, val has: () -> Boolean, val ask: () -> Unit,
        /** Android may refuse this one to an app that is not from a store. */
        val guarded: Boolean = false,
    )

    private val steps by lazy {
        listOfNotNull(
            if (Build.VERSION.SDK_INT >= 23 && !small) Step("over", Scene.OVER, "Show the island",
                "The island is a small window on top of your other apps. Android asks you to allow that.",
                if (Build.VERSION.SDK_INT >= 30) "Find Skylight Android in the list, and turn it on." else "Turn on the switch on the next page.",
                "Allow", true, { IslandService.allowed(this) }, { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) else null,
            Step("top", Scene.TOP, if (Compat.plainOver) "Hide it while you use an app" else "Put it at the very top, and hide it over apps",
                "The island makes way when you open an app, and comes back on the home screen. Messages still pop up. " +
                    "Android warns about \u201cfull control\u201d and reading the screen, in the same words for every app. Skylight has not asked for the screen: it only hears which app you open. Without this, the island stays over your apps.",
                "Open Installed apps or Downloaded apps, tap Skylight Android, and turn it on.",
                "Turn on", small, { OverCamera.allowed(this) }, ::askTop, true),
            Step("news", Scene.NEWS, "Music, calls and messages",
                "Shows what is playing, who you are talking to, and messages from your chat apps. Your messages stay on this device. Synced lyrics send the title and artist to a lyrics service; you can turn that off in Settings.",
                "Turn on Skylight Android on the next page.",
                "Turn on", false, { Listener.allowed(this) }, ::askNews, true),
        )
    }

    private val notes by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    /** The step whose switch is being looked for in the settings of Android. */
    private var away: Step? = null
    /** Came back from there without it. */
    private var missed: Step? = null
    private var until = 0L

    private fun step(): Step? {
        if (notes.getBoolean("set-up", false)) return null
        return steps.firstOrNull { !it.has() && !notes.getBoolean("skip-${it.name}", false) }
    }

    /** Comes back by itself once the switch is on, so nobody has to find the way. */
    private val watch = object : Runnable {
        override fun run() {
            val step = away ?: return
            if (step.has()) {
                away = null
                val back = Intent(this@MainActivity, MainActivity::class.java)
                runCatching { startActivity(back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            } else if (SystemClock.uptimeMillis() < until) {
                Host.main.postDelayed(this, 400)
            }
        }
    }

    private fun go(step: Step) {
        away = step
        until = SystemClock.uptimeMillis() + 180_000
        step.ask()
        Host.main.removeCallbacks(watch)
        Host.main.postDelayed(watch, 400)
    }

    private fun askTop() {
        // Some versions light up the row that is named here.
        val me = ComponentName(this, OverCamera::class.java).flattenToString()
        val row = Bundle().apply { putString(":settings:fragment_args_key", me) }
        val to = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", row)
        runCatching { startActivity(to) }.onFailure { open(Settings.ACTION_ACCESSIBILITY_SETTINGS, false) }
    }

    /** The notifications of the app that wrote last, or of all apps. */
    private fun askPopups() {
        val chat = notes.getString(Listener.CHAT, null)
        val one = Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", chat).putExtra("app_package", chat)
        if (chat == null || runCatching { startActivity(one) }.isFailure) open(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, false)
    }

    private fun askNews() {
        val me = ComponentName(this, Listener::class.java).flattenToString()
        val own = Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
            .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", me)
        // Android 5.0 has the page with all of them, but no name for it yet.
        if (Build.VERSION.SDK_INT < 30 || runCatching { startActivity(own) }.isFailure) {
            open("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", false)
        }
    }

    @android.annotation.TargetApi(23)
    private fun granted(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED

    private fun open(what: String, ours: Boolean) {
        val to = Intent(what)
        if (ours) to.data = Uri.parse("package:$packageName")
        runCatching { startActivity(to) }.onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        fun named(key: String) = state?.getString(key)?.let { name -> steps.firstOrNull { it.name == name } }
        away = named("away")
        missed = named("missed")
        sheet()
        // Opening the app is asking for the island.
        if (state == null && Rival.ours(this) == true && IslandService.allowed(this)) IslandService.start(this)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("away", away?.name)
        state.putString("missed", missed?.name)
    }

    override fun onDestroy() {
        Host.main.removeCallbacks(watch)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        Host.main.removeCallbacks(watch)
        missed = away?.takeIf { !it.has() } ?: missed
        away = null
        // What was allowed just now shows at once.
        if (!Host.running && !notes.getBoolean("set-up", false) && Rival.ours(this) == true && IslandService.allowed(this)) IslandService.start(this)
        show()
        // The island may only just have come up.
        list.postDelayed(::show, 700)
    }

    @android.annotation.TargetApi(23)
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        // Android asks only so often, and then it is up to the settings.
        if (results.any { it != PackageManager.PERMISSION_GRANTED } && names.none(::shouldShowRequestPermissionRationale)) {
            open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
        }
        show()
    }

    private fun show() {
        if (isDestroyed) return
        list.removeAllViews()
        if (Rival.ours(this) != true) return which()
        if (!notes.getBoolean("set-up", false)) {
            step()?.let { return ask(it) }
            // Someone who had it all on before needs no start.
            if (notes.getBoolean("asked", false)) return ready()
            notes.edit().putBoolean("set-up", true).apply()
        }
        val on = Host.running
        val may = IslandService.allowed(this)
        put(text("Skylight Android", 32f, INK, 700), 72)
        put(text(when {
            on -> "The island is on. Tap it to open it, swipe sideways for the next card, swipe up to put it away, and hold it for quick settings."
            may -> "The island is off."
            small -> "Turn on \u201cSit at the top, and hide over apps\u201d below and the island can start."
            else -> "Allow the first one below and the island can start."
        }, 16f, SOFT), 6)

        if (on) {
            put(button("Settings", BLUE, Color.WHITE) { IslandService.start(this, IslandService.SETTINGS) }, 24)
            put(button("Fit screen", CARD, INK) { startActivity(Intent(this, FitActivity::class.java)) }, 10)
            put(button("Stop the island", CARD, INK) {
                IslandService.stop(this)
                finishAndRemoveTask()
            }, 10)
        } else if (may) {
            put(button("Start the island", BLUE, Color.WHITE) {
                IslandService.start(this)
                list.postDelayed(::show, 700)
            }, 24)
        }

        Rival.name?.let { theirs ->
            put(text("The phone\u2019s own island", 20f, INK, 600), 36)
            put(text("If $theirs shows up as well, turn it off: open the phone\u2019s settings and search for \u201c$theirs\u201d. Not every phone has a switch for it.", 14f, SOFT), 6)
            put(button("Phone settings", CARD, INK) { startActivity(Intent(Settings.ACTION_SETTINGS)) }, 12)
            put(button("Use the phone\u2019s own instead", CARD, INK) { choose(false) }, 10)
        }

        put(text("What it may do", 20f, INK, 600), 36)
        put(text("Tap one that is on to turn it off in Android\u2019s settings.", 14f, SOFT), 6)
        for (wish in wishes) put(row(wish), 10)
        if (Build.VERSION.SDK_INT >= 33) {
            put(text("If Android says a setting is restricted: open App info, then the menu at the top right, and choose Allow restricted settings.", 14f, SOFT), 18)
            put(button("App info", CARD, INK) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }, 12)
        }
        list.addView(View(this), MATCH_PARENT, dp(32))
    }

    /** One step of the start. */
    private fun ask(step: Step) {
        notes.edit().putBoolean("asked", true).apply()
        put(text("Step ${steps.indexOf(step) + 1} of ${steps.size}", 14f, GREEN, 600), 40)
        put(text(step.title, 28f, INK, 700), 6)
        list.addView(Preview(this, step.scene), LinearLayout.LayoutParams(MATCH_PARENT, dp(150)).apply { topMargin = dp(24) })
        put(text(step.why, 16f, SOFT), 24)
        put(text(step.how, 16f, INK, 600), 14)
        put(button(step.press, BLUE, Color.WHITE) { go(step) }, 24)
        if (!step.needed) put(button("Not now", CARD, INK) {
            notes.edit().putBoolean("skip-${step.name}", true).apply()
            show()
        }, 10)
        if (missed == step && step.guarded && Build.VERSION.SDK_INT >= 33) {
            put(text("Was the switch grey, or \u201crestricted\u201d?", 20f, INK, 600), 32)
            put(text("Android does that to apps that are not from a store.\n1. Open App info below.\n2. Tap the menu at the top right, then Allow restricted settings.\n3. Come back here and press ${step.press} again.", 16f, SOFT), 6)
            put(button("App info", CARD, INK) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }, 14)
        }
        list.addView(View(this), MATCH_PARENT, dp(32))
    }

    /** The last page of the start: what fingers do. */
    private fun ready() {
        put(text("Your island is ready", 28f, INK, 700), 64)
        put(text("Go to the home screen and try it.", 16f, SOFT), 6)
        val moves = listOf(
            "Tap" to "Opens it.", "Swipe sideways" to "Goes to the next card, such as music, the calendar or the timer.",
            "Swipe up" to "Closes the card. Once more puts the island away. Tap the top edge to get it back.", "Hold" to "Quick settings, and all other settings.",
            "Swipe down" to "Your notifications, as usual.",
        )
        for ((what, does) in moves) put(card(what, does), 10)
        put(button("Try it", BLUE, Color.WHITE) {
            notes.edit().putBoolean("set-up", true).apply()
            runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }, 24)
        put(button("Choose a theme", CARD, INK) {
            notes.edit().putBoolean("set-up", true).apply()
            IslandService.start(this, IslandService.SETTINGS)
        }, 10)
        list.addView(View(this), MATCH_PARENT, dp(32))
    }

    private fun card(title: String, about: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = shape(CARD, 20)
        addView(text(title, 16f, INK, 600))
        addView(text(about, 14f, SOFT))
    }

    /** Asks which island to use, or says that it is the one of the phone. */
    private fun which() {
        val theirs = Rival.name ?: return
        val asked = Rival.ours(this) != null
        put(text(if (asked) "Skylight is off" else "Which island do you want?", 32f, INK, 700), 72)
        put(text(
            if (asked) "You use the phone\u2019s own island, $theirs. Skylight stays off, also after a restart."
            else "This phone may have an island of its own, called $theirs. With both on, they can overlap and show the same things twice.",
            16f, SOFT,
        ), 6)
        put(button(if (asked) "Use Skylight instead" else "Use Skylight", BLUE, Color.WHITE) { choose(true) }, 24)
        if (!asked) {
            put(button("Use the phone\u2019s own", CARD, INK) { choose(false) }, 10)
            put(text("You can change this here later.", 14f, SOFT), 18)
        }
        list.addView(View(this), MATCH_PARENT, dp(32))
    }

    private fun choose(ours: Boolean) {
        Rival.choose(this, ours)
        if (ours) {
            if (IslandService.allowed(this)) IslandService.start(this)
            list.postDelayed(::show, 700)
        } else if (Host.running) {
            // Its process ends with it, and this page is in the same one.
            IslandService.stop(this)
            return finishAndRemoveTask()
        }
        show()
    }

    private fun row(wish: Wish): View {
        val has = wish.has()
        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(wish.title, 16f, INK, 600))
            addView(text(wish.why, 14f, SOFT))
        }
        val state = text(
            when (has) { true -> "On"; null -> "Open"; false -> if (wish.needed) "Allow" else "Turn on" }, 15f, if (has == true) GREEN else LINK, 600,
        )
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), shape(CARD, 20), null)
            addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(state, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(16) })
            setOnClickListener { if (wish.has() == true) wish.off() else wish.ask() }
        }
    }
}
