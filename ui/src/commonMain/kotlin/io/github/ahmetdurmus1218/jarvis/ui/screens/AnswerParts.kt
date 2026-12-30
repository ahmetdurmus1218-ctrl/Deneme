package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.assistant.WorkStep
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import kotlinx.coroutines.delay

/** What Rick is doing while the answer is not there yet (D155): done, under way, waiting, failed. */
@Composable
fun StepLines(steps: List<WorkStep>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        steps.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepMark(s.state)
                Spacer(Modifier.width(10.dp))
                Text(
                    s.text, fontSize = 14.sp, lineHeight = 19.sp,
                    color = when (s.state) {
                        WorkStep.State.RUNNING -> JarvisColors.Text
                        WorkStep.State.FAILED -> JarvisColors.Red
                        else -> JarvisColors.TextDim
                    },
                )
            }
        }
    }
}

@Composable
private fun StepMark(state: WorkStep.State) {
    val turn = if (state == WorkStep.State.RUNNING && !JarvisUi.reduceMotion) {
        rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing))).value
    } else 0f
    val tint = when (state) {
        WorkStep.State.DONE -> JarvisColors.Green
        WorkStep.State.RUNNING -> JarvisColors.CyanBright
        WorkStep.State.WAITING -> JarvisColors.TextDim
        WorkStep.State.FAILED -> JarvisColors.Red
    }
    val said = when (state) {
        WorkStep.State.DONE -> "Bitti"
        WorkStep.State.RUNNING -> "Yapılıyor"
        WorkStep.State.WAITING -> "Sırada"
        WorkStep.State.FAILED -> "Olmadı"
    }
    Canvas(Modifier.size(18.dp).semantics { contentDescription = said }) {
        val u = size.minDimension / 18f
        val line = Stroke(1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (state) {
            WorkStep.State.DONE -> drawPath(Path().apply { moveTo(3.5f * u, 9.5f * u); lineTo(7.5f * u, 13.5f * u); lineTo(14.5f * u, 5f * u) }, tint, style = line)
            WorkStep.State.FAILED -> {
                drawLine(tint, Offset(5f * u, 5f * u), Offset(13f * u, 13f * u), 1.9f * u, StrokeCap.Round)
                drawLine(tint, Offset(13f * u, 5f * u), Offset(5f * u, 13f * u), 1.9f * u, StrokeCap.Round)
            }
            WorkStep.State.WAITING -> drawCircle(tint, 5f * u, style = Stroke(1.4f * u))
            WorkStep.State.RUNNING -> {
                drawCircle(tint.copy(alpha = 0.25f), 6f * u, style = Stroke(1.9f * u))
                drawArc(tint, turn - 90f, 100f, false, Offset(3f * u, 3f * u), Size(12f * u, 12f * u), style = line)
                drawCircle(tint, 2.2f * u)
            }
        }
    }
}

/** Copy and share, small, under a finished answer (D157). [onShare] null: there is nowhere to share to (the PC). */
@Composable
fun AnswerActions(text: () -> String, onShare: (() -> Unit)?) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2_200); copied = false } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { clipboard.setText(AnnotatedString(text())); copied = true }) {
            CopyIcon(copied)
            Text(if (copied) "Kopyalandı" else "Kopyala", color = if (copied) JarvisColors.Green else JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        if (onShare != null) TextButton(onClick = onShare) {
            ShareIcon()
            Text("Paylaş", color = JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun CopyIcon(done: Boolean) {
    val tint = if (done) JarvisColors.Green else JarvisColors.TextDim
    Canvas(Modifier.size(17.dp)) {
        val u = size.minDimension / 18f
        val st = Stroke(1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (done) drawPath(Path().apply { moveTo(3.5f * u, 9.5f * u); lineTo(7.5f * u, 13.5f * u); lineTo(14.5f * u, 5f * u) }, tint, style = st)
        else {
            val r = androidx.compose.ui.geometry.CornerRadius(2.4f * u)
            drawRoundRect(tint, Offset(6f * u, 6f * u), Size(9.5f * u, 9.5f * u), r, style = st)
            drawPath(Path().apply { moveTo(3f * u, 11.5f * u); lineTo(3f * u, 5f * u); quadraticTo(3f * u, 3f * u, 5f * u, 3f * u); lineTo(11.5f * u, 3f * u) }, tint, style = st)
        }
    }
}

@Composable
private fun ShareIcon() {
    val tint = JarvisColors.TextDim
    Canvas(Modifier.size(17.dp)) {
        val u = size.minDimension / 18f
        val a = Offset(4.4f * u, 9f * u); val b = Offset(13.4f * u, 4.2f * u); val c = Offset(13.4f * u, 13.8f * u)
        drawLine(tint, a, b, 1.6f * u); drawLine(tint, a, c, 1.6f * u)
        for (p in listOf(a, b, c)) drawCircle(tint, 2.3f * u, p)
    }
}

/** Under an answer that could not be made (D155): the same question again, or where the brain is installed. */
@Composable
fun FailedActions(onAgain: () -> Unit, onModels: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onAgain) { Text("Tekrar dene") }
        TextButton(onClick = onModels) { Text("Modeller'i aç", color = JarvisColors.TextDim) }
    }
}
