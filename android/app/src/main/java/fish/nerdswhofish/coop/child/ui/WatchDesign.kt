package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import fish.nerdswhofish.coop.child.R
import fish.nerdswhofish.coop.child.data.Video

internal val WatchInk = Color(0xFF1B1928)
internal val WatchPanel = Color(0xFF2C2940)
internal val WatchViolet = Color(0xFFBD93F9)
internal val WatchCyan = Color(0xFF8BE9FD)
internal val WatchLime = Color(0xFFDFFF9A)
internal val WatchText = Color(0xFFF8F4FF)
internal val WatchMuted = Color(0xFFC1B9D7)
internal val WatchCardShape = RoundedCornerShape(22.dp)

private val watchColors = darkColorScheme(
    primary = WatchCyan,
    onPrimary = WatchInk,
    primaryContainer = Color(0xFF453566),
    onPrimaryContainer = WatchText,
    secondary = WatchViolet,
    secondaryContainer = Color(0xFF46345D),
    onSecondaryContainer = WatchText,
    tertiary = WatchLime,
    background = WatchInk,
    onBackground = WatchText,
    surface = WatchPanel,
    onSurface = WatchText,
    surfaceVariant = Color(0xFF3C3652),
    onSurfaceVariant = WatchMuted,
    outline = Color(0xFF8E81A9),
    error = Color(0xFFFFA9B5),
)

private val watchTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 42.sp,
        lineHeight = 43.sp,
        letterSpacing = (-1.5).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 34.sp,
        lineHeight = 37.sp,
        letterSpacing = (-0.8).sp,
    ),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 29.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp),
)

@Composable
internal fun WatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = watchColors, typography = watchTypography) {
        Surface(color = WatchInk, modifier = Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xFF302443), WatchInk))),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun WatchBrand(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.cooper_watch),
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(24.dp)),
    )
}

@Composable
internal fun ScreenHeading(title: String, onBack: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else 4.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = WatchCyan)
            }
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(vertical = 14.dp))
    }
}

@Composable
internal fun StatusPanel(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(detail, color = WatchMuted, textAlign = TextAlign.Center)
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}

@Composable
internal fun LoadingPanel(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        Text(message, color = WatchMuted)
    }
}

@Composable
internal fun WatchImage(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.background(Brush.linearGradient(listOf(Color(0xFF49346D), Color(0xFF292B49)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = WatchViolet.copy(alpha = 0.7f))
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
internal fun VideoCard(
    video: Video,
    image: String?,
    modifier: Modifier = Modifier,
    featured: Boolean = false,
    locked: Boolean = video.locked == true,
    footnote: String? = null,
    onVideo: () -> Unit,
    onChannel: () -> Unit,
) {
    Surface(modifier = modifier, shape = WatchCardShape, color = WatchPanel) {
        Column {
            Column(
                Modifier.fillMaxWidth().clickable(
                    role = Role.Button,
                    onClickLabel = if (locked) "Ask about this video" else "Play video",
                    onClick = onVideo,
                ),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    WatchImage(image, Modifier.matchParentSize())
                    if (featured || locked) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                            color = if (locked) WatchInk else WatchCyan,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val tint = if (locked) WatchViolet else WatchInk
                                Icon(
                                    if (locked) Icons.Filled.Lock else Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(19.dp),
                                )
                                Text(if (locked) "Ask to watch" else "Watch now", color = tint, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Text(
                    video.title,
                    style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    maxLines = if (featured) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp),
                )
            }
            ChannelLink(video.channelTitle, onClick = onChannel, modifier = Modifier.padding(horizontal = 6.dp))
            if (footnote != null) {
                Text(
                    footnote,
                    style = MaterialTheme.typography.bodySmall,
                    color = WatchMuted,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                )
            }
        }
    }
}

@Composable
internal fun ChannelLink(title: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "Open channel", onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            title?.takeIf { it.isNotBlank() } ?: "Channel",
            color = WatchCyan,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
