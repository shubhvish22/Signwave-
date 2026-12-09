package com.example

import android.app.ActivityOptions
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Looper
import android.util.Log
import com.example.ui.CrashRecoveryActivity
import kotlin.system.exitProcess

class SignWaveApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashGuard(this)
    }

    companion object {
        private const val TAG = "SignWaveApp"
        const val CRASH_PREFS = "signwave_crash_guard"
        const val KEY_LAST_CRASH = "last_uncaught_crash"
        const val KEY_MEDIAPIPE_PENDING = "mediapipe_native_pending"
        const val KEY_MEDIAPIPE_DISABLED = "mediapipe_native_disabled"

        @Volatile
        private var installed = false

        fun installCrashGuard(context: Context) {
            if (installed) return
            installed = true
            val appContext = context.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val isMainThread = Looper.getMainLooper().thread === thread
                val summary = buildString {
                    appendLine("Thread: ${thread.name}")
                    appendLine("Exception: ${throwable::class.java.name}: ${throwable.message ?: "(no message)"}")
                    appendLine(Log.getStackTraceString(throwable).take(3500))
                }
                Log.e(TAG, "Uncaught exception on ${thread.name} (main=$isMainThread)", throwable)

                runCatching {
                    appContext.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_LAST_CRASH, summary)
                        .commit()
                }

                if (!isMainThread && throwable !is OutOfMemoryError) {
                    // Keep UI alive when non-fatal background worker or OEM binder threads throw
                    return@setDefaultUncaughtExceptionHandler
                }

                val launchedRecovery = launchRecoveryScreen(appContext, summary)
                if (launchedRecovery) {
                    runCatching { Thread.sleep(250L) }
                    android.os.Process.killProcess(android.os.Process.myPid())
                    exitProcess(10)
                } else {
                    previousHandler?.uncaughtException(thread, throwable)
                }
            }
        }

        private fun launchRecoveryScreen(appContext: Context, summary: String): Boolean {
            val intent = Intent(appContext, CrashRecoveryActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(CrashRecoveryActivity.EXTRA_CRASH_REPORT, summary)
            }

            val pendingLaunched = runCatching {
                val optionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                        .toBundle()
                } else {
                    null
                }
                val pi = PendingIntent.getActivity(
                    appContext,
                    1001,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                if (optionsBundle != null) {
                    pi.send(appContext, 0, null, null, null, null, optionsBundle)
                } else {
                    pi.send()
                }
                true
            }.getOrDefault(false)

            if (pendingLaunched) return true

            return runCatching {
                appContext.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
