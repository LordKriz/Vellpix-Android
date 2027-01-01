package com.lordkriz.vellpix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class DownloadedImage(val uri: Uri, val name: String, val modifiedAt: Long, val saved: Boolean)

object DownloadStore {
    private const val DOWNLOAD_FOLDER = "download_folder_uri"
    private const val SAVE_FOLDER = "save_folder_uri"
    private const val LIMIT = "download_limit"
    private const val SAVED_ITEMS = "saved_download_items"
    private const val SAVED_PREFIX = "vellpix-saved-"

    fun downloadFolder(context: Context): String? = prefs(context).getString(DOWNLOAD_FOLDER, null)
    fun saveFolder(context: Context): String? = prefs(context).getString(SAVE_FOLDER, null)
    fun limit(context: Context): Int = prefs(context).getInt(LIMIT, 30).coerceIn(1, 500)

    fun savedImages(context: Context): List<DownloadedImage> {
        val treeUri = saveFolder(context)?.let(Uri::parse)
        val tree = treeUri?.let { DocumentFile.fromTreeUri(context, it) }
        if (tree != null) return tree.listFiles().filter { it.isFile && isImage(it.name.orEmpty()) }
            .map { DownloadedImage(it.uri, it.name.orEmpty(), it.lastModified(), true) }
            .sortedByDescending { it.modifiedAt }
        return defaultSaveDirectory(context).listFiles().orEmpty()
            .filter { it.isFile && isImage(it.name) }
            .map { DownloadedImage(Uri.fromFile(it), it.name, it.lastModified(), true) }
            .sortedByDescending { it.modifiedAt }
    }

    fun randomSavedImage(context: Context): Pair<ByteArray, String> {
        val item = savedImages(context).randomOrNull()
            ?: throw IllegalArgumentException("No saved images yet. Star an image in Downloaded first.")
        val bytes = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Vellpix couldn't read a saved image.")
        val extension = "." + item.name.substringAfterLast('.', "jpg").lowercase()
        return bytes to extension
    }

    fun openDownloadFolder(context: Context): Boolean = openFolder(context, downloadFolder(context), defaultDownloadDirectory(context))
    fun openSaveFolder(context: Context): Boolean = openFolder(context, saveFolder(context), defaultSaveDirectory(context))

    fun configure(context: Context, downloadFolder: String?, saveFolder: String?, limit: Int) {
        prefs(context).edit()
            .putString(DOWNLOAD_FOLDER, downloadFolder)
            .putString(SAVE_FOLDER, saveFolder)
            .putInt(LIMIT, limit.coerceIn(1, 500))
            .apply()
        trimDownloads(context)
    }

    fun list(context: Context): List<DownloadedImage> {
        val savedItems = prefs(context).getStringSet(SAVED_ITEMS, emptySet()).orEmpty()
        val selectedFolder = downloadFolder(context)
        val tree = selectedFolder?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
        if (tree != null) {
            return tree.listFiles().filter { it.isFile && isImage(it.name.orEmpty()) && !it.name.orEmpty().startsWith(SAVED_PREFIX) }
                .map { file ->
                    val name = file.name.orEmpty()
                    DownloadedImage(file.uri, name, file.lastModified(), name.startsWith(SAVED_PREFIX) || file.uri.toString() in savedItems)
                }
                .sortedByDescending { it.modifiedAt }
        }
        return defaultDownloadDirectory(context).listFiles().orEmpty()
            .filter { it.isFile && isImage(it.name) && !it.name.startsWith(SAVED_PREFIX) }
            .map { file -> DownloadedImage(Uri.fromFile(file), file.name, file.lastModified(), file.name.startsWith(SAVED_PREFIX) || Uri.fromFile(file).toString() in savedItems) }
            .sortedByDescending { it.modifiedAt }
    }

    fun saveDownload(context: Context, bytes: ByteArray, extension: String) {
        val name = "vellpix-${System.currentTimeMillis()}$extension"
        val selectedFolder = downloadFolder(context)
        val tree = selectedFolder?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
        if (tree != null) {
            val target = tree.createFile(mimeFor(extension.removePrefix(".")), name)
                ?: error("Android couldn't create a file in the selected download folder.")
            context.contentResolver.openOutputStream(target.uri)?.use { it.write(bytes) }
                ?: error("Android couldn't write to the selected download folder.")
        } else {
            val folder = defaultDownloadDirectory(context)
            if (!folder.exists() && !folder.mkdirs()) error("Vellpix couldn't create its picture folder.")
            File(folder, name).writeBytes(bytes)
        }
        trimDownloads(context)
    }

