package com.sadra.memo.ui.finance

import android.Manifest
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sadra.memo.MemoApplication
import com.sadra.memo.sms.SmsLog
import com.sadra.memo.util.Jalali
import kotlinx.coroutines.launch

private fun safeStart(context: Context, intent: Intent, fallback: Intent? = null) {
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        if (fallback != null) {
            try {
                context.startActivity(fallback)
            } catch (e2: Exception) {
                // هیچ‌کدوم باز نشد
            }
        }
    }
}

@Composable
fun SmsStatusScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MemoApplication
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    var scanMessage by remember { mutableStateOf<String?>(null) }

    val refreshKey = tick // با هر «بررسی دوباره» وضعیت‌ها از نو خونده می‌شن (خوندن این state باعث recompose می‌شه)

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val receiveOk = granted(Manifest.permission.RECEIVE_SMS)
    val readOk = granted(Manifest.permission.READ_SMS)
    val notifOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(Manifest.permission.POST_NOTIFICATIONS)
    val batteryOk = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(context.packageName)
    val listenerOk = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    val alarmOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
    val cardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)

    @Composable
    fun StatusRow(ok: Boolean, label: String, action: String?, onAction: () -> Unit) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = (if (ok) "✓ " else "✗ ") + label,
                color = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            if (!ok && action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
            }
            Text("وضعیت پیامک و یادآوری", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { tick++ }) { Text("بررسی دوباره") }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("چک‌لیست", style = MaterialTheme.typography.titleMedium)
                    StatusRow(receiveOk, "مجوز دریافت پیامک", "اجازه بده") {
                        smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
                    }
                    StatusRow(readOk, "مجوز خواندن صندوق پیامک (برای جاروی پیامک‌های از‌دست‌رفته)", "اجازه بده") {
                        smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
                    }
                    StatusRow(notifOk, "مجوز نمایش اعلان", "اجازه بده") {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    StatusRow(batteryOk, "باتری بدون محدودیت", "تنظیم") {
                        safeStart(
                            context,
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)),
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    }
                    StatusRow(alarmOk, "آلارم دقیق", "تنظیم") {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            safeStart(
                                context,
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName)),
                                appInfo
                            )
                        }
                    }
                    StatusRow(listenerOk, "دسترسی به اعلان‌ها (راه دوم گرفتن پیامک، اختیاری ولی روی شیائومی مفیده)", "فعال کن") {
                        safeStart(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), appInfo)
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("اگه گوشیت شیائومی، ردمی یا پوکوئه", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "این گوشی‌ها برنامه‌ی بسته رو سخت می‌کشن. این‌ها رو انجام بده:\n" +
                            "۱) «شروع خودکار» (Autostart) برای Memo روشن باشه.\n" +
                            "۲) باتری Memo روی «بدون محدودیت» (No restrictions) باشه.\n" +
                            "۳) تو «مجوزهای دیگر» (Other permissions) گزینه‌ی «پیامک‌های سرویس» (Service SMS) و «نمایش پنجره‌ها هنگام اجرا تو پس‌زمینه» رو روشن کن.\n" +
                            "۴) تو لیست برنامه‌های اخیر، کارت Memo رو نگه دار و «قفل» کن.\n" +
                            "۵) بعد از هر نصب، یک بار برنامه رو باز کن، وگرنه اندروید بهش پیامک نمی‌ده.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(modifier = Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            safeStart(
                                context,
                                Intent().setComponent(
                                    ComponentName(
                                        "com.miui.securitycenter",
                                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                                    )
                                ),
                                appInfo
                            )
                        }) { Text("Autostart") }
                        OutlinedButton(onClick = {
                            safeStart(
                                context,
                                Intent("miui.intent.action.APP_PERM_EDITOR")
                                    .setClassName(
                                        "com.miui.securitycenter",
                                        "com.miui.permcenter.permissions.PermissionsEditorActivity"
                                    )
                                    .putExtra("extra_pkgname", context.packageName),
                                appInfo
                            )
                        }) { Text("مجوزهای برنامه") }
                        OutlinedButton(onClick = { safeStart(context, appInfo) }) { Text("اطلاعات برنامه") }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("بررسی پیامک‌های جدید", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "صندوق پیامک گوشی رو از آخرین بررسی تا الان می‌گرده و تراکنش‌های بانکی از‌دست‌رفته رو ثبت می‌کنه. هر بار هم که برنامه رو باز کنی خودکار انجام می‌شه.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                val n = app.container.smsProcessor.catchUp()
                                scanMessage = if (n > 0) "$n تراکنش جدید پیدا شد." else "تراکنش جدیدی پیدا نشد."
                                tick++
                            }
                        },
                        modifier = Modifier.padding(top = 8.dp)
                    ) { Text("بررسی کن") }
                    val m = scanMessage
                    if (m != null) Text(m, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp))
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("گزارش رویدادها", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { SmsLog.clear(context); tick++ }) { Text("پاک کردن") }
                    }
                    val entries = SmsLog.read(context)
                    if (entries.isEmpty()) {
                        Text(
                            "هنوز رویدادی ثبت نشده. اگه پیامک بانک اومد و اینجا چیزی ننوشته، یعنی پیامک اصلاً به برنامه نرسیده؛ تنظیمات بالا رو چک کن.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    entries.take(30).forEach { (t, msg) ->
                        val dt = Jalali.dateTimeOf(t)
                        Text(
                            text = Jalali.format(Jalali.fromLocalDate(dt.toLocalDate())) + " " +
                                Jalali.formatTime(dt.hour, dt.minute) + " — " + msg,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
