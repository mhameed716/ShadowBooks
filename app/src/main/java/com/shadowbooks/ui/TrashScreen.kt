package com.shadowbooks.ui

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shadowbooks.store.DeviceTrashItem
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.TrashBin
import com.shadowbooks.store.TrashItem
import com.shadowbooks.store.TrashReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TrBg = Color(0xFF071326)
private val TrSurface = Color(0xFF0F1F36)
private val TrCard = Color(0xFF13233A)
private val TrCardAlt = Color(0xFF1A2F4D)
private val TrLine = Color(0xFF233B5C)
private val TrCyan = Color(0xFF65D4FA)
private val TrCyanInk = Color(0xFF041C2B)
private val TrMuted = Color(0xFF9DADC0)
private val TrWarn = Color(0xFFFFD166)
private val TrDanger = Color(0xFFFF9D9D)

private enum class TrashFilter(val label: String) {
    All("الكل"),
    Deleted("محذوفة"),
    Updates("نسخ التحديث"),
    Device("ملفات الهاتف"),
}

private enum class TrashSort(val label: String) {
    Newest("الأحدث"),
    Oldest("الأقدم"),
    Largest("الأكبر حجمًا"),
    Name("الاسم"),
}

/**
 * Full-screen «سلة المهملات» in dark Navy & Cyan with search, category filters,
 * sorting, multi-select batch restore/delete, remaining-days badges, Android 11+
 * MediaStore phone PDF handling, and dedicated Trash Settings.
 */
