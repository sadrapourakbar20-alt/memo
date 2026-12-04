package com.sadra.memo.sms

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sadra.memo.MainActivity
import com.sadra.memo.R
import com.sadra.memo.data.preferences.SettingsRepository
import com.sadra.memo.data.repository.SmsInboxRepository
import com.sadra.memo.domain.model.MoneyTx
import com.sadra.memo.domain.model.SmsInboxItem
import com.sadra.memo.domain.nlu.SmsParser
import com.sadra.memo.domain.nlu.TextNorm
import com.sadra.memo.domain.repository.FinanceRepository
import com.sadra.memo.reminder.NotificationHelper
import com.sadra.memo.util.formatMoney
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class SmsProcessor(
    private val context: Context,
    private val finance: FinanceRepository,
    private val inbox: SmsInboxRepository,
    private val settings: SettingsRepository
) {
    companion object {
        const val IGNORED = 0
        const val SAVED = 1
        const val INBOX = 2
        private const val BUCKET_MS = 5 * 60_000L
    }

    /**
     * اثر انگشت تراکنش: نوع + مبلغ + بازه‌ی ۵ دقیقه‌ای. مستقل از فرستنده و متنه،
     * چون یه پیامک ممکنه از چند راه برسه (گیرنده، اعلان، جاروی صندوق) و نباید دوبار ثبت بشه.
     */
    private fun fingerprint(type: Int, amount: Long, bucket: Long) = "$type|$amount|$bucket"

    private suspend fun alreadySeen(type: Int, amount: Long, bucket: Long): Boolean {
        for (b in (bucket - 1)..(bucket + 1)) {
            val fp = fingerprint(type, amount, b)
            if (inbox.exists(fp) || finance.hasSmsHash(fp)) return true
        }
        return false
    }

    private fun matches(keys: String, sender: String, body: String): Boolean {
        val normBody = TextNorm.digits(body)
        return keys.split(',', '،', ' ', '\n')
            .map { TextNorm.digits(it.trim()) }
            .filter { it.isNotEmpty() }
            .any { k -> sender.equals(k, ignoreCase = true) || normBody.contains(k, ignoreCase = true) }
    }

    /** source: receiver / notification / scan */
    suspend fun process(source: String, sender: String, body: String, timestamp: Long): Int {
        fun log(text: String) = SmsLog.add(context, "[$source] از «$sender»: $text")

        if (!settings.smsEnabled.first()) {
            log("نادیده گرفته شد (قابلیت پیامک خاموشه)")
            return IGNORED
        }
        val parsed = SmsParser.parse(body, settings.smsRial.first())
        if (parsed == null) {
            log("تراکنش تشخیص داده نشد (پیامک عادی یا قالب ناشناخته)")
            return IGNORED
        }
        val bucket = timestamp / BUCKET_MS
        if (alreadySeen(parsed.type, parsed.amount, bucket)) {
            log("تکراریه، قبلاً ثبت شده (" + formatMoney(parsed.amount) + ")")
            return IGNORED
        }
        val hash = fingerprint(parsed.type, parsed.amount, bucket)

        val accounts = finance.getAccounts()
        val candidates = accounts.filter { it.smsKey.isNotBlank() && matches(it.smsKey, sender, body) }
        val kind = if (parsed.type == 0) "برداشت" else "واریز"
        val auto = settings.smsAuto.first()

        if (candidates.size == 1 && auto) {
            val account = candidates[0]
            finance.saveTransaction(
                MoneyTx(
                    accountId = account.id,
                    type = parsed.type,
                    amount = parsed.amount,
                    title = parsed.title,
                    category = parsed.category,
                    dateMillis = timestamp,
                    createdAt = System.currentTimeMillis(),
                    smsHash = hash
                )
            )
            log("ثبت شد: $kind ${formatMoney(parsed.amount)} تو حساب «${account.name}»")
            notify(hash, "ثبت شد: $kind ${formatMoney(parsed.amount)}", "تو حساب «${account.name}» ثبت شد.")
            return SAVED
        }

        inbox.add(
            SmsInboxItem(
                hash = hash,
                sender = sender,
                body = body.take(200),
                type = parsed.type,
                amount = parsed.amount,
                category = parsed.category,
                dateMillis = timestamp,
                createdAt = System.currentTimeMillis()
            )
        )
        val why = if (candidates.size > 1) "چند حساب با کلید جور بود" else if (accounts.none { it.smsKey.isNotBlank() }) "هیچ حسابی کلید تشخیص نداره" else "حسابی با این پیامک جور نشد"
        log("رفت تو «منتظر تأیید»: $kind ${formatMoney(parsed.amount)} ($why)")
        notify(hash, "$kind ${formatMoney(parsed.amount)} منتظر تأییده", "باز کن و حساب رو انتخاب کن.")
        return INBOX
    }

    /** پیامک‌های صندوق گوشی رو از آخرین بررسی تا الان می‌گرده. تعداد تراکنش‌های جدید رو برمی‌گردونه. */
    suspend fun catchUp(): Int = withContext(Dispatchers.IO) {
        if (!settings.smsEnabled.first()) return@withContext 0
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            SmsLog.add(context, "[scan] بررسی صندوق پیامک ممکن نیست (مجوز خواندن پیامک داده نشده)")
            return@withContext 0
        }
        val last = settings.smsLastScan.first()
        val now = System.currentTimeMillis()
        if (last <= 0L) {
            settings.setSmsLastScan(now)
            return@withContext 0
        }
        var added = 0
        var maxDate = last
        try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} > ?",
                arrayOf(last.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { c ->
                val iA = c.getColumnIndex(Telephony.Sms.ADDRESS)
                val iB = c.getColumnIndex(Telephony.Sms.BODY)
                val iD = c.getColumnIndex(Telephony.Sms.DATE)
                while (c.moveToNext()) {
                    val date = c.getLong(iD)
                    if (date > maxDate) maxDate = date
                    val r = process("scan", c.getString(iA) ?: "", c.getString(iB) ?: "", date)
                    if (r != IGNORED) added++
                }
            }
            SmsLog.add(context, "[scan] صندوق بررسی شد؛ $added تراکنش جدید")
        } catch (e: Exception) {
            SmsLog.add(context, "[scan] خطا تو خوندن صندوق پیامک: " + (e.message ?: "نامشخص"))
        }
        settings.setSmsLastScan(maxOf(maxDate, now - 1))
        added
    }

    private fun notify(hash: String, title: String, text: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            context,
            hash.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, NotificationHelper.channelId(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            manager.notify(hash.hashCode(), n)
        } catch (e: SecurityException) {
            // مجوز اعلان داده نشده
        }
    }
}
