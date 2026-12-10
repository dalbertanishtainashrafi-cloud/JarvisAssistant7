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

        // 1. قفل کردن صفحه گوشی
        if (
            lowerText.contains("قفل") ||
            lowerText.contains("اسکرین قفل") ||
            lowerText.contains("صفحه رو ببند") ||
            lowerText.contains("صفحه را ببند") ||
            lowerText.contains("lock screen") ||
            lowerText.contains("lock phone")
        ) {
            val service = JarvisAccessibilityService.instance
            return if (service != null && service.lockScreenNow()) {
                "صفحه گوشی قفل شد قربان."
            } else {
                "سرویس دسترس‌پذیری فعال نیست. لطفاً آن را از تنظیمات روشن کنید."
            }
        }

        // 2. تماس گرفتن با مخاطب
        if (
            lowerText.startsWith("تماس با ") ||
            lowerText.startsWith("زنگ بزن به ") ||
            lowerText.startsWith("زنگ بزن ") ||
            lowerText.startsWith("تماس بگیر با ") ||
            lowerText.startsWith("call ")
        ) {
            val targetName = extractContactName(text)
            if (targetName.isBlank()) {
                return "نام مخاطب را متوجه نشدم قربان."
            }
            return callContactByName(targetName)
        }

        // 3. باز کردن هر برنامه نصب‌شده با عبارت انعطاف‌پذیر
        val matchedApp = findMatchingAppFromAnyPhrase(text)
        if (matchedApp != null) {
            return launchApp(matchedApp.first, matchedApp.second)
        }

        return "متوجه دستور «$text» نشدم قربان. می‌توانی نام برنامه را بگویی یا بگویی «قفل کن» یا «زنگ بزن به علی»."
    }

    private fun extractContactName(text: String): String {
        val prefixes = listOf(
            "تماس بگیر با ",
            "تماس با ",
            "زنگ بزن به ",
            "زنگ بزن ",
            "call "
        )
        var cleaned = text.trim()
        for (prefix in prefixes) {
            if (cleaned.lowercase(Locale.getDefault()).startsWith(prefix)) {
                cleaned = cleaned.substring(prefix.length).trim()
                break
            }
        }
        return cleaned
    }

    private fun callContactByName(name: String): String {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(name)
            )
            val projection = arrayOf(
                ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup.NUMBER
            )

            var foundName: String? = null
            var foundNumber: String? = null

            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.NUMBER)
                    if (nameIdx >= 0) foundName = cursor.getString(nameIdx)
                    if (numIdx >= 0) foundNumber = cursor.getString(numIdx)
                }
            }

            if (!foundNumber.isNullOrBlank()) {
                val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                    data = Uri.parse("tel:$foundNumber")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(dialIntent)
                "در حال شماره‌گیری ${foundName ?: name} قربان."
            } else {
                "مخاطبی با نام «$name» پیدا نکردم قربان."
            }
        } catch (_: SecurityException) {
            "اجازه دسترسی به مخاطبین داده نشده است."
        } catch (e: Exception) {
            "خطا در برقراری تماس: ${e.message}"
        }
    }

    private fun findMatchingAppFromAnyPhrase(input: String): Pair<String, String>? {
        val apps = getAllInstalledApps()
        if (apps.isEmpty()) return null

        val normalizedInput = normalizePersianText(input)
        val candidatePhrases = buildCandidatePhrases(normalizedInput)

        // اول تطابق دقیق یا مستقیم نام برنامه در عبارت‌های استخراج‌شده
        for (phrase in candidatePhrases) {
            if (phrase.length < 2) continue
            for ((appLabel, pkgName) in apps) {
                val normalizedLabel = normalizePersianText(appLabel)
                val normalizedPkgLastPart = normalizePersianText(pkgName.substringAfterLast('.'))
                if (
                    normalizedLabel == phrase ||
                    normalizedPkgLastPart == phrase
                ) {
                    return Pair(appLabel, pkgName)
                }
            }
        }

        // سپس تطابق جزئی (مثلاً «واتساپو» یا «تلگرام» درون جمله)
        for (phrase in candidatePhrases) {
            if (phrase.length < 2) continue
            for ((appLabel, pkgName) in apps) {
                val normalizedLabel = normalizePersianText(appLabel)
                val normalizedPkgLastPart = normalizePersianText(pkgName.substringAfterLast('.'))
                if (
                    normalizedLabel.contains(phrase) ||
                    phrase.contains(normalizedLabel) ||
                    normalizedPkgLastPart.contains(phrase)
                ) {
                    return Pair(appLabel, pkgName)
                }
            }
        }

        return null
    }

    private fun buildCandidatePhrases(normalizedInput: String): List<String> {
        val result = mutableListOf<String>()
        result.add(normalizedInput)

        val actionWords = listOf(
            "باز کن",
            "بازکن",
            "اجرا کن",
            "اجراکن",
            "بیار بالا",
            "بیار",
            "روشن کن",
            "روشنکن",
            "لطفا",
            "لطفاً",
            "برنامه",
            "اپ",
            "اپلیکیشن",
            "open",
            "launch",
            "start"
        )

        var stripped = normalizedInput
        for (word in actionWords) {
            stripped = stripped.replace(word, " ")
        }
        stripped = stripped.replace(Regex("\\s+"), " ").trim()
        if (stripped.isNotEmpty()) {
            result.add(stripped)
        }

        val tokens = stripped.split(" ").filter { it.isNotBlank() }
        for (token in tokens) {
            result.add(token)
            // حذف پسوندهای رایج فارسی مثل «رو»، «را»، «و» در انتهای کلمه
            val withoutSuffix = token
                .removeSuffix("رو")
                .removeSuffix("را")
                .removeSuffix("و")
                .trim()
            if (withoutSuffix.isNotEmpty() && withoutSuffix != token) {
                result.add(withoutSuffix)
            }
        }

        return result.distinct()
    }

    private fun normalizePersianText(text: String): String {
        return text
            .lowercase(Locale.getDefault())
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace('‌', ' ') // نیم‌فاصله
            .replace(Regex("[.,!?؟،؛:()\\[\\]{}\"']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun launchApp(appLabel: String, packageName: String): String {
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
                ?: return "امکان باز کردن برنامه «$appLabel» وجود ندارد."
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "برنامه $appLabel باز شد قربان."
        } catch (e: Exception) {
            "خطا در باز کردن $appLabel: ${e.message}"
        }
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
            val label = info.loadLabel(context.packageManager)?.toString()?.trim() ?: return@mapNotNull null
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            Pair(label, pkg)
        }.distinctBy { it.second }
    }

    companion object {
        fun canDrawOverlays(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }
    }
}
