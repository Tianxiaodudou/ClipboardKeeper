package com.tianxiaodudou.clipboardkeeper.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tianxiaodudou.clipboardkeeper.R
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import kotlin.math.roundToInt

/** 应用读取剪贴板权限：默认全部允许，关掉开关后该应用会读到"空剪贴板"。 */
class ReadPermissionActivity : ComponentActivity() {

    private data class AppItem(val pkg: String, val label: String, val icon: ImageBitmap?)

    private var apps by mutableStateOf<List<AppItem>>(emptyList())
    private var denied by mutableStateOf<Set<String>>(emptySet())
    private var loading by mutableStateOf(true)
    private var rootGranted by mutableStateOf(false)
    private var searching by mutableStateOf(false)
    private var query by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
                Screen()
            }
        }
        load()
    }

    private fun load() {
        Thread {
            val granted = RootShell.ensureRoot()
            val deniedSet = ReadPermissionStore.load()
            val pm = packageManager
            val items = pm.getInstalledApplications(0)
                .asSequence()
                .filter { it.packageName != packageName }
                .map { info ->
                    AppItem(
                        info.packageName,
                        pm.getApplicationLabel(info).toString(),
                        pm.getApplicationIcon(info).toIconBitmap()
                    )
                }
                .sortedBy { it.label.lowercase() }
                .toList()
            runOnUiThread {
                rootGranted = granted
                denied = deniedSet
                apps = items
                loading = false
                if (!granted) toast(getString(R.string.need_root))
            }
        }.start()
    }

    private fun setAllowed(pkg: String, allowed: Boolean) {
        if (!rootGranted) {
            toast(getString(R.string.need_root))
            return
        }
        val next = if (allowed) denied - pkg else denied + pkg
        denied = next
        Thread {
            if (!ReadPermissionStore.save(next)) {
                runOnUiThread { toast(getString(R.string.read_permission_save_failed)) }
            }
        }.start()
    }

    private fun Drawable.toIconBitmap(): ImageBitmap? = runCatching {
        val size = (resources.displayMetrics.density * 24f).roundToInt().coerceIn(48, 96)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, size, size)
        draw(Canvas(bitmap))
        bitmap.asImageBitmap()
    }.getOrNull()

    /** 名称 / 包名模糊匹配：空格分隔多个关键词时要求全部命中 */
    private fun filterApps(list: List<AppItem>, rawQuery: String): List<AppItem> {
        val terms = rawQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return list
        return list.filter { app ->
            val label = app.label.lowercase()
            val pkg = app.pkg.lowercase()
            terms.all { label.contains(it) || pkg.contains(it) }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun Screen() {
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val shown = remember(apps, query) { filterApps(apps, query) }

        Scaffold(
            modifier = Modifier.fillMaxSize()
                .background(AppColors.pageBackground())
                .systemBarsPadding(),
            topBar = {
                Column {
                    AppTopBar(
                        title = getString(R.string.read_permission_title),
                        navigationIcon = {
                            TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, text = getString(R.string.back), onClick = { finish() })
                        },
                        actions = {
                            TextButton(
                                insideMargin = CompactButton.InsideMargin,
                                minHeight = CompactButton.MinHeight,
                                minWidth = CompactButton.MinWidth,
                                cornerRadius = CompactButton.CornerRadius,
                                text = if (searching) getString(R.string.search_close)
                                else getString(R.string.search),
                                onClick = {
                                    if (searching) {
                                        searching = false
                                        query = ""
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                    } else {
                                        searching = true
                                    }
                                }
                            )
                        }
                    )
                    if (searching) {
                        SearchField(query = query, onQueryChange = { query = it })
                    }
                }
            }
        ) { padding ->
            if (loading) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = getString(R.string.read_permission_loading),
                        fontSize = 14.sp,
                        color = Color.Gray
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(AppDims.PagePadding),
                    verticalArrangement = Arrangement.spacedBy(AppDims.Gap)
                ) {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(AppDims.CardPadding)) {
                                Text(
                                    text = getString(R.string.read_permission_hint),
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (query.isBlank()) {
                                        getString(R.string.read_permission_count, apps.size)
                                    } else {
                                        getString(R.string.read_permission_match, shown.size)
                                    },
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                    if (shown.isEmpty()) {
                        item {
                            AppCard {
                                Text(
                                    text = getString(R.string.read_permission_no_match),
                                    fontSize = 13.sp,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(AppDims.CardPadding)
                                )
                            }
                        }
                    }
                    items(shown, key = { it.pkg }) { item ->
                        val icon = item.icon
                        AppCard {
                            SwitchPreference(
                                title = item.label,
                                summary = item.pkg,
                                checked = item.pkg !in denied,
                                startAction = {
                                    if (icon != null) {
                                        Image(
                                            bitmap = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                                        )
                                    }
                                },
                                onCheckedChange = { allowed -> setAllowed(item.pkg, allowed) }
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
        val dark = isSystemInDarkTheme()
        val textColor = if (dark) Color(0xFFECEDF0) else Color(0xFF1A1C1E)
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val focusRequester = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.topBarBackground())
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .background(
                        if (dark) Color(0xFF2A2C31) else Color(0xFFFFFFFF),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = textColor),
                cursorBrush = SolidColor(textColor),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = getString(R.string.read_permission_search_hint),
                                fontSize = 14.sp,
                                color = Color.Gray
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }
}
