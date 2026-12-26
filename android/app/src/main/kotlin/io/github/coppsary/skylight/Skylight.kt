package io.github.coppsary.skylight

import android.app.Application

class Skylight : Application() {
    override fun onCreate() {
        super.onCreate()
        Host.app = this
    }
}
