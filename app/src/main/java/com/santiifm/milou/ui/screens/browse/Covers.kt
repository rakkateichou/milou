package com.santiifm.milou.ui.screens.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.di.CoversEntryPoint
import dagger.hilt.android.EntryPointAccessors

/** Box art for a catalog entry, over a placeholder (console label and title) that shows until — or unless — it loads. */
@Composable
fun CoverImage(
    file: DownloadableFileEntity,
    platformLabel: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val covers = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, CoversEntryPoint::class.java).coverRepository()
    }
    val url by produceState<String?>(null, file.consoleId, file.name) {
        value = covers.coverUrl(file.consoleId, file.name)
    }
    var loaded by remember(url) { mutableStateOf(false) }
    val tint = placeholderColor(file.consoleId)

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(tint.copy(alpha = 0.55f), MaterialTheme.colorScheme.surfaceVariant))
        ),
        contentAlignment = Alignment.Center
    ) {
        if (!loaded) {
            Column(
                modifier = Modifier.fillMaxSize().padding(if (compact) 4.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    platformLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = if (compact) 9.sp else 12.sp,
                )
                if (!compact) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            file.displayTitle.ifEmpty { file.name },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = file.displayTitle,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onState = { loaded = it is AsyncImagePainter.State.Success },
            )
        }
    }
}

private val PALETTE = listOf(
    Color(0xFF5B4B8A), Color(0xFF2E6F95), Color(0xFF3B7D4F), Color(0xFF8A4B4B), Color(0xFF7A6A2E),
    Color(0xFF4B6A8A), Color(0xFF6A3B7D), Color(0xFF2E7D74), Color(0xFF8A5B2E), Color(0xFF4F4F6F),
)

fun placeholderColor(consoleId: String): Color = PALETTE[(consoleId.hashCode() and 0x7fffffff) % PALETTE.size]
