package com.nvllz.stepsy.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nvllz.stepsy.util.BackupScheduler

internal class OnBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action?.equals(Intent.ACTION_BOOT_COMPLETED, ignoreCase = true) == true) {
            context.startForegroundService(Intent(context, MotionService::class.java))
            val appContext = context.applicationContext
            val pendingResult = goAsync()
            Thread {
                try {
                    BackupScheduler.ensureBackupScheduled(appContext)
                } finally {
                    pendingResult.finish()
                }
            }.start()
        }
    }
}
