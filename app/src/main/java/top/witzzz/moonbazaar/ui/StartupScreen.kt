package top.witzzz.moonbazaar.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun StartupScreen(stage: HomeLoadingStage, onContinue: () -> Unit) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(6000)
        slow = true
    }
    val message = when (stage) {
        HomeLoadingStage.SESSION -> "正在检查登录状态…"
        HomeLoadingStage.ACCOUNT -> "正在同步账户和余额…"
        HomeLoadingStage.RETRY -> "连接未成功，正在重试…"
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            LoadingDots()
            Spacer(Modifier.height(16.dp))
            Text("MoonBazaar", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(if (slow) "加载时间较长，可以先进入首页，数据会继续同步。" else "请稍候，无需退出账号。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Box(Modifier.heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
                if (slow) TextButton(onClick = onContinue) { Text("先进入首页") }
            }
        }
    }
}

private val dotColors = listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05), Color(0xFF34A853))

@Composable
private fun LoadingDots() {
    val transition = rememberInfiniteTransition(label = "startup")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "wave"
    )
    Canvas(Modifier.size(112.dp, 52.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }) {
        dotColors.forEachIndexed { index, color ->
            val t = ((phase - index * 0.105f) / 0.54f).coerceIn(0f, 1f)
            val lift = sin(PI * t).toFloat().let { it * it }
            drawCircle(color, (7f + lift).dp.toPx(), Offset(
                center.x + (index - 1.5f) * 26.dp.toPx(),
                center.y + (8f - 18f * lift).dp.toPx()
            ))
        }
    }
}
