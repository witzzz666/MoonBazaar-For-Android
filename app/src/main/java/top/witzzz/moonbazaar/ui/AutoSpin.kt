package top.witzzz.moonbazaar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一条自动抽奖日志。win=true 赢，false 输，null 表示提示/错误。 */
data class AutoSpinLine(
    val time: String,
    val text: String,
    val win: Boolean? = null
)

/** 自动抽奖的界面状态。线程数、模式、统计、日志都在这里。 */
data class AutoSpinUi(
    val running: Boolean = false,
    val safe: Boolean = false,
    val threads: Int = 4,
    val mode: String = "自定义",
    val intervalMs: Int = 0,
    val spins: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val netGc: String = "0",
    val balance: String = "",
    val stopReason: String = "",
    val lines: List<AutoSpinLine> = emptyList()
)

private val PRESET_MODES = listOf(
    "自定义" to 4,
    "Mort 模式" to 32,
    "赌神模式" to 64,
    "滚木模式" to 128
)

@Composable
fun AutoSpinScreen(vm: MainViewModel, safe: Boolean, modifier: Modifier = Modifier) {
    val ui by vm.autoSpin.collectAsState()
    val context = LocalContext.current

    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    var threads by rememberSaveable { mutableIntStateOf(4) }
    var intervalSec by rememberSaveable { mutableFloatStateOf(1f) }
    var profitText by rememberSaveable { mutableStateOf("") }
    var lossText by rememberSaveable { mutableStateOf("") }
    val presetThreads = PRESET_MODES[modeIndex].second
    // 安全模式固定单线程
    val effectiveThreads = if (safe) 1 else if (modeIndex == 0) threads else presetThreads
    val modeLabel = if (safe) "单线程" else PRESET_MODES[modeIndex].first
    val title = if (safe) "自动抽奖（安全）" else "自动抽奖（危险）"

    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                if (ui.running) "运行中 · ${ui.threads} 线程" else "已停止",
                style = MaterialTheme.typography.bodySmall,
                color = if (ui.running) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (safe) "每次抽奖都会真实扣除 GC；单线程按设定间隔运行，赚到 / 亏到设定值自动停手。"
            else "每次抽奖都会真实扣除 GC，只有你点「开始」后才会发送请求，全速运行无间隔。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(14.dp))

        // 线程 + 模式（安全模式固定单线程，不显示）
        if (!safe) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("线程", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("$effectiveThreads", fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = effectiveThreads.toFloat(),
                        onValueChange = { threads = it.toInt().coerceIn(1, 16) },
                        valueRange = 1f..16f,
                        steps = 14,
                        enabled = modeIndex == 0 && !ui.running
                    )
                    Text(
                        if (modeIndex == 0) "可调范围 1–16 线程"
                        else "该模式固定 $presetThreads 线程",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PRESET_MODES.forEachIndexed { index, item ->
                            FilterChip(
                                selected = modeIndex == index,
                                enabled = !ui.running,
                                onClick = { modeIndex = index },
                                label = { Text(item.first) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

            // 安全模式：间隔 + 止盈止损
            if (safe) {
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("抽奖间隔", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text(String.format(Locale.US, "%.1f 秒", intervalSec),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = intervalSec,
                            onValueChange = { intervalSec = (it * 10).toInt() / 10f },
                            valueRange = 0.5f..2f,
                            steps = 14,
                            enabled = !ui.running
                        )
                        Text("可调范围 0.5–2 秒",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = profitText,
                            onValueChange = { profitText = filterDecimal(it) },
                            enabled = !ui.running,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = { Text("赚了多少 GC 停手") },
                            placeholder = { Text("留空表示不启用") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = lossText,
                            onValueChange = { lossText = filterDecimal(it) },
                            enabled = !ui.running,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = { Text("亏了多少 GC 停手") },
                            placeholder = { Text("留空表示不启用") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 开始 / 停止 + 统计
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                vm.startAutoSpin(
                                    threads = effectiveThreads,
                                    mode = modeLabel,
                                    safe = safe,
                                    intervalMs = (intervalSec * 1000f).toInt(),
                                    stopProfit = profitText.toDoubleOrNull() ?: 0.0,
                                    stopLoss = lossText.toDoubleOrNull() ?: 0.0
                                )
                            },
                            enabled = !ui.running,
                            modifier = Modifier.weight(1f)
                        ) { Text("开始") }
                        OutlinedButton(
                            onClick = { vm.stopAutoSpin() },
                            enabled = ui.running,
                            modifier = Modifier.weight(1f)
                        ) { Text("停止") }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        StatCell("次数", ui.spins.toString(), Modifier.weight(1f))
                        StatCell("赢", ui.wins.toString(), Modifier.weight(1f))
                        StatCell("输", ui.losses.toString(), Modifier.weight(1f))
                        StatCell("净收益", "${ui.netGc} GC", Modifier.weight(1.4f))
                    }
                    if (ui.balance.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("最近余额：${ui.balance} GC",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                    if (!ui.running && ui.stopReason.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(ui.stopReason, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 日志卡片
            Card(Modifier.fillMaxWidth().height(360.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("日志（${ui.lines.size}）", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { copyLog(context, ui.lines) }) { Text("复制") }
                        TextButton(onClick = { exportLog(context, ui.lines) }) { Text("导出") }
                        TextButton(onClick = { vm.clearAutoSpinLog() }) { Text("清空") }
                    }
                    HorizontalDivider()
                    val listState = rememberLazyListState()
                    LaunchedEffect(ui.lines.size) {
                        if (ui.lines.isNotEmpty()) {
                            listState.animateScrollToItem(ui.lines.size - 1)
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
                        items(ui.lines) { line ->
                            Text(
                                "${line.time}  ${line.text}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = when (line.win) {
                                    true -> MaterialTheme.colorScheme.primary
                                    false -> MaterialTheme.colorScheme.error
                                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
            }
        }
    }
}

// 只允许数字与小数点
private fun filterDecimal(input: String): String =
    input.filter { it.isDigit() || it == '.' }.take(10)

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline)
    }
}

private fun logText(lines: List<AutoSpinLine>): String =
    lines.joinToString("\n") { "${it.time}  ${it.text}" }

private fun copyLog(context: Context, lines: List<AutoSpinLine>) {
    if (lines.isEmpty()) {
        Toast.makeText(context, "还没有日志", Toast.LENGTH_SHORT).show()
        return
    }
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("MoonBazaar 自动抽奖日志", logText(lines)))
    Toast.makeText(context, "已复制 ${lines.size} 行", Toast.LENGTH_SHORT).show()
}

private fun exportLog(context: Context, lines: List<AutoSpinLine>) {
    if (lines.isEmpty()) {
        Toast.makeText(context, "还没有日志", Toast.LENGTH_SHORT).show()
        return
    }
    val name = "moonbazaar_autospin_" +
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt"
    val ok = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching false
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(logText(lines).toByteArray(Charsets.UTF_8))
        }
        true
    }.getOrDefault(false)
    Toast.makeText(
        context,
        if (ok) "已导出到下载目录：$name" else "导出失败（存储不可用）",
        Toast.LENGTH_LONG
    ).show()
}
