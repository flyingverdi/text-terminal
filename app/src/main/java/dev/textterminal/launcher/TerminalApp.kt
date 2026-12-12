package dev.textterminal.launcher

import android.app.Application

/** Sets up the crash log before any screen opens. */
class TerminalApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
