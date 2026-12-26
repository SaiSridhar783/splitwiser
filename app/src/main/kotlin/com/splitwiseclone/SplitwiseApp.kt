package com.splitwiseclone

import android.app.Application
import com.splitwiseclone.bridge.RustJniEngine
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.platform.AppLockManager
import com.splitwiseclone.platform.ExportShareHelper
import com.splitwiseclone.platform.PaymentIntentHelper
import com.splitwiseclone.platform.ReceiptStorage
import com.splitwiseclone.platform.ReminderScheduler
import java.io.File

/**
 * Simple manual dependency container exposed by [SplitwiseApp].
 */
class AppContainer(
    val engine: SplitwiseEngine,
    val receiptStorage: ReceiptStorage,
    val exportShareHelper: ExportShareHelper,
    val paymentIntentHelper: PaymentIntentHelper,
    val appLockManager: AppLockManager,
    val reminderScheduler: ReminderScheduler,
)

class SplitwiseApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val engineDir = File(filesDir, "engine").apply { mkdirs() }
        val reminderScheduler = ReminderScheduler(this).apply {
            ensureNotificationChannel()
        }
        container = AppContainer(
            engine = RustJniEngine(dataDir = engineDir.absolutePath),
            receiptStorage = ReceiptStorage(this),
            exportShareHelper = ExportShareHelper(this),
            paymentIntentHelper = PaymentIntentHelper(this),
            appLockManager = AppLockManager(this),
            reminderScheduler = reminderScheduler,
        )
    }
}