@Composable
fun TrashScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = TrashBin.version

    val appItems = remember(version) { TrashBin.items(context) }
    val deviceItems = remember(version) { TrashBin.deviceItems(context) }
    val retentionDays = remember(version) { TrashBin.retentionDays(context) }
    val archiveOnUpdate = remember(version) { TrashBin.isArchiveOnUpdateEnabled(context) }
    val totalCount = appItems.size + deviceItems.size
    val totalBytes = remember(appItems, deviceItems) {
        appItems.sumOf(TrashItem::size) + deviceItems.sumOf(DeviceTrashItem::size)
    }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(TrashFilter.All) }
    var sort by rememberSaveable { mutableStateOf(TrashSort.Newest) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }

    var selectMode by remember { mutableStateOf(false) }
    val selectedAppIds = remember { mutableStateListOf<String>() }
    var busyId by remember { mutableStateOf<String?>(null) }
    var batchBusy by remember { mutableStateOf(false) }

    var foreverItem by remember { mutableStateOf<TrashItem?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    var restoreDeviceTargetId by rememberSaveable { mutableStateOf("") }
    var deleteDeviceTargetId by rememberSaveable { mutableStateOf("") }

    val restoreDeviceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val targetId = restoreDeviceTargetId
        restoreDeviceTargetId = ""
        val target = TrashBin.deviceItems(context).firstOrNull { it.id == targetId }
        if (result.resultCode == Activity.RESULT_OK) {
            if (target != null) TrashBin.removeDeviceFile(context, target)
            Toast.makeText(context, "تمت استعادة ملف الهاتف بنجاح", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "أُلغيت الاستعادة؛ بقي الملف في السلة", Toast.LENGTH_SHORT).show()
        }
    }

    val deleteDeviceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val targetId = deleteDeviceTargetId
        deleteDeviceTargetId = ""
        val target = TrashBin.deviceItems(context).firstOrNull { it.id == targetId }
        if (result.resultCode == Activity.RESULT_OK) {
            if (target != null) TrashBin.removeDeviceFile(context, target)
            Toast.makeText(context, "تم حذف ملف الهاتف نهائيًا", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "أُلغي الحذف؛ بقي الملف في السلة", Toast.LENGTH_SHORT).show()
        }
    }

    fun restorePhoneFile(item: DeviceTrashItem) {
        if (Build.VERSION.SDK_INT < 30) {
            Toast.makeText(context, "استعادة ملفات الهاتف تتطلب Android 11 أو أحدث.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val request = MediaStore.createTrashRequest(
                context.contentResolver,
                listOf(Uri.parse(item.uri)),
                false,
            )
            restoreDeviceTargetId = item.id
            restoreDeviceLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            restoreDeviceTargetId = ""
            Toast.makeText(context, "تعذّرت استعادة الملف من سلة النظام.", Toast.LENGTH_LONG).show()
        }
    }

    fun permanentlyDeletePhoneFile(item: DeviceTrashItem) {
        if (Build.VERSION.SDK_INT < 30) {
            Toast.makeText(context, "الحذف النهائي لملفات الهاتف يتطلب Android 11 أو أحدث.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val request = MediaStore.createDeleteRequest(
                context.contentResolver,
                listOf(Uri.parse(item.uri)),
            )
            deleteDeviceTargetId = item.id
            deleteDeviceLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            deleteDeviceTargetId = ""
            Toast.makeText(context, "تعذّر طلب الحذف النهائي من Android.", Toast.LENGTH_LONG).show()
        }
    }

    val normalizedQuery = searchQuery.trim().lowercase()
    val visibleAppItems = remember(appItems, filter, sort, normalizedQuery) {
        val byFilter = when (filter) {
            TrashFilter.All -> appItems
            TrashFilter.Deleted -> appItems.filter { it.reason == TrashReason.DELETED }
            TrashFilter.Updates -> appItems.filter { it.reason != TrashReason.DELETED }
            TrashFilter.Device -> emptyList()
        }
        val byQuery = if (normalizedQuery.isEmpty()) {
            byFilter
        } else {
            byFilter.filter { trashDisplayName(it).lowercase().contains(normalizedQuery) }
        }
        when (sort) {
            TrashSort.Newest -> byQuery.sortedByDescending(TrashItem::deletedAt)
            TrashSort.Oldest -> byQuery.sortedBy(TrashItem::deletedAt)
            TrashSort.Largest -> byQuery.sortedByDescending(TrashItem::size)
            TrashSort.Name -> byQuery.sortedBy { trashDisplayName(it).lowercase() }
        }
    }
    val visibleDeviceItems = remember(deviceItems, filter, sort, normalizedQuery) {
        if (filter == TrashFilter.Deleted || filter == TrashFilter.Updates) return@remember emptyList()
        val byQuery = if (normalizedQuery.isEmpty()) {
            deviceItems
        } else {
            deviceItems.filter { it.displayName.lowercase().contains(normalizedQuery) }
        }
        when (sort) {
            TrashSort.Newest -> byQuery.sortedByDescending(DeviceTrashItem::deletedAt)
            TrashSort.Oldest -> byQuery.sortedBy(DeviceTrashItem::deletedAt)
            TrashSort.Largest -> byQuery.sortedByDescending(DeviceTrashItem::size)
            TrashSort.Name -> byQuery.sortedBy { it.displayName.lowercase() }
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                showSettings -> showSettings = false
                selectMode -> {
                    selectMode = false
                    selectedAppIds.clear()
                }
                else -> onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            BackHandler {
                when {
                    showSettings -> showSettings = false
                    selectMode -> {
                        selectMode = false
                        selectedAppIds.clear()
                    }
                    else -> onDismiss()
                }
            }

            if (showSettings) {
                TrashSettingsScreen(
                    retentionDays = retentionDays,
                    archiveOnUpdate = archiveOnUpdate,
                    hasAppItems = appItems.isNotEmpty(),
                    onRetentionChange = { TrashBin.setRetentionDays(context, it) },
                    onArchiveOnUpdateChange = { TrashBin.setArchiveOnUpdateEnabled(context, it) },
                    onPurgeExpiredNow = {
                        val removed = TrashBin.purgeExpired(context)
                        val msg = if (removed == 0) {
                            "لا توجد ملفات منتهية الصلاحية حاليًا."
                        } else {
                            "تم حذف $removed ملف منتهي الصلاحية."
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onEmptyAll = { confirmEmpty = true },
                    onBack = { showSettings = false },
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TrBg)
                        .safeDrawingPadding(),
                ) {
                    // Top bar
                    if (selectMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TrSurface)
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    selectMode = false
                                    selectedAppIds.clear()
                                },
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "إلغاء التحديد", tint = Color.White)
                            }
                            Text(
                                text = if (selectedAppIds.isEmpty()) "تحديد الملفات" else "تم تحديد ${selectedAppIds.size}",
                                color = Color.White,
                                fontFamily = SettingsFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                modifier = Modifier.weight(1f),
                            )
                            val allSelected = visibleAppItems.isNotEmpty() &&
                                visibleAppItems.all { it.id in selectedAppIds }
                            IconButton(
                                onClick = {
                                    if (allSelected) {
                                        selectedAppIds.clear()
                                    } else {
                                        selectedAppIds.clear()
                                        selectedAppIds.addAll(visibleAppItems.map(TrashItem::id))
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.SelectAll,
                                    contentDescription = "تحديد الكل",
                                    tint = if (allSelected) TrCyan else Color.White,
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TrSurface)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = TrCyan)
                            }
                            Text(
                                text = "سلة المهملات",
                                color = Color.White,
                                fontFamily = SettingsFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                IconButton(onClick = { showTopMenu = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "خيارات السلة", tint = Color.White)
                                }
                                DropdownMenu(
                                    expanded = showTopMenu,
                                    onDismissRequest = { showTopMenu = false },
                                    containerColor = TrCardAlt,
                                ) {
                                    if (appItems.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("تحديد", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp) },
                                            onClick = {
                                                showTopMenu = false
                                                selectMode = true
                                                selectedAppIds.clear()
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("إعدادات السلة", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp) },
                                        onClick = {
                                            showTopMenu = false
                                            showSettings = true
                                        },
                                    )
                                    if (appItems.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("إفراغ السلة", color = TrDanger, fontFamily = SettingsFont, fontSize = 14.sp) },
                                            onClick = {
                                                showTopMenu = false
                                                confirmEmpty = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Summary banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(TrCard)
                            .border(1.dp, TrLine.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(TrCyan.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = TrCyan, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (totalCount == 0) {
                                    "السلة فارغة"
                                } else {
                                    "$totalCount ملف · ${formatCompactBytes(totalBytes)}"
                                },
                                color = Color.White,
                                fontFamily = SettingsFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = formatRetentionLabel(retentionDays),
                                color = TrMuted,
                                fontFamily = SettingsFont,
                                fontSize = 11.sp,
                            )
                        }
                        if (appItems.isNotEmpty() && !selectMode) {
                            TextButton(onClick = { confirmEmpty = true }) {
                                Text("إفراغ", color = TrDanger, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    if (totalCount > 0) {
                        // Search + sort row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text("ابحث في السلة…", color = TrMuted, fontFamily = SettingsFont, fontSize = 13.sp)
                                },
                                leadingIcon = {
                                    Icon(Icons.Filled.Search, contentDescription = null, tint = TrMuted, modifier = Modifier.size(19.dp))
                                },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Filled.Close, contentDescription = "مسح", tint = TrMuted, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = TrCyan,
                                    unfocusedBorderColor = TrLine,
                                    focusedContainerColor = TrCard,
                                    unfocusedContainerColor = TrCard,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = TrCyan,
                                ),
                            )
                            Box {
                                IconButton(
                                    onClick = { showSortMenu = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(TrCard)
                                        .border(1.dp, TrLine, RoundedCornerShape(14.dp)),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "ترتيب", tint = TrCyan)
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    containerColor = TrCardAlt,
                                ) {
                                    TrashSort.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    option.label,
                                                    color = if (option == sort) TrCyan else Color.White,
                                                    fontFamily = SettingsFont,
                                                    fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 13.sp,
                                                )
                                            },
                                            onClick = {
                                                sort = option
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Filter chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TrashFilter.entries.forEach { tab ->
                                val selected = tab == filter
                                val chipCount = when (tab) {
                                    TrashFilter.All -> totalCount
                                    TrashFilter.Deleted -> appItems.count { it.reason == TrashReason.DELETED }
                                    TrashFilter.Updates -> appItems.count { it.reason != TrashReason.DELETED }
                                    TrashFilter.Device -> deviceItems.size
                                }
                                Text(
                                    text = "${tab.label} ($chipCount)",
                                    color = if (selected) TrCyanInk else TrMuted,
                                    fontFamily = SettingsFont,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (selected) TrCyan else TrCard)
                                        .border(1.dp, if (selected) TrCyan else TrLine, RoundedCornerShape(999.dp))
                                        .clickable(role = Role.Tab) { filter = tab }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    // List or empty state
                    if (visibleAppItems.isEmpty() && visibleDeviceItems.isEmpty()) {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = null,
                                tint = TrMuted.copy(alpha = 0.55f),
                                modifier = Modifier.size(56.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (totalCount == 0) "سلة المهملات فارغة" else "لا توجد ملفات مطابقة للبحث",
                                color = Color.White,
                                fontFamily = SettingsFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(visibleAppItems, key = { "app:${it.id}" }) { item ->
                                val isSelected = item.id in selectedAppIds
                                TrashAppItemCard(
                                    item = item,
                                    retentionDays = retentionDays,
                                    selectMode = selectMode,
                                    selected = isSelected,
                                    busy = busyId == item.id || batchBusy,
                                    anyBusy = busyId != null || batchBusy,
                                    onClick = {
                                        if (selectMode) {
                                            if (isSelected) selectedAppIds.remove(item.id)
                                            else selectedAppIds.add(item.id)
                                        }
                                    },
                                    onLongPress = {
                                        if (!selectMode) {
                                            selectMode = true
                                            selectedAppIds.clear()
                                            selectedAppIds.add(item.id)
                                        }
                                    },
                                    onRestore = {
                                        busyId = item.id
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                TrashBin.restore(context, item)
                                            }
                                            busyId = null
                                            val message = when {
                                                !result.success -> "تعذّرت استعادة الملف."
                                                result.swappedCurrentToTrash && result.hasNewerUpdate ->
                                                    "تمت الاستعادة ونُقلت النسخة الحالية للسلة · يتوفر تحديث"
                                                result.swappedCurrentToTrash ->
                                                    "تمت الاستعادة ونُقلت النسخة الحالية إلى السلة"
                                                result.hasNewerUpdate ->
                                                    "تمت الاستعادة · يتوفر تحديث أحدث"
                                                else -> "تمت استعادة الملف بنجاح"
                                            }
                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                        }
                                    },
                                    onDelete = { foreverItem = item },
                                )
                            }

                            if (visibleDeviceItems.isNotEmpty()) {
                                item(key = "hdr:device") {
                                    Text(
                                        text = "ملفات الهاتف",
                                        color = TrCyan,
                                        fontFamily = SettingsFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                    )
                                }
                                items(visibleDeviceItems, key = { "dev:${it.id}" }) { devItem ->
                                    TrashDeviceItemCard(
                                        item = devItem,
                                        retentionDays = retentionDays,
                                        enabled = busyId == null && !batchBusy,
                                        onRestore = { restorePhoneFile(devItem) },
                                        onDelete = { permanentlyDeletePhoneFile(devItem) },
                                    )
                                }
                            }
                        }
                    }

                    // Bottom bar for multi-select actions
                    if (selectMode) {
                        val hasSelection = selectedAppIds.isNotEmpty() && !batchBusy
                        HorizontalDivider(color = TrLine)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TrSurface)
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = hasSelection) {
                                        val targets = appItems.filter { it.id in selectedAppIds }
                                        if (targets.isEmpty()) return@clickable
                                        batchBusy = true
                                        scope.launch {
                                            var restored = 0
                                            withContext(Dispatchers.IO) {
                                                for (t in targets) {
                                                    if (TrashBin.restore(context, t).success) restored++
                                                }
                                            }
                                            batchBusy = false
                                            selectedAppIds.clear()
                                            selectMode = false
                                            Toast.makeText(
                                                context,
                                                "تمت استعادة $restored من ${targets.size} ملف",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (batchBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TrCyan)
                                } else {
                                    Icon(
                                        Icons.Filled.Restore,
                                        contentDescription = "استعادة المحدد",
                                        tint = if (hasSelection) TrCyan else TrMuted.copy(alpha = 0.4f),
                                    )
                                }
                                Text(
                                    "استعادة",
                                    color = if (hasSelection) TrCyan else TrMuted.copy(alpha = 0.4f),
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = hasSelection) { confirmBatchDelete = true }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    Icons.Filled.DeleteForever,
                                    contentDescription = "حذف نهائي",
                                    tint = if (hasSelection) TrDanger else TrMuted.copy(alpha = 0.4f),
                                )
                                Text(
                                    "حذف نهائي",
                                    color = if (hasSelection) TrDanger else TrMuted.copy(alpha = 0.4f),
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }

            // Double-confirmation dialogs
            val singleTarget = foreverItem
            if (singleTarget != null) {
                ConfirmTwiceDialog(
                    what = trashDisplayName(singleTarget),
                    note = "حذف نهائي من سلة المهملات ولا يمكن التراجع عنه.",
                    confirmLabel = "حذف نهائي",
                    onDismiss = { foreverItem = null },
                    onConfirmed = {
                        TrashBin.deleteForever(context, singleTarget)
                        foreverItem = null
                    },
                )
            }
            if (confirmBatchDelete) {
                val targets = appItems.filter { it.id in selectedAppIds }
                ConfirmTwiceDialog(
                    what = "${targets.size} ملف محدد",
                    note = "سيُحذف نهائيًا من سلة المهملات ولا يمكن التراجع عنه.",
                    confirmLabel = "حذف نهائي",
                    onDismiss = { confirmBatchDelete = false },
                    onConfirmed = {
                        val removed = TrashBin.deleteForeverBatch(context, targets)
                        selectedAppIds.clear()
                        selectMode = false
                        confirmBatchDelete = false
                        Toast.makeText(context, "تم حذف $removed ملف نهائيًا", Toast.LENGTH_SHORT).show()
                    },
                )
            }
            if (confirmEmpty) {
                ConfirmTwiceDialog(
                    what = "جميع ملفات التطبيق في السلة (${appItems.size})",
                    note = "حذف نهائي لا يمكن التراجع عنه (ملفات الهاتف تُحذف بشكل منفصل عبر النظام).",
                    confirmLabel = "إفراغ السلة",
                    onDismiss = { confirmEmpty = false },
                    onConfirmed = {
                        TrashBin.emptyAll(context)
                        selectedAppIds.clear()
                        selectMode = false
                        confirmEmpty = false
                        Toast.makeText(context, "تم إفراغ سلة المهملات", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashAppItemCard(
    item: TrashItem,
    retentionDays: Int,
    selectMode: Boolean,
    selected: Boolean,
    busy: Boolean,
    anyBusy: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val (categoryLabel, categoryIcon) = trashCategory(item.dest)
    val reasonText = when (item.reason) {
        TrashReason.REPLACED_BY_UPDATE -> "نسخة قبل التحديث"
        TrashReason.SWAPPED_ON_RESTORE -> "نسخة سابقة"
        TrashReason.DELETED -> "محذوف"
    }
    val remaining = TrashBin.remainingDays(item.deletedAt, retentionDays)
    val remainingText = when (remaining) {
        null -> null
        0 -> "ينتهي اليوم"
        1 -> "متبقٍ يوم واحد"
        2 -> "متبقٍ يومان"
        in 3..10 -> "متبقٍ $remaining أيام"
        else -> "متبقٍ $remaining يومًا"
    }
    val revText = if (item.rev > 0) " · إصدار ${item.rev}" else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) TrCardAlt else TrCard)
            .border(1.dp, if (selected) TrCyan else TrLine.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(
                    checkedColor = TrCyan,
                    uncheckedColor = TrMuted,
                    checkmarkColor = TrCyanInk,
                ),
            )
            Spacer(Modifier.width(4.dp))
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(TrCardAlt),
            contentAlignment = Alignment.Center,
        ) {
            Icon(categoryIcon, contentDescription = null, tint = TrCyan, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = trashDisplayName(item),
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$categoryLabel · $reasonText$revText",
                color = if (item.reason == TrashReason.DELETED) TrMuted else TrWarn,
                fontFamily = SettingsFont,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(formatCompactBytes(item.size))
                    append(" · ")
                    append(formatTrashAge(item.deletedAt))
                    if (remainingText != null) {
                        append(" · ")
                        append(remainingText)
                    }
                },
                color = TrMuted,
                fontFamily = SettingsFont,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!selectMode) {
            IconButton(enabled = !anyBusy, onClick = onRestore) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TrCyan)
                } else {
                    Icon(Icons.Filled.Restore, contentDescription = "استعادة", tint = TrCyan)
                }
            }
            IconButton(enabled = !anyBusy, onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف نهائي", tint = TrDanger)
            }
        }
    }
}

@Composable
private fun TrashDeviceItemCard(
    item: DeviceTrashItem,
    retentionDays: Int,
    enabled: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val remaining = TrashBin.remainingDays(item.deletedAt, retentionDays)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TrCard)
            .border(1.dp, TrLine.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(TrCardAlt),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.PhoneAndroid, contentDescription = null, tint = TrWarn, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = item.displayName.removeSuffix(".pdf"),
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append("ملف هاتف")
                    if (item.size > 0L) append(" · ${formatCompactBytes(item.size)}")
                    append(" · ${formatTrashAge(item.deletedAt)}")
                    if (remaining != null) append(" · متبقٍ $remaining يوم")
                },
                color = TrMuted,
                fontFamily = SettingsFont,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(enabled = enabled, onClick = onRestore) {
            Icon(Icons.Filled.Restore, contentDescription = "استعادة", tint = TrCyan)
        }
        IconButton(enabled = enabled, onClick = onDelete) {
            Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف نهائي", tint = TrDanger)
        }
    }
}

