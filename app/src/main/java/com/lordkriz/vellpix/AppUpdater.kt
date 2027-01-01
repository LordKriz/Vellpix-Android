package com.lordkriz.vellpix

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException

data class AppUpdate(val version: String, val downloadUrl: String)
class NoPublishedReleaseException : IOException()

object AppUpdater {
    private const val RELEASE_URL = "https://api.github.com/repos/LordKriz/Vellpix-Android/releases/latest"

    fun check(context: Context): AppUpdate? {
        val connection = (URL(RELEASE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Vellpix-Android")
        }
        val release = try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) throw NoPublishedReleaseException()
            if (connection.responseCode !in 200..299) throw IOException("GitHub returned HTTP ${connection.responseCode}.")
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val version = release.optString("tag_name").removePrefix("v")
        val latestParts = version.split('.').map { it.toIntOrNull() ?: return null }
        val currentParts = BuildConfig.VERSION_NAME.split('.').map { it.toIntOrNull() ?: return null }
        val latest = latestParts + List((currentParts.size - latestParts.size).coerceAtLeast(0)) { 0 }
        val current = currentParts + List((latestParts.size - currentParts.size).coerceAtLeast(0)) { 0 }
        if (latest.zip(current).firstOrNull { it.first != it.second }?.let { it.first > it.second } != true) return null

        val assets = release.optJSONArray("assets") ?: return null
        val apkUrl = (0 until assets.length()).asSequence()
            .map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            ?.optString("browser_download_url")
            ?.takeIf { it.startsWith("https://github.com/") }
            ?: return null
        return AppUpdate(version, apkUrl)
    }

    fun downloadAndInstall(context: Context, update: AppUpdate) {
        val connection = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Vellpix-Android")
        }
        val apk = File(context.cacheDir, "updates/vellpix-update.apk")
        try {
            if (connection.responseCode !in 200..299) error("GitHub could not provide the update.")
            apk.parentFile?.mkdirs()
            connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            connection.disconnect()
        }

        val packageInfo = getPackageInfo(context, apk)
            ?: error("The downloaded file is not a valid Android app.")
        require(packageInfo.packageName == context.packageName) { "This update is for a different app." }
        require(PackageInfoCompat.getLongVersionCode(packageInfo) > currentVersionCode(context)) {
            "The downloaded APK is not newer than this version."
        }

        val apkUri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(install)
    }

    @Suppress("DEPRECATION")
    private fun getPackageInfo(context: Context, apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageArchiveInfo(apk.path, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            context.packageManager.getPackageArchiveInfo(apk.path, 0)
        }

    @Suppress("DEPRECATION")
    private fun currentVersionCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
}
