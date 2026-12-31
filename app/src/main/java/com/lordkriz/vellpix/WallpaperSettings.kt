package com.lordkriz.vellpix

import android.content.Context
import android.net.Uri

data class WallpaperSettings(
    val source: String = "Wallhaven",
    val query: String = "",
    val category: String = "Games",
    val content: String = "Safe only",
    val style: String = "Any",
    val apiKey: String = "",
    val imageUrl: String = "",
    val folderUri: String? = null,
    val size: String = "Auto (this device)",
    val mode: String = MODE_DAILY,
    val interval: Int = 60,
    val timesPerDay: Int = 1,
    val gapHours: Int = 4,
    val monthlyCount: Int = 1,
    val atHour: Int = 9,
    val atMinute: Int = 0,
    val days: String = "Mon"
) {
    val wallhavenPurities: List<String>
        get() = puritiesFor(content)

    val includesNsfw: Boolean
        get() = "001" in wallhavenPurities

    fun dailyScheduleWarning(): String? {
        if (mode != MODE_DAILY) return null
        val startMinute = atHour.coerceIn(0, 23) * 60 + atMinute.coerceIn(0, 59)
        val requested = timesPerDay.coerceIn(1, 24)
        val gap = gapHours.coerceIn(1, 23) * 60
        val fitting = (0 until requested).count { startMinute + it * gap < 24 * 60 }
        if (fitting == requested) return null
        return "Only $fitting of $requested changes fit before midnight with a ${gapHours}-hour gap starting at %02d:%02d. Choose an earlier time, a shorter gap, or fewer changes."
            .format(atHour, atMinute)
    }

    fun validationError(): String? {
        if (source == "Wallhaven" && wallhavenPurities.any { it != "100" } && apiKey.isBlank()) {
            return "No Wallhaven API key entered. Add your key below or choose Safe only."
        }
        if (source == "Wallhaven" && includesNsfw && BLOCKED_TERMS.any { query.contains(it, ignoreCase = true) }) {
            return "That search term isn't allowed with NSFW."
        }
        if (source == "My own folder" && folderUri.isNullOrBlank()) return "Choose a folder that contains pictures."
        if (source == "Custom image link") {
            val uri = runCatching { Uri.parse(imageUrl) }.getOrNull()
            if (uri?.scheme !in listOf("http", "https") || uri?.host.isNullOrBlank()) {
                return "Enter a direct image link starting with http:// or https://."
            }
        }
        if (mode == MODE_WEEKLY && days.isBlank()) return "Pick at least one day."
        return null
    }

    companion object {
        const val MODE_MINUTES = "Every few minutes"
        const val MODE_HOURS = "Every few hours"
        const val MODE_DAILY = "Daily"
        const val MODE_WEEKLY = "Weekly"
        const val MODE_MONTHLY = "Monthly"
        const val CONTENT_SAFE = "Safe"
        const val CONTENT_SKETCHY = "Sketchy"
        const val CONTENT_NSFW = "NSFW (18+)"
        val CONTENT_OPTIONS = listOf(
            CONTENT_SAFE,
            CONTENT_SKETCHY,
            CONTENT_NSFW,
            "Safe + Sketchy",
            "Sketchy + NSFW (18+)",
            "Safe + NSFW (18+)",
            "Safe + Sketchy + NSFW (18+)"
        )

        fun normalizeContent(content: String): String = when (content) {
            "Safe only" -> CONTENT_SAFE
            "NSFW only (18+)" -> CONTENT_NSFW
            in CONTENT_OPTIONS -> content
            else -> CONTENT_SAFE
        }

        fun puritiesFor(content: String): List<String> = when (normalizeContent(content)) {
            CONTENT_SAFE -> listOf("100")
            CONTENT_SKETCHY -> listOf("010")
            CONTENT_NSFW -> listOf("001")
            "Safe + Sketchy" -> listOf("100", "010")
            "Sketchy + NSFW (18+)" -> listOf("010", "001")
            "Safe + NSFW (18+)" -> listOf("100", "001")
            else -> listOf("100", "010", "001")
        }

        val MODES = listOf(MODE_MINUTES, MODE_HOURS, MODE_DAILY, MODE_WEEKLY, MODE_MONTHLY)
        val RESOLUTIONS = listOf(
            "Auto (this device)",
            "Phone portrait 1080x2400",
            "Phone landscape 2400x1080",
            "Phone QHD portrait 1440x3200",
            "Tablet portrait 1600x2560",
            "Tablet landscape 2560x1600",
            "Large tablet portrait 1800x2880",
            "Large tablet landscape 2880x1800"
        )
        val BLOCKED_TERMS = listOf("loli", "shota", "teen", "child", "kid", "young", "school", "underage", "petite")
    }
}

object SettingsStore {
    const val PREFS = "vellpix_settings"

    fun load(context: Context): WallpaperSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return WallpaperSettings(
            source = p.getString("source", "Wallhaven") ?: "Wallhaven",
            query = p.getString("query", "") ?: "",
            category = p.getString("category", "Games") ?: "Games",
            content = WallpaperSettings.normalizeContent(
                p.getString("content", WallpaperSettings.CONTENT_SAFE) ?: WallpaperSettings.CONTENT_SAFE
            ),
            style = p.getString("style", "Any") ?: "Any",
            apiKey = p.getString("apiKey", "") ?: "",
            imageUrl = p.getString("imageUrl", "") ?: "",
            folderUri = p.getString("folderUri", null),
            size = (p.getString("size", "Auto (this device)") ?: "Auto (this device)")
                .takeIf { it in WallpaperSettings.RESOLUTIONS } ?: "Auto (this device)",
            mode = p.getString("mode", WallpaperSettings.MODE_DAILY) ?: WallpaperSettings.MODE_DAILY,
            interval = p.getInt("interval", 60),
            timesPerDay = p.getInt("timesPerDay", 1),
            gapHours = p.getInt("gapHours", 4),
            monthlyCount = p.getInt("monthlyCount", 1),
            atHour = p.getInt("atHour", 9),
            atMinute = p.getInt("atMinute", 0),
            days = p.getString("days", "Mon") ?: "Mon"
        )
    }

    fun save(context: Context, settings: WallpaperSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("source", settings.source)
            .putString("query", settings.query)
            .putString("category", settings.category)
            .putString("content", settings.content)
            .putString("style", settings.style)
            .putString("apiKey", settings.apiKey)
            .putString("imageUrl", settings.imageUrl)
            .putString("folderUri", settings.folderUri)
            .putString("size", settings.size)
            .putString("mode", settings.mode)
            .putInt("interval", settings.interval)
            .putInt("timesPerDay", settings.timesPerDay)
            .putInt("gapHours", settings.gapHours)
            .putInt("monthlyCount", settings.monthlyCount)
            .putInt("atHour", settings.atHour)
            .putInt("atMinute", settings.atMinute)
            .putString("days", settings.days)
            .apply()
    }
}