@Composable
private fun TrashSettingsScreen(
    retentionDays: Int,
    archiveOnUpdate: Boolean,
    hasAppItems: Boolean,
    onRetentionChange: (Int) -> Unit,
    onArchiveOnUpdateChange: (Boolean) -> Unit,
    onPurgeExpiredNow: () -> Unit,
    onEmptyAll: () -> Unit,
    onBack: () -> Unit,
) {
    var showRetentionDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TrBg)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TrSurface)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = TrCyan)
            }
            Text(
                text = "إعدادات سلة المهملات",
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "الاحتفاظ والتحديث",
                    color = TrCyan,
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TrCard)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showRetentionDialog = true }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("مدة الاحتفاظ التلقائي", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                            Text(formatRetentionChoice(retentionDays), color = TrMuted, fontFamily = SettingsFont, fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.ChevronLeft, contentDescription = null, tint = TrMuted)
                    }
                    HorizontalDivider(color = TrLine.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onArchiveOnUpdateChange(!archiveOnUpdate) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("حفظ النسخة القديمة عند التحديث", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                            Text(
                                "أرشفة النسخة السابقة تلقائيًا في السلة",
                                color = TrMuted,
                                fontFamily = SettingsFont,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = archiveOnUpdate,
                            onCheckedChange = onArchiveOnUpdateChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = TrCyanInk,
                                checkedTrackColor = TrCyan,
                                uncheckedThumbColor = TrMuted,
                                uncheckedTrackColor = TrCardAlt,
                            ),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "التنظيف",
                    color = TrCyan,
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TrCard)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onPurgeExpiredNow)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.CleaningServices, contentDescription = null, tint = TrCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("تنظيف الملفات المنتهية الآن", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    }
                    HorizontalDivider(color = TrLine.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = hasAppItems, onClick = onEmptyAll)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.DeleteForever,
                            contentDescription = null,
                            tint = if (hasAppItems) TrDanger else TrMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "إفراغ السلة بالكامل",
                            color = if (hasAppItems) TrDanger else TrMuted.copy(alpha = 0.4f),
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (showRetentionDialog) {
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            containerColor = TrCard,
            title = {
                Text("مدة الاحتفاظ التلقائي", color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TrashBin.RETENTION_CHOICES_DAYS.forEach { days ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.RadioButton) {
                                    onRetentionChange(days)
                                    showRetentionDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = days == retentionDays,
                                onClick = {
                                    onRetentionChange(days)
                                    showRetentionDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = TrCyan,
                                    unselectedColor = TrMuted,
                                ),
                            )
                            Text(formatRetentionChoice(days), color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionDialog = false }) {
                    Text("إغلاق", color = TrCyan, fontFamily = SettingsFont)
                }
            },
        )
    }
}

