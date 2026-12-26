package io.github.coppsary.skylight

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Some makers stop apps in the background whatever Android allows them, with a switch of their own
 * against it. Nobody tells whether that is on, so the app can only lead there.
 */
object Makers {
    private val pages = mapOf(
        listOf("xiaomi", "redmi", "poco") to listOf(
            "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
        ),
        listOf("huawei", "honor") to listOf(
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.optimize.process.ProtectActivity",
        ),
        listOf("oppo", "realme", "oneplus") to listOf(
            "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oppo.safe/com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        ),
        listOf("vivo", "iqoo") to listOf(
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        ),
        listOf("asus") to listOf("com.asus.mobilemanager/com.asus.mobilemanager.autostart.AutoStartActivity"),
        listOf("samsung") to listOf(
            "com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity",
            "com.samsung.android.lool/com.samsung.android.sm.battery.ui.BatteryActivity",
        ),
    )

    private val ours by lazy {
        val names = listOf(Build.MANUFACTURER, Build.BRAND).map { it.lowercase() }
        pages.entries.firstOrNull { (makers, _) -> names.any(makers::contains) }?.value
    }

    /** This one is known for it. */
    val strict get() = ours != null

    /** Opens the page of the maker, or false when this phone has none of them. */
    fun open(context: Context): Boolean = ours.orEmpty().any { page ->
        val to = Intent().setComponent(ComponentName.unflattenFromString(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Whether it is there shows only by trying: Android hides other apps from this one.
        runCatching { context.startActivity(to) }.isSuccess
    }
}
