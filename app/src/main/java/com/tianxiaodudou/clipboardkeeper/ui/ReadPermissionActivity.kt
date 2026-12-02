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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun Screen() {
        Scaffold(
            modifier = Modifier.fillMaxSize()
                .background(AppColors.pageBackground())
                .systemBarsPadding(),
            topBar = {
                AppTopBar(
                    title = getString(R.string.read_permission_title),
                    navigationIcon = {
                        TextButton(insideMargin = CompactButton.InsideMargin, minHeight = CompactButton.MinHeight, minWidth = CompactButton.MinWidth, cornerRadius = CompactButton.CornerRadius, text = getString(R.string.back), onClick = { finish() })
                    }
                )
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
                                    text = getString(R.string.read_permission_count, apps.size),
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                    items(apps, key = { it.pkg }) { item ->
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
}