private fun trashDisplayName(item: TrashItem): String =
    item.fileName
        .substringBeforeLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()
        .ifBlank { item.fileName }

private fun trashCategory(dest: String): Pair<String, ImageVector> = when {
    StoreContent.isExamModelDest(dest) -> "اختبار آلي" to Icons.Filled.Bolt
    StoreContent.isBookNarrationDest(dest) -> "الكتاب كاملًا بصوت واحد" to Icons.Filled.Headphones
    StoreContent.isAlarmSoundDest(dest) -> "صوت منبّه" to Icons.Filled.MusicNote
    dest.startsWith("books/study/summaries/") -> "ملخص" to Icons.Filled.Description
    dest.startsWith("books/study/exams/") -> "اختبار" to Icons.Filled.Description
    else -> "كتاب" to Icons.Filled.MenuBook
}

private fun formatTrashAge(deletedAt: Long): String {
    val days = ((System.currentTimeMillis() - deletedAt) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "اليوم"
        days == 1 -> "قبل يوم"
        days == 2 -> "قبل يومين"
        in3to10(days) -> "قبل $days أيام"
        else -> "قبل $days يومًا"
    }
}

private fun in3to10(value: Int): Boolean = value in 3..10

private fun formatRetentionChoice(days: Int): String = when {
    days <= 0 -> "بدون حذف تلقائي"
    days in 3..10 -> "$days أيام"
    else -> "$days يومًا"
}

private fun formatRetentionLabel(days: Int): String = when {
    days <= 0 -> "الاحتفاظ دائم (بدون حذف تلقائي)"
    days in 3..10 -> "حذف تلقائي بعد $days أيام"
    else -> "حذف تلقائي بعد $days يومًا"
}
