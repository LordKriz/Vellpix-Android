package com.lordkriz.vellpix

import android.app.WallpaperManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

class WallpaperWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val isScheduled = inputData.getBoolean(INPUT_SCHEDULED, false)
            if (!ScheduleManager.automaticChangesEnabled(applicationContext)) return Result.success()
            val settings = SettingsStore.load(applicationContext)
            val error = settings.validationError()
            if (error != null) throw IllegalArgumentException(error)
            val image = when (settings.source) {
                "My own folder" -> folderImage(settings)
                "Saved images" -> DownloadStore.randomSavedImage(applicationContext).let { ImageData(it.first, it.second) }
                else -> onlineImage(settings)
            }
            val bitmap = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)
                ?: throw IllegalArgumentException("The selected source did not return a readable image.")
            if (settings.source != "My own folder" && settings.source != "Saved images") {
                DownloadStore.saveDownload(applicationContext, image.bytes, image.extension)
            }
            if (!ScheduleManager.automaticChangesEnabled(applicationContext)) {
                bitmap.recycle()
                return Result.success()
            }
            WallpaperManager.getInstance(applicationContext)
                .setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM)
            bitmap.recycle()

            if (isScheduled && ScheduleManager.automaticChangesEnabled(applicationContext)) {
                ScheduleManager.scheduleNext(applicationContext, settings, replace = false)
            }
            Result.success()
        } catch (e: Exception) {
            Log.w("Vellpix", "Wallpaper update failed", e)
            if (e is WallhavenApiKeyException || e is IllegalArgumentException) {
                Result.failure(workDataOf(ERROR_MESSAGE to (e.message ?: "Wallpaper change failed.")))
            } else Result.retry()
        }
    }

    private fun onlineImage(settings: WallpaperSettings): ImageData {
        val url = when (settings.source) {
            "Wallhaven" -> wallhavenImageUrl(settings)
            "Steam game screenshots" -> steamImageUrl(settings.query)
            "NASA space" -> nasaImageUrl(settings.query)
            "Picsum photos" -> picsumUrl(settings.size)
            else -> throw IllegalArgumentException("Choose a picture source.")
        }
        val bytes = download(url, mapOf("User-Agent" to "Vellpix Android"))
        return ImageData(bytes, imageExtension(bytes))
    }

    private fun folderImage(settings: WallpaperSettings): ImageData {
        val tree = DocumentFile.fromTreeUri(applicationContext, Uri.parse(settings.folderUri))
            ?: throw IllegalArgumentException("Android could not open that folder. Please select it again.")
        val images = tree.listFiles().filter { file ->
            !file.isDirectory && (file.type?.startsWith("image/") == true ||
                file.name?.substringAfterLast('.', "")?.lowercase() in listOf("jpg", "jpeg", "png", "bmp", "webp"))
        }
        if (images.isEmpty()) throw IllegalArgumentException("There are no supported pictures in that folder.")
        val prefs = applicationContext.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getString(LAST_PICK_URI, null)
        val choices = if (images.size > 1) images.filterNot { it.uri.toString() == previous } else images
        val selected = choices.random()
        val bytes = applicationContext.contentResolver.openInputStream(selected.uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Android could not read the selected picture.")
        prefs.edit().putString(LAST_PICK_URI, selected.uri.toString()).apply()
        return ImageData(bytes, imageExtension(bytes))
    }

    private fun wallhavenImageUrl(settings: WallpaperSettings): String {
        val purities = settings.wallhavenPurities
        val usesNonSafePurity = purities.any { it != "100" }
        val nsfw = settings.includesNsfw
        var query = settings.query
        if (query.isBlank()) query = when (settings.category) {
            "Games" -> "video games"
            "Movies" -> "movies"
            else -> ""
        }
        if (nsfw && WallpaperSettings.BLOCKED_TERMS.any { query.contains(it, ignoreCase = true) }) {
            throw IllegalArgumentException("That search term isn't allowed with NSFW.")
        }
        val categories = when {
            settings.category == "Anime" -> listOf("010")
            settings.style == "IRL (real people)" -> listOf("001")
            settings.style == "Hentai (drawn)" -> listOf("010")
            nsfw && settings.style == "Any" -> listOf("100", "010", "001")
            !usesNonSafePurity -> listOf("110")
            else -> listOf("111")
        }
        if (nsfw) query += " -loli -shota -teen -schoolgirl"
        val sizeFilter = if (settings.size == "Any screen size") "" else "resolutions=" + screenSize(settings.size)
        val prefs = applicationContext.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
        val previousPurity = prefs.getString(LAST_WALLHAVEN_PURITY, null)
        val previousIndex = purities.indexOf(previousPurity)
        val startIndex = if (previousIndex < 0) 0 else (previousIndex + 1) % purities.size
        val orderedPurities = purities.drop(startIndex) + purities.take(startIndex)
        val previousCategory = prefs.getString(LAST_WALLHAVEN_STYLE_CATEGORY, null)
        val previousCategoryIndex = categories.indexOf(previousCategory)
        val categoryStartIndex = if (previousCategoryIndex < 0) 0 else (previousCategoryIndex + 1) % categories.size
        val orderedCategories = categories.drop(categoryStartIndex) + categories.take(categoryStartIndex)

        for (purity in orderedPurities) {
            for (categoryFilter in orderedCategories) {
                val exact = wallhavenSearch(query, categoryFilter, purity, sizeFilter, settings.apiKey).optJSONArray("data")
                val data = if (exact != null && exact.length() > 0) exact
                    else if (settings.size == "Any screen size") null
                    else wallhavenSearch(query, categoryFilter, purity, "atleast=" + screenSize(settings.size), settings.apiKey).optJSONArray("data")
                if (data != null && data.length() > 0) {
                    prefs.edit()
                        .putString(LAST_WALLHAVEN_PURITY, purity)
                        .putString(LAST_WALLHAVEN_STYLE_CATEGORY, categoryFilter)
                        .apply()
                    return data.getJSONObject(Random.nextInt(data.length())).getString("path")
                }
            }
        }
        throw IllegalStateException("No Wallhaven image matched the selected content and style. Try another search or size.")
    }

    private fun wallhavenSearch(query: String, categories: String, purity: String, filter: String, key: String): JSONObject {
        val url = "https://wallhaven.cc/api/v1/search?q=${encode(query)}&categories=$categories&purity=$purity&sorting=random&$filter"
        val headers = if (purity == "100") emptyMap() else mapOf("X-API-Key" to key)
        return JSONObject(String(download(url, headers), Charsets.UTF_8))
    }

    private fun steamImageUrl(query: String): String {
        val suggestions = listOf("Elden Ring", "Cyberpunk 2077", "The Witcher 3", "Red Dead Redemption 2", "Hollow Knight", "God of War", "Forza Horizon 5")
        val term = query.ifBlank { suggestions.random() }
        val search = JSONObject(String(download("https://store.steampowered.com/api/storesearch/?cc=us&l=en&term=${encode(term)}"), Charsets.UTF_8))
        val found = search.optJSONArray("items") ?: JSONArray()
        if (found.length() == 0) throw IllegalStateException("Steam has no game by that name.")
        val appId = found.getJSONObject(0).getLong("id")
        val detailsRoot = JSONObject(String(download("https://store.steampowered.com/api/appdetails?filters=screenshots&appids=$appId"), Charsets.UTF_8))
        val screenshots = detailsRoot.optJSONObject(appId.toString())?.optJSONObject("data")?.optJSONArray("screenshots")
        if (screenshots == null || screenshots.length() == 0) throw IllegalStateException("Steam has no screenshots for that game.")
        return screenshots.getJSONObject(Random.nextInt(screenshots.length())).getString("path_full")
    }

    private fun nasaImageUrl(query: String): String {
        val term = query.ifBlank { "nebula" }
        val root = JSONObject(String(download("https://images-api.nasa.gov/search?media_type=image&q=${encode(term)}"), Charsets.UTF_8))
        val items = root.getJSONObject("collection").optJSONArray("items") ?: JSONArray()
        if (items.length() == 0) throw IllegalStateException("NASA found no images for that search.")
        val manifestUrl = items.getJSONObject(Random.nextInt(items.length())).getString("href")
        val files = JSONArray(String(download(manifestUrl), Charsets.UTF_8))
        val names = (0 until files.length()).map { files.getString(it) }
        return names.firstOrNull { it.endsWith("~large.jpg") }
            ?: names.firstOrNull { it.endsWith(".jpg") }
            ?: throw IllegalStateException("That NASA image has no jpg. Try again.")
    }

    private fun picsumUrl(size: String): String {
        val (width, height) = if (size == "Auto (this device)" || size == "Any screen size") {
            val metrics = applicationContext.resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        } else {
            val dimensions = Regex("\\d+x\\d+").find(size)?.value
                ?: throw IllegalArgumentException("Choose a valid image size.")
            val parts = dimensions.split('x')
            parts[0].toInt() to parts[1].toInt()
        }
        return "https://picsum.photos/${width.coerceAtLeast(1)}/${height.coerceAtLeast(1)}"
    }

    private fun screenSize(size: String): String = if (size == "Auto (this device)") {
        val metrics = applicationContext.resources.displayMetrics
        "${metrics.widthPixels}x${metrics.heightPixels}"
    } else Regex("\\d+x\\d+").find(size)?.value
        ?: throw IllegalArgumentException("Choose a valid screen resolution.")

    private fun download(address: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 40_000
            connection.instanceFollowRedirects = true
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (connection.responseCode !in 200..299) {
                if (connection.responseCode == 401 && headers.containsKey("X-API-Key")) {
                    throw WallhavenApiKeyException("Wrong Wallhaven API key. Check the key and try again.")
                }
                throw IllegalStateException("Image source returned HTTP ${connection.responseCode}.")
            }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun imageExtension(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte()) return ".jpg"
        if (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) return ".png"
        if (bytes.size >= 2 && bytes[0] == 0x42.toByte() && bytes[1] == 0x4d.toByte()) return ".bmp"
        if (bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP") return ".webp"
        throw IllegalArgumentException("That source did not return a supported image.")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private data class ImageData(val bytes: ByteArray, val extension: String)

    private class WallhavenApiKeyException(message: String) : IllegalArgumentException(message)

    companion object {
        const val SCHEDULE_NAME = "vellpix_wallpaper_schedule"
        const val NOW_NAME = "vellpix_wallpaper_now"
        const val INPUT_SCHEDULED = "vellpix_scheduled_run"
        const val ERROR_MESSAGE = "vellpix_error_message"
        const val LAST_PICK_URI = "vellpix_last_folder_image_uri"
        private const val LAST_WALLHAVEN_PURITY = "last_wallhaven_purity"
        private const val LAST_WALLHAVEN_STYLE_CATEGORY = "last_wallhaven_style_category"
    }
}
