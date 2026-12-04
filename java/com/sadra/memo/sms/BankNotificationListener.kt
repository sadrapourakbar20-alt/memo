package com.sadra.memo.sms

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sadra.memo.MemoApplication
import kotlinx.coroutines.launch

/**
 * راه دوم گرفتن پیامک: اعلان برنامه‌ی پیامک رو می‌خونه. روی گوشی‌هایی که دریافت مستقیم پیامک
 * رو محدود می‌کنن (مثل بعضی شیائومی‌ها) کمک می‌کنه. فقط اعلان برنامه‌های پیامک بررسی می‌شه.
 */
class BankNotificationListener : NotificationListenerService() {

    private val smsPackages = setOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.miui.mms",
        "com.xiaomi.mms"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in smsPackages) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (text.isBlank()) return
        val app = applicationContext as MemoApplication
        app.container.appScope.launch {
            app.container.smsProcessor.process("notification", title, text, sbn.postTime)
        }
    }
}
