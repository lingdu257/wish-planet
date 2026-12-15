package top.jianpushibie.wishplanet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private val wheelColors = listOf(
    Color(0xFF9571B4), Color(0xFF82AF9A), Color(0xFF84A6C6),
    Color(0xFFD29AB5), Color(0xFFC9A66B), Color(0xFFAC90CB)
)

internal data class WheelOutcome(
    val wheelTitle: String,
    val labels: List<String>,
    val index: Int,
    val selectedLabel: String,
    val detail: String
)

@Composable
internal fun WheelGraphic(labels: List<String>, angle: State<Float>, modifier: Modifier = Modifier) {
    val count = labels.size.coerceAtLeast(2)
    val labelCos = remember(count) {
        FloatArray(count) { index ->
            cos(Math.toRadians((-90f + index * 360f / count).toDouble())).toFloat()
        }
    }
    val labelSin = remember(count) {
        FloatArray(count) { index ->
            sin(Math.toRadians((-90f + index * 360f / count).toDouble())).toFloat()
        }
    }
    val displayLabels = remember(labels) {
        labels.mapIndexed { index, label ->
            if (labels.size > 16) (index + 1).toString()
            else label.take(if (labels.size <= 6) 6 else 3)
        }
    }
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val diameter = with(androidx.compose.ui.platform.LocalDensity.current) {
            minOf(maxWidth, maxHeight).toPx()
        }
        val radius = diameter * 0.44f
        val labelDistance = radius * 0.69f
        val fontSize = with(androidx.compose.ui.platform.LocalDensity.current) {
            ((radius * if (count > 16) 0.085f else 0.13f).coerceAtLeast(9f) / density / fontScale).sp
        }
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.value }) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension * 0.44f
                val start = -90f - 180f / count
                drawCircle(Color(0xFFE6D8EF), r + 8.dp.toPx(), center)
                for (index in 0 until count) {
                    drawArc(
                        color = wheelColors[index % wheelColors.size],
                        startAngle = start + index * 360f / count,
                        sweepAngle = 360f / count - 1.2f,
                        useCenter = true,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = Size(r * 2, r * 2)
                    )
                }
                drawCircle(Color.White, r * 0.20f, center)
                drawCircle(Color(0xFFC9B3DB), r * 0.11f, center)
            }
            displayLabels.forEachIndexed { index, label ->
                Text(
                    text = label,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer {
                        translationX = labelCos[index] * labelDistance
                        translationY = labelSin[index] * labelDistance
                        rotationZ = -angle.value
                    },
                    color = Color(0xFF180F21),
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.44f
            val pointer = Path().apply {
                moveTo(center.x - 10.dp.toPx(), center.y - r - 12.dp.toPx())
                lineTo(center.x + 10.dp.toPx(), center.y - r - 12.dp.toPx())
                lineTo(center.x, center.y - r + 14.dp.toPx())
                close()
            }
            drawPath(pointer, Color(0xFF64467E))
        }
    }
}

@Composable
internal fun WheelResultDialog(result: WheelOutcome, close: () -> Unit) {
    val rotation = remember(result) { Animatable(0f) }
    val rotationState = remember(rotation) { rotation.asState() }
    var done by remember(result) { mutableStateOf(false) }

    LaunchedEffect(result) {
        val count = result.labels.size.coerceAtLeast(2)
        val stop = (360f - result.index.coerceIn(0, count - 1) * 360f / count) % 360f
        rotation.animateTo(
            targetValue = 360f * 5f + stop,
            animationSpec = tween(2600, easing = CubicBezierEasing(0.14f, 0.58f, 0.12f, 1f))
        )
        done = true
    }

    AlertDialog(
        onDismissRequest = { if (done) close() },
        title = { Text(result.wheelTitle, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WheelGraphic(result.labels, rotationState, Modifier.size(240.dp))
                Text(
                    if (done) "抽中：" + result.selectedLabel else "转盘旋转中…",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (done) Text(result.detail, textAlign = TextAlign.Center)
                if (result.labels.size > 12) {
                    Text(
                        "共 " + result.labels.size + " 个选项，转盘内编号对应选项顺序",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = done, onClick = close) { Text("完成") }
        }
    )
}
