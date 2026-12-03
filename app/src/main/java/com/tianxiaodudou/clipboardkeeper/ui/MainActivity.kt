package com.tianxiaodudou.clipboardkeeper.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tianxiaodudou.clipboardkeeper.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToInt

/** 主界面：列表 + 刷新 / 清空 / 设置，全部使用 Miuix 组件。 */
class MainActivity : ComponentActivity() {

    private var records by mutableStateOf<List<ClipRecord>>(emptyList())
    private var rootGranted by mutableStateOf(false)
    private var expandedIds by mutableStateOf<Set<Long>>(emptySet())
    private var showClearDialog by mutableStateOf(false)
    /** 当前左滑露出删除按钮的记录 */
    private var revealedId by mutableStateOf<Long?>(null)
    /** 等待二次确认删除的记录 */
    private var pendingDelete by mutableStateOf<ClipRecord?>(null)

    /** 包名 → 应用名 / 图标；图标解码和 PM 查询都放在后台线程。 */
    private data class AppEntry(val label: String, val icon: ImageBitmap?)

    private var appInfos by mutableStateOf<Map<String, AppEntry>>(emptyMap())
    private val appInfoCache = HashMap<String, AppEntry>()

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private lateinit var updateReceiver: ClipUpdateReceiver

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateReceiver = ClipUpdateReceiver { if (rootGranted) refresh(false) }
        setContent {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
                MainScreen()
            }
        }
        checkRoot()
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(updateReceiver, ClipUpdateReceiver.intentFilter(), Context.RECEIVER_EXPORTED)
        if (rootGranted) refresh(false)
    }

    override fun onPause() {
        try {
            unregisterReceiver(updateReceiver)
        } catch (_: Throwable) {
        }
        super.onPause()
    }

    private fun checkRoot() {
        Thread {
            val granted = RootShell.ensureRoot()
            runOnUiThread {
                rootGranted = granted
                if (granted) refresh(false) else records = emptyList()
            }
        }.start()
    }

    private fun refresh(manual: Boolean) {
        if (!rootGranted) return
        if (manual) toast(getString(R.string.refreshing))
        ClipSync.refresh(this) { ok, message, inserted, list ->
            if (ok) {
                records = list ?: emptyList()
                loadAppInfos(records)
                if (manual) toast(getString(R.string.refresh_done, inserted))
            } else if (manual) {
                toast(
                    if (message == null) getString(R.string.refresh_busy)
                    else getString(R.string.refresh_failed, message)
                )
            }
        }
    }

    private fun clearAll() {
        ClipSync.clearAll(this) {
            records = emptyList()
            toast(getString(R.string.cleared))
            refresh(false)
        }
    }

    private fun deleteRecord(record: ClipRecord) {
        Thread {
            try {
                ClipDatabase.get(this).deleteById(record.id)
            } catch (_: Throwable) {
            }
            runOnUiThread {
                records = records.filterNot { it.id == record.id }
                if (revealedId == record.id) revealedId = null
                toast(getString(R.string.record_deleted))
            }
        }.start()
    }

    private fun loadAppInfos(list: List<ClipRecord>) {
        val packages = list.map { it.sourcePackage }.distinct()
        val missing = synchronized(appInfoCache) { packages.filter { !appInfoCache.containsKey(it) } }
        if (missing.isEmpty()) {
            appInfos = synchronized(appInfoCache) { currentInfos(packages) }
            return
        }
        Thread {
            val pm = applicationContext.packageManager
            val resolved = HashMap<String, AppEntry>(missing.size)
            for (pkg in missing) resolved[pkg] = resolveAppEntry(pm, pkg)
            synchronized(appInfoCache) { appInfoCache.putAll(resolved) }
            runOnUiThread { appInfos = synchronized(appInfoCache) { currentInfos(packages) } }
        }.start()
    }

    private fun currentInfos(packages: List<String>): Map<String, AppEntry> =
        packages.mapNotNull { pkg -> appInfoCache[pkg]?.let { pkg to it } }.toMap()

    private fun resolveAppEntry(pm: PackageManager, pkg: String): AppEntry = try {
        val info = pm.getApplicationInfo(pkg, 0)
        AppEntry(
            pm.getApplicationLabel(info).toString(),
            pm.getApplicationIcon(info).toImageBitmapOrNull()
        )
    } catch (_: Throwable) {
        // 应用已卸载或包名无效时回退到包名
        AppEntry(pkg, null)
    }

    private fun Drawable.toImageBitmapOrNull(): ImageBitmap? = runCatching {
        // 按显示尺寸解码，避免把 300+px 的自适应图标整张留在内存里
        val size = (resources.displayMetrics.density * 18f).roundToInt().coerceIn(48, 96)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, size, size)
        draw(Canvas(bitmap))
        bitmap.asImageBitmap()
    }.getOrNull()

    private fun copy(label: String, text: String) {
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
            toast(getString(R.string.copied, label))
        } catch (_: Throwable) {
            toast(getString(R.string.copy_failed, getString(R.string.refresh_internal)))
        }
    }

    private fun toggleExpanded(record: ClipRecord) {
        expandedIds = if (expandedIds.contains(record.id)) expandedIds - record.id
        else expandedIds + record.id
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun MainScreen() {
        Scaffold(
            modifier = Modifier.fillMaxSize()
                .background(AppColors.pageBackground())
                .systemBarsPadding(),
            topBar = {
                AppTopBar(
                    title = getString(R.string.app_name),
                    actions = {
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, text = getString(R.string.refresh), onClick = { refresh(true) })
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, text = getString(R.string.clear), onClick = { showClearDialog = true })
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, 
                            text = getString(R.string.settings),
                            onClick = { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
                        )
                    }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (!rootGranted) {
                    AppCard(modifier = Modifier.fillMaxWidth().padding(AppDims.CardPadding)) {
                        Text(
                            text = getString(R.string.root_missing),
                            color = Color(0xFFB25000),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(AppDims.CardPadding)
                        )
                    }
                }
                if (records.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = getString(R.string.empty_list), fontSize = 15.sp, color = Color.Gray)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(AppDims.PagePadding),
                        verticalArrangement = Arrangement.spacedBy(AppDims.Gap)
                    ) {
                        items(records, key = { it.id }) { record ->
                            ClipCard(record)
                        }
                    }
                }
            }
            if (showClearDialog) {
                OverlayDialog(
                    title = getString(R.string.clear_confirm_title),
                    summary = getString(R.string.clear_confirm_msg),
                    show = true,
                    onDismissRequest = { showClearDialog = false }
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, 
                            text = getString(R.string.cancel),
                            onClick = { showClearDialog = false },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, 
                            text = getString(R.string.confirm),
                            onClick = {
                                showClearDialog = false
                                clearAll()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            val toDelete = pendingDelete
            if (toDelete != null) {
                OverlayDialog(
                    title = getString(R.string.record_delete_title),
                    summary = getString(R.string.record_delete_msg),
                    show = true,
                    onDismissRequest = { pendingDelete = null }
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius,
                            text = getString(R.string.cancel),
                            onClick = { pendingDelete = null },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius,
                            text = getString(R.string.confirm),
                            onClick = {
                                pendingDelete = null
                                deleteRecord(toDelete)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun ClipCard(record: ClipRecord) {
        val blocked = record.operation == "blocked"
        val isWrite = record.operation == "write"
        val badge = when {
            blocked -> getString(R.string.op_blocked)
            isWrite -> getString(R.string.op_write)
            else -> getString(R.string.op_read)
        }
        val badgeColor = when {
            blocked -> Color(0xFFD32F2F)
            isWrite -> Color(0xFF1565C0)
            else -> Color.Gray
        }
        val expanded = expandedIds.contains(record.id)

        val revealed = revealedId == record.id
        val revealWidth = with(LocalDensity.current) { 76.dp.toPx() }
        var dragging by remember(record.id) { mutableStateOf(false) }
        var targetX by remember(record.id) { mutableFloatStateOf(if (revealed) -revealWidth else 0f) }
        val offsetX by animateFloatAsState(
            targetValue = targetX,
            animationSpec = if (dragging) snap() else tween(160),
            label = "record-swipe"
        )
        LaunchedEffect(revealed) {
            targetX = if (revealed) -revealWidth else 0f
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.matchParentSize(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(76.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFD32F2F))
                        .clickable {
                            revealedId = null
                            pendingDelete = record
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = getString(R.string.record_delete),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            AppCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                    .pointerInput(record.id, revealWidth) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true },
                            onDragCancel = {
                                dragging = false
                                val open = revealed
                                targetX = if (open) -revealWidth else 0f
                            },
                            onDragEnd = {
                                val open = targetX < -revealWidth / 2f
                                dragging = false
                                targetX = if (open) -revealWidth else 0f
                                revealedId = if (open) record.id
                                else if (revealedId == record.id) null else revealedId
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                targetX = (targetX + dragAmount).coerceIn(-revealWidth, 0f)
                            }
                        )
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (revealed) revealedId = null else toggleExpanded(record)
                            },
                            onLongClick = { copy(getString(R.string.copy_content), record.content) }
                        )
                        .padding(AppDims.CardPadding)
                ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = badge,
                        color = badgeColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = timeFormat.format(Date(record.timestamp)),
                        fontSize = 12.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val app = appInfos[record.sourcePackage]
                val appIcon = app?.icon
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { },
                            onLongClick = { copy(getString(R.string.copy_package), record.sourcePackage) }
                        )
                ) {
                    if (appIcon != null) {
                        Image(
                            bitmap = appIcon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = app?.label ?: record.sourcePackage,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = record.content,
                    fontSize = 13.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis
                )
                }
            }
        }
    }
}
