package ir.bina.ocr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.bina.ocr.MainViewModel
import ir.bina.ocr.util.formatDuration
import kotlin.math.roundToInt

@Composable
fun ProcessingScreen(vm: MainViewModel) {
    val state by vm.processing.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val current = state
    val pageFraction = remember(current) {
        if (current == null) {
            0f
        } else {
            val lines = if (current.linesTotal > 0) {
                current.linesDone.toFloat() / current.linesTotal.toFloat()
            } else {
                0f
            }
            ((current.pageIndex + lines) / current.pageCount.toFloat()).coerceIn(0f, 1f)
        }
    }
    val elapsed = current?.let { System.currentTimeMillis() - it.startedAtMillis } ?: 0L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { pageFraction },
                modifier = Modifier.size(230.dp),
                strokeWidth = 12.dp,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${(pageFraction * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(
                    text = if (current != null) {
                        tr(
                            "page ${current.pageIndex + 1} / ${current.pageCount}",
                            "صفحه ${current.pageIndex + 1} از ${current.pageCount}",
                        )
                    } else {
                        tr("starting", "شروع")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(28.dp))
        Text(
            text = localizedStage(current?.stage),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = current?.pageLabel ?: "—",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (current != null && current.linesTotal > 0) {
            Spacer(Modifier.height(14.dp))
            ThinProgress(current.linesDone.toFloat() / current.linesTotal.toFloat(), Modifier.fillMaxWidth(0.7f))
            Spacer(Modifier.height(6.dp))
            Text(
                text = tr(
                    "line ${current.linesDone} of ${current.linesTotal}",
                    "خط ${current.linesDone} از ${current.linesTotal}",
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = tr(
                "elapsed ${formatDuration(elapsed)} · everything stays on this device",
                "زمان ${formatDuration(elapsed)} · همه‌چیز روی همین دستگاه می‌ماند",
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(30.dp))
        OutlinedButton(onClick = { vm.cancelOcr() }, shape = CircleShape) {
            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Cancel", "لغو"))
        }
    }
}

/** The engine reports a handful of stable stage names; show them in the app language. */
@Composable
private fun localizedStage(stage: String?): String = when (stage) {
    null -> tr("Preparing the reader", "آماده‌سازی خوانشگر")
    "Opening page" -> tr("Opening page", "باز کردن صفحه")
    "Finding text lines" -> tr("Finding text lines", "یافتن خطوط متن")
    "Reading lines" -> tr("Reading lines", "خواندن خطوط")
    else -> stage
}
