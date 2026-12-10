package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import com.jarvis.assistant.service.JarvisAccessibilityService
import java.util.Locale

class CommandExecutor(private val context: Context) {

    fun executeCommand(rawText: String): String {
        val text = rawText.trim()
        if (text.isEmpty()) return "چیزی نشنیدم قربان."

        val lowerText = text.lowercase(Locale.getDefault())

        return when {
            // قفل کردن صفحه گوشی
            text.contains("قفل") || text.contains("لاک") || text.contains("صفحه را ببند") || text.contains("صفحه خاموش") -> {
                val accService = JarvisAccessibilityService.instance
                if (accService != null) {
                    accService.lockScreenNow()
                    "صفحه گوشی قفل شد."
                } else {
                    openAccessibilitySettings()
                    "لطفاً ابتدا مجوز دسترسی‌پذیری را فعال کنید تا بتوانم صفحه را قفل کنم."
                }
            }

            // باز کردن تنظیمات
            text.contains("تنظیمات") -> {
                openSettings()
                "تنظیمات باز شد."
            }

            // زنگ زدن به مخاطب
            text.contains("زنگ بزن") || text.contains("تماس بگیر") -> {
                val contactName = extractContactName(text)
                if (contactName.isNotEmpty()) {
                    val phone = findPhoneByName(contactName)
                    if (phone != null) {
                        callNumber(phone)
                        "در حال تماس با $contactName..."
                    } else {
                        "مخاطبی با نام $contactName پیدا نکردم."
                    }
                } else {
                    "اسم مخاطب را متوجه نشدم."
                }
            }

            // باز کردن هر برنامه نصب‌شده روی گوشی
            text.contains("باز کن") || text.contains("باز شو") || text.contains("بیار بالا") || text.contains("open") -> {
                openInstalledAppByVoice(lowerText)
            }

            else -> {
                // اگر کلمه «باز کن» نبود ولی اسم یک برنامه نصب‌شده را گفتی، باز هم تلاش می‌کند بازش کند
                val directApp = findMatchingInstalledApp(lowerText)
                if (directApp != null) {
                    launchApp(directApp.first, directApp.second)
                } else {
                    "دستور «$text» دریافت شد."
                }
            }
        }
    }

    private fun openInstalledAppByVoice(commandText: String): String {
        val cleanedQuery = commandText
            .replace("لطفاً", "")
            .replace("لطفا", "")
            .replace("کامپیوتر", "")
            .replace("برنامه", "")
            .replace("اپ", "")
            .replace("را باز کن", "")
            .replace("رو باز کن", "")
            .replace("باز کن", "")
            .replace("باز شو", "")
            .replace("بیار بالا", "")
            .replace("open", "")
            .trim()

        if (cleanedQuery.isEmpty()) {
            return "اسم برنامه‌ای که می‌خواهید باز شود را بفرمایید."
        }

        val matchedApp = findMatchingInstalledApp(cleanedQuery)
        return if (matchedApp != null) {
            launchApp(matchedApp.first, matchedApp.second)
        } else {
            "برنامه‌ای با نام «$cleanedQuery» روی گوشی پیدا نکردم."
        }
    }

    private fun findMatchingInstalledApp(query: String): Pair<String, String>? {
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.queryIntentActivities(
                mainIntent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(mainIntent, 0)
        }

        val installedApps = resolveInfos.mapNotNull { info ->
            val label = info.loadLabel(context)?.toString()?.trim() ?: return@mapNotNull null
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            Pair(label, pkg)
        }.distinctBy { it.second }

        // اول تطابق دقیق یا بسیار نزدیک
        for ((label, pkg) in installedApps) {
            val lowerLabel = label.lowercase(Locale.getDefault())
            if (lowerLabel == query || lowerLabel.contains(query) || query.contains(lowerLabel)) {
                return Pair(label, pkg)
            }
        }

        return null
    }

    private fun launchApp(appName: String, packageName: String): String {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "$appName باز شد."
        } else {
            "امکان باز کردن $appName وجود ندارد."
        }
    }

    private fun extractContactName(text: String): String {
        return text
            .replace("به", " ")
            .replace("زنگ بزن", "")
            .replace("تماس بگیر", "")
            .replace("لطفاً", "")
            .replace("کامپیوتر", "")
            .trim()
    }

    private fun findPhoneByName(name: String): String? {
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            null
        )
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getString(0)
            }
        }
        return null
    }

    private fun callNumber(phone: String) {
        val intent = Intent(Intent.ACTION_CALL).apply {
            data = Uri.parse("tel:$phone")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openSettings() {
        val intent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
