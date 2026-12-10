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

            // باز کردن هر برنامه به هر شکلی که گفته شود
            else -> {
                val matchedApp = findMatchingAppFromAnyPhrase(lowerText)
                if (matchedApp != null) {
                    launchApp(matchedApp.first, matchedApp.second)
                } else {
                    "دستور «$text» دریافت شد."
                }
            }
        }
    }

    private fun findMatchingAppFromAnyPhrase(phrase: String): Pair<String, String>? {
        val installedApps = getAllInstalledApps()
        if (installedApps.isEmpty()) return null

        // اول اگر خود عبارت دقیقاً با نام یا بخشی از نام برنامه‌ای هم‌خوانی داشت
        val directCandidate = cleanOpenPhrase(phrase)
        if (directCandidate.isNotEmpty()) {
            findBestAppMatch(directCandidate, installedApps)?.let { return it }
        }

        // اگر کلمات اضافی جداگانه در جمله بود، تک‌تک کلمات معنادار را هم بررسی می‌کنیم
        val tokens = phrase
            .replace("‌", " ")
            .split(" ")
            .map { cleanOpenPhrase(it) }
            .filter { it.length >= 2 && it !in stopWords }

        for (token in tokens.reversed()) {
            findBestAppMatch(token, installedApps)?.let { return it }
        }

        return null
    }

    private fun cleanOpenPhrase(input: String): String {
        var result = input
            .replace("‌", " ")
            .replace("لطفاً", "")
            .replace("لطفا", "")
            .replace("کامپیوتر", "")
            .replace("برنامه", "")
            .replace("اپلیکیشن", "")
            .replace("اپ", "")
            .replace("را باز کن", "")
            .replace("رو باز کن", "")
            .replace("م رو باز کن", "")
            .replace("مو باز کن", "")
            .replace("را باز", "")
            .replace("رو باز", "")
            .replace("م رو باز", "")
            .replace("مو باز", "")
            .replace("باز کن", "")
            .replace("باز شو", "")
            .replace("بیار بالا", "")
            .replace("open", "")
            .trim()

        // حذف پسوندهای ملکی و مفعولی چسبیده به آخر اسم برنامه مثل «واتساپمو»، «واتساپم»، «واتساپو»
        val suffixes = listOf("م رو", "مو", "م", "رو", "را", "و")
        for (suffix in suffixes) {
            if (result.endsWith(suffix) && result.length > suffix.length + 1) {
                result = result.removeSuffix(suffix).trim()
                break
            }
        }

        return result
    }

    private fun findBestAppMatch(query: String, installedApps: List<Pair<String, String>>): Pair<String, String>? {
        val q = query.lowercase(Locale.getDefault()).trim()
        if (q.isEmpty()) return null

        // 1. تطابق کامل
        for ((label, pkg) in installedApps) {
            if (label.lowercase(Locale.getDefault()) == q) {
                return Pair(label, pkg)
            }
        }

        // 2. شامل شدن نام برنامه یا پرس‌وجو در هم
        for ((label, pkg) in installedApps) {
            val lowerLabel = label.lowercase(Locale.getDefault())
            if (lowerLabel.contains(q) || q.contains(lowerLabel)) {
                return Pair(label, pkg)
            }
        }

        return null
    }

    private fun getAllInstalledApps(): List<Pair<String, String>> {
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

        return resolveInfos.mapNotNull { info ->
            val label = info.loadLabel(context)?.toString()?.trim() ?: return@mapNotNull null
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            Pair(label, pkg)
        }.distinctBy { it.second }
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

    companion object {
        private val stopWords = setOf(
            "باز", "کن", "شو", "را", "رو", "م", "مو", "برنامه", "اپ", "لطفاً", "لطفا", "کامپیوتر", "بیار", "بالا"
        )
    }
}