    fun saveCopy(context: Context, image: DownloadedImage): String {
        val extension = image.name.substringAfterLast('.', "jpg").lowercase()
        val name = "$SAVED_PREFIX${System.currentTimeMillis()}.$extension"
        val saveFolderUri = saveFolder(context)
        val tree = saveFolderUri?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
        if (tree != null) {
            val target = tree.createFile(mimeFor(extension), name)
                ?: error("Android couldn't create a file in the selected save folder.")
            context.contentResolver.openInputStream(image.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri)?.use { output -> input.copyTo(output) }
                    ?: error("Android couldn't write to the selected save folder.")
            } ?: error("Android couldn't read this image.")
            markSaved(context, image.uri, target.uri)
            return name
        }

        val folder = defaultSaveDirectory(context)
        if (!folder.exists() && !folder.mkdirs()) error("Vellpix couldn't create its save folder.")
        val target = File(folder, name)
        context.contentResolver.openInputStream(image.uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Android couldn't read this image.")
        markSaved(context, image.uri, Uri.fromFile(target))
        return name
    }

    fun toggleSaved(context: Context, image: DownloadedImage): Boolean {
        if (!image.saved) {
            saveCopy(context, image)
            return true
        }
        val preferences = prefs(context)
        val copyUri = preferences.getString(copyKey(image.uri), null)?.let(Uri::parse)
        if (copyUri != null) {
            val deleted = if (copyUri.scheme == "file") File(copyUri.path.orEmpty()).delete()
                else DocumentFile.fromSingleUri(context, copyUri)?.delete() == true
            if (!deleted) throw IllegalStateException("Android couldn't remove that image from the save folder.")
        }
        val savedItems = preferences.getStringSet(SAVED_ITEMS, null)?.toMutableSet() ?: mutableSetOf()
        savedItems.remove(image.uri.toString())
        preferences.edit().putStringSet(SAVED_ITEMS, savedItems).remove(copyKey(image.uri)).apply()
        return false
    }

    fun trimDownloads(context: Context) {
        val selectedFolder = downloadFolder(context)
        val tree = selectedFolder?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
        if (tree != null) {
            tree.listFiles().filter {
                it.isFile && it.name.orEmpty().startsWith("vellpix-") &&
                    isImage(it.name.orEmpty()) && !it.name.orEmpty().startsWith(SAVED_PREFIX)
            }
                .sortedByDescending { it.lastModified() }
                .drop(limit(context)).forEach { it.delete() }
            return
        }
        defaultDownloadDirectory(context).listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("vellpix-") && isImage(it.name) && !it.name.startsWith(SAVED_PREFIX) }
            .sortedByDescending { it.lastModified() }
            .drop(limit(context)).forEach { it.delete() }
    }

    fun defaultDownloadDirectory(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
        return File(base, "Vellpix")
    }

    private fun defaultSaveDirectory(context: Context): File = File(defaultDownloadDirectory(context), "Saved")

    private fun prefs(context: Context) = context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
    private fun markSaved(context: Context, uri: Uri, copy: Uri) {
        val preferences = prefs(context)
        val savedItems = preferences.getStringSet(SAVED_ITEMS, null)?.toMutableSet() ?: mutableSetOf()
        savedItems.add(uri.toString())
        preferences.edit().putStringSet(SAVED_ITEMS, savedItems).putString(copyKey(uri), copy.toString()).apply()
    }
    private fun copyKey(uri: Uri): String = "saved_copy_" + Base64.encodeToString(uri.toString().toByteArray(), Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)

    private fun openFolder(context: Context, selected: String?, defaultDirectory: File): Boolean {
        val selectedUri = selected?.let(Uri::parse)
        val folderUri = if (selectedUri != null) {
            runCatching {
                DocumentsContract.buildDocumentUriUsingTree(selectedUri, DocumentsContract.getTreeDocumentId(selectedUri))
            }.getOrDefault(selectedUri)
        } else {
            defaultDirectory.mkdirs()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", defaultDirectory)
        }
        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(folderUri, "vnd.android.document/directory")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(openIntent) }.onSuccess { return true }

        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        if (selectedUri != null && android.os.Build.VERSION.SDK_INT >= 26) {
            picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI, selectedUri)
        }
        return runCatching { context.startActivity(picker); true }.getOrDefault(false)
    }
    private fun isImage(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "bmp", "webp")
    private fun mimeFor(extension: String): String = when (extension) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }
}
