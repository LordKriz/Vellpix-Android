package com.lordkriz.vellpix

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DownloadedScreen() {
    val context = LocalContext.current
    var downloadFolder by remember { mutableStateOf(DownloadStore.downloadFolder(context)) }
    var saveFolder by remember { mutableStateOf(DownloadStore.saveFolder(context)) }
    var limitText by remember { mutableStateOf(DownloadStore.limit(context).toString()) }
    var images by remember { mutableStateOf(DownloadStore.list(context)) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh() { images = DownloadStore.list(context) }
    fun persist() {
        DownloadStore.configure(context, downloadFolder, saveFolder, limitText.toIntOrNull() ?: DownloadStore.limit(context))
        refresh()
    }

    val downloadFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            downloadFolder = uri.toString()
            persist()
            status = "Download folder updated."
        }
    }
    val saveFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            saveFolder = uri.toString()
            persist()
            status = "Save folder updated."
        }
    }

    LaunchedEffect(Unit) { refresh() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Downloaded", style = MaterialTheme.typography.headlineMedium)
        FolderChoice(
            "Custom download folder", downloadFolder, "Use Vellpix's default folder",
            { downloadFolderPicker.launch(null) },
            { downloadFolder = null; persist(); status = "Using Vellpix's default download folder." },
            { if (!DownloadStore.openDownloadFolder(context)) status = "No file manager can open that folder." }
        )
        FolderChoice(
            "Save folder", saveFolder, "Use Vellpix's default saved folder",
            { saveFolderPicker.launch(null) },
            { saveFolder = null; persist(); status = "Using Vellpix's default save folder." },
            { if (!DownloadStore.openSaveFolder(context)) status = "No file manager can open that folder." }
        )
        OutlinedTextField(
            value = limitText,
            onValueChange = { value ->
                if (value.all(Char::isDigit)) {
                    limitText = value
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Download limit") },
            supportingText = { Text("1–500 downloaded images. Starred saved copies are excluded.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )
        OutlinedButton(
            onClick = {
                val entered = limitText.toIntOrNull()
                if (entered == null || entered !in 1..500) status = "Enter a limit from 1 to 500."
                else { persist(); status = "Download limit updated." }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Apply download limit") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${images.size} images", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { refresh(); status = null }) { Text("Refresh") }
        }
        if (images.isEmpty()) {
            Text("Images downloaded by Vellpix will appear here.", style = MaterialTheme.typography.bodyMedium)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                modifier = Modifier.fillMaxWidth().height(440.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(images, key = { it.uri.toString() }) { image ->
                    ImageTile(image, onSave = {
                        runCatching { DownloadStore.toggleSaved(context, image) }
                            .onSuccess { saved -> status = if (saved) "Saved ${image.name}" else "Removed ${image.name} from the save folder."; refresh() }
                            .onFailure { status = it.message ?: "Couldn't save this image." }
                    })
                }
            }
        }
    }
}

@Composable
private fun FolderChoice(
    label: String,
    uri: String?,
    defaultText: String,
    onChoose: () -> Unit,
    onUseDefault: () -> Unit,
    onOpen: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onChoose, modifier = Modifier.weight(1f)) { Text("Choose folder") }
            OutlinedButton(onClick = onOpen, modifier = Modifier.weight(1f)) { Text("Open folder") }
        }
        Text(uri?.let { Uri.parse(it).lastPathSegment?.substringAfterLast(':') ?: "Selected folder" } ?: defaultText, style = MaterialTheme.typography.bodySmall)
        if (uri != null) TextButton(onClick = onUseDefault) { Text("Use default folder") }
    }
}

@Composable
private fun ImageTile(image: DownloadedImage, onSave: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = image.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(image.uri)?.use { stream ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, bounds)
                    val sample = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 240)
                    context.contentResolver.openInputStream(image.uri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                }
            }.getOrNull()
        }
    }
    Card {
        Column {
            if (bitmap != null) {
                Image(bitmap!!.asImageBitmap(), contentDescription = image.name, modifier = Modifier.fillMaxWidth().height(96.dp), contentScale = ContentScale.Crop)
            } else {
                Text("Image unavailable", modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(image.name.take(12), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                IconButton(onClick = onSave) {
                    if (image.saved) {
                        Icon(Icons.Filled.Star, contentDescription = "Saved")
                    } else {
                        Text("☆", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}
