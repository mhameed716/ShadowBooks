package com.shadowbooks.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.DevicePdfEntry
import com.shadowbooks.data.DevicePdfLibrary
import com.shadowbooks.data.Favorites
import com.shadowbooks.store.StoreCovers
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

private val DevicePdfNight = Color(0xFF071326)
private val DevicePdfCardColor = Color(0xFF101E32)
private val DevicePdfCyan = Color(0xFF65D4FA)
private val DevicePdfFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

@Composable
fun DevicePdfsScreen(
    onLibrary: () -> Unit,
    onStudyResources: () -> Unit,
    onTimetable: () -> Unit,
    onStore: () -> Unit,
    onOpen: (BookVolume) -> Unit,
) {
    val context = LocalContext.current
    var entries by remember(context) { mutableStateOf(DevicePdfLibrary.load(context)) }
    var discovered by remember(context) { mutableStateOf<List<DevicePdfEntry>>(emptyList()) }
    var hiddenUris by remember(context) { mutableStateOf(DevicePdfLibrary.loadHidden(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<DevicePdfEntry?>(null) }
    var storageGranted by remember(context) { mutableStateOf(hasPhoneFileAccess(context)) }
    var askedPermission by remember { mutableStateOf(false) }

    // Returning from the all-files-access settings (Android 13+) re-checks
    // the switch the student just flipped, then lists everything at once.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                storageGranted = hasPhoneFileAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    suspend fun refreshDiscovered() {
        discovered = withContext(Dispatchers.IO) { DevicePdfLibrary.discover(context) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        storageGranted = granted
    }
    LaunchedEffect(storageGranted) {
        Favorites.load(context)
        if (storageGranted) refreshDiscovered()
    }
    // The moment this screen opens, ask explicitly for file access; once
    // granted, every PDF on the phone is discovered and shown right here.
    LaunchedEffect(Unit) {
        if (!storageGranted && !askedPermission) {
            askedPermission = true
            requestPhoneFileAccess(context) { permissionLauncher.launch(it) }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        if (picked.isNotEmpty()) {
            val accepted = mutableListOf<DevicePdfEntry>()
            var invalidFiles = 0
            var permissionFailures = 0
            picked.forEach { uri ->
                val name = DevicePdfLibrary.displayName(context, uri) ?: uri.lastPathSegment.orEmpty()
                val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                if (!DevicePdfLibrary.looksLikePdf(mimeType, name)) {
                    invalidFiles++
                } else {
                    try {
                        // ACTION_OPEN_DOCUMENT grants access only to the documents the user selected.
                        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        accepted += DevicePdfEntry(uri.toString(), name.ifBlank { context.getString(R.string.device_pdf_unnamed) })
                    } catch (_: Exception) {
                        permissionFailures++
                    }
                }
            }
            val updated = (entries + accepted).distinctBy(DevicePdfEntry::uri)
            val added = updated.size - entries.size
            if (added > 0) {
                DevicePdfLibrary.save(context, updated)
                entries = updated
            }
            when {
                added > 0 -> Toast.makeText(context, context.getString(R.string.device_pdf_added, added), Toast.LENGTH_SHORT).show()
                permissionFailures > 0 -> Toast.makeText(context, R.string.device_pdf_access_failed, Toast.LENGTH_LONG).show()
                invalidFiles > 0 -> Toast.makeText(context, R.string.device_pdf_choose_pdf, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(DevicePdfNight).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 13.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.library_wordmark),
                        contentDescription = "SHADOWBOOKS",
                        modifier = Modifier.width(152.dp).height(30.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    SpinningGearButton(onClick = { showSettings = true })
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.device_pdf_title),
                    color = Color.White,
                    fontFamily = DevicePdfFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp,
                )
                Text(
                    stringResource(R.string.device_pdf_subtitle),
                    color = DevicePdfCyan,
                    fontFamily = DevicePdfFont,
                    fontSize = 14.sp,
                )
            }

            Button(
                onClick = { picker.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF123E59),
                    contentColor = DevicePdfCyan,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(21.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.device_pdf_pick), fontFamily = DevicePdfFont, fontWeight = FontWeight.Bold)
            }

            Text(
                stringResource(R.string.device_pdf_permission_note),
                modifier = Modifier.padding(top = 9.dp, bottom = 6.dp),
                color = Color(0xFFB9C6D8),
                fontFamily = DevicePdfFont,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )

            if (!storageGranted) {
                Button(
                    onClick = {
                        requestPhoneFileAccess(context) { permissionLauncher.launch(it) }
                    },
                    modifier = Modifier.fillMaxWidth().height(46.dp).padding(bottom = 8.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF123E59),
                        contentColor = DevicePdfCyan,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Text(
                        stringResource(R.string.device_pdf_grant),
                        fontFamily = DevicePdfFont,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            val safUris = entries.map { it.uri }.toSet()
            val allEntries = entries + discovered.filterNot {
                it.uri in hiddenUris || it.uri in safUris
            }
            if (allEntries.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF12253B)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = null, tint = DevicePdfCyan, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(
                            stringResource(R.string.device_pdf_empty),
                            color = Color(0xFFE0E9F4),
                            fontFamily = DevicePdfFont,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                Text(
                    stringResource(R.string.device_pdf_count, allEntries.size),
                    modifier = Modifier.padding(bottom = 8.dp),
                    color = DevicePdfCyan,
                    fontFamily = DevicePdfFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                val sortedEntries = remember(allEntries, Favorites.keys) {
                    allEntries.sortedByDescending { Favorites.isFavorite("device:${it.uri}") }
                }
                // Four slim columns of real first-page covers, like a shelf.
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 14.dp),
                ) {
                    gridItems(sortedEntries, key = DevicePdfEntry::uri) { entry ->
                        DevicePdfCard(
                            entry = entry,
                            onOpen = { onOpen(entry.asVolume()) },
                            onRemove = { removeTarget = entry },
                        )
                    }
                }
            }
        }
        HomeBottomNavigation(
            selected = HomeTab.DevicePdfs,
            onLibrary = onLibrary,
            onStudyResources = onStudyResources,
            onTimetable = onTimetable,
            onDevicePdfs = {},
            onStore = onStore,
        )
    }

    removeTarget?.let { entry ->
        ConfirmTwiceDialog(
            what = entry.displayName,
            note = "سيُزال من قائمة ملفات الهاتف فقط؛ الملف نفسه يبقى في هاتفك.",
            confirmLabel = "نعم، أزِل",
            onDismiss = { removeTarget = null },
            onConfirmed = {
                removeTarget = null
                if (entries.any { it.uri == entry.uri }) {
                    val updated = entries.filterNot { it.uri == entry.uri }
                    DevicePdfLibrary.save(context, updated)
                    entries = updated
                    runCatching {
                        context.contentResolver.releasePersistableUriPermission(
                            Uri.parse(entry.uri),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                } else {
                    // A discovered file is only hidden here; it stays on the phone.
                    val updatedHidden = hiddenUris + entry.uri
                    DevicePdfLibrary.saveHidden(context, updatedHidden)
                    hiddenUris = updatedHidden
                }
            },
        )
    }

    if (showSettings) {
        SettingsSheet(onDismiss = { showSettings = false })
    }
}

@Composable
private fun DevicePdfCard(entry: DevicePdfEntry, onOpen: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val favoriteKey = "device:${entry.uri}"
    val favorite = Favorites.isFavorite(favoriteKey)
    var cover by remember(entry.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(entry.uri) {
        cover = StoreCovers.loadUri(context, Uri.parse(entry.uri), entry.readerKey)
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = DevicePdfCardColor),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // The book's own first page as the cover, tall like a real book.
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.72f).background(Color(0xFF1B2C47)),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = cover
                if (bitmap != null) {
                    Image(
                        bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        Icons.Filled.MenuBook,
                        contentDescription = null,
                        tint = DevicePdfCyan,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = { Favorites.toggle(context, favoriteKey) },
                    modifier = Modifier.align(Alignment.TopEnd).size(28.dp),
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                        tint = if (favorite) Color(0xFFFFC86B) else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.align(Alignment.BottomEnd).size(28.dp),
                ) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.device_pdf_remove, entry.displayName),
                        tint = Color(0xFFE7A0A0),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                entry.displayName.removeSuffix(".pdf"),
                color = Color.White,
                fontFamily = DevicePdfFont,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                lineHeight = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 5.dp),
            )
        }
    }
}

/**
 * Explicit phone-file access: a runtime permission up to Android 12; from
 * Android 13 there is no such runtime grant, so the system's all-files
 * access switch is opened instead and the result read on return.
 */
private fun hasPhoneFileAccess(context: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= 33) {
        android.os.Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

private fun requestPhoneFileAccess(
    context: android.content.Context,
    launchRuntimePermission: (String) -> Unit,
) {
    if (Build.VERSION.SDK_INT >= 33) {
        val intents = listOf(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + context.packageName),
            ),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // Try the next door until the phone opens one.
            }
        }
    } else {
        launchRuntimePermission(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}
