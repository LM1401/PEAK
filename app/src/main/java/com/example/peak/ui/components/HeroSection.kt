package com.example.peak.ui.components

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import com.example.peak.domain.model.Movie
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import com.example.peak.domain.model.formatBrandingText

private val HERO_CONTENT_WIDTH = 640.dp
private val HERO_COMPACT_SYNOPSIS_MAX_WIDTH = 420.dp
private val HERO_SYNOPSIS_ABBREVIATIONS = setOf(
    "dr.", "mr.", "mrs.", "ms.", "st.", "jr.", "sr.", "u.s.", "u.k."
)

fun formatHeroSynopsis(raw: String, maxChars: Int = 125): String {
    val normalized = raw.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty()) return ""

    var sentenceEndIndex = -1
    var i = 0
    while (i < normalized.length) {
        val ch = normalized[i]
        if (ch == '.' || ch == '!' || ch == '?') {
            val isPartOfEllipsis =
                ch == '.' &&
                    ((i > 0 && normalized[i - 1] == '.') ||
                        (i + 1 < normalized.length && normalized[i + 1] == '.'))
            if (!isPartOfEllipsis) {
                var endAfterQuotes = i
                while (endAfterQuotes + 1 < normalized.length &&
                    (normalized[endAfterQuotes + 1] == '"' || normalized[endAfterQuotes + 1] == '\'')
                ) {
                    endAfterQuotes++
                }
                val isBoundary =
                    endAfterQuotes == normalized.lastIndex ||
                        normalized[endAfterQuotes + 1].isWhitespace()
                if (isBoundary) {
                    var isAbbreviation = false
                    if (ch == '.') {
                        var tokenStart = i
                        while (tokenStart > 0 && !normalized[tokenStart - 1].isWhitespace()) {
                            tokenStart--
                        }
                        val token = normalized.substring(tokenStart, i + 1)
                            .trimStart('"', '\'', '(')
                            .lowercase()
                        if (token in HERO_SYNOPSIS_ABBREVIATIONS) {
                            isAbbreviation = true
                        }
                    }
                    if (!isAbbreviation) {
                        sentenceEndIndex = endAfterQuotes
                        break
                    }
                }
            }
        }
        i++
    }

    val firstSentence = if (sentenceEndIndex != -1) {
        normalized.substring(0, sentenceEndIndex + 1)
    } else {
        normalized
    }

    if (firstSentence.length <= maxChars) return firstSentence

    val limit = maxChars.coerceAtLeast(1)
    val slice = firstSentence.substring(0, limit)
    val lastSpace = slice.lastIndexOf(' ')
    val trimmed = if (lastSpace > 0) {
        slice.substring(0, lastSpace)
    } else {
        slice
    }.trimEnd(' ', ',', ';', ':', '-', '—')

    return "$trimmed…"
}

/**
 * Cinematic Hero Section HUD.
 * Redesigned to match the Premium Streaming Concept.
 */
@OptIn(ExperimentalAnimationApi::class, ExperimentalTvMaterial3Api::class)
@Composable
fun HeroSection(
    focusedMovieProvider: @Composable () -> Movie?,
    modifier: Modifier = Modifier,
    synopsisAlphaProvider: () -> Float = { 1f },
    compactSynopsis: Boolean = false,
) {
    val movie = focusedMovieProvider()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        contentAlignment = Alignment.TopStart
    ) {
        AnimatedContent(
            targetState = movie,
            contentKey = { it?.movieId },
            transitionSpec = {
                fadeIn(
                    animationSpec = tween(120, easing = FastOutSlowInEasing)
                ) togetherWith fadeOut(
                    animationSpec = tween(80, easing = FastOutSlowInEasing)
                )
            },
            label = "HeroTransition"
        ) { currentMovie ->
                if (currentMovie != null) {
                    Column(
                        modifier = Modifier.width(HERO_CONTENT_WIDTH),
                        verticalArrangement = Arrangement.Top,
                        horizontalAlignment = Alignment.Start
                    ) {
                        // 1. BRAND IDENTITY BADGE
                        val brand = currentMovie.brand
                        if (brand != null && brand.isDisplayable) {
                            val brandText = brand.formatPresentationText()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = brandText.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        } else if (currentMovie.productionCompany.isNotBlank()) {
                            val legacyText = formatBrandingText(currentMovie.productionCompany)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = legacyText.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // 2. TITLE OR LOGO ARTWORK (Unified Cinematic Presentation)
                        CinematicTitleView(
                            title = currentMovie.name,
                            titleLogoUrl = currentMovie.titleLogoUrl,
                            isEnriched = currentMovie.isEnriched,
                            logoSource = currentMovie.logoSource,
                            mediaType = currentMovie.mediaType,
                            mediaId = currentMovie.movieId,
                            aspectRatio = currentMovie.logoAspectRatio,
                            maxHeight = 70.dp,
                            maxWidth = 520.dp,
                            alignment = Alignment.CenterStart
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // 3. METADATA ROW
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (currentMovie.year.isNotBlank()) {
                                Text(
                                    text = currentMovie.year,
                                    color = Color.White.copy(alpha = 0.65f),
                                    style = MaterialTheme.typography.labelMedium,
                                    letterSpacing = 1.2.sp
                                )
                            }

                            if (currentMovie.rating.isNotBlank()) {
                                if (currentMovie.year.isNotBlank()) {
                                    Text(text = "•", color = Color.White.copy(alpha = 0.2f))
                                }
                                Text(
                                    text = "★ ${currentMovie.rating}",
                                    color = Color.White.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                )
                            }

                            val genre = currentMovie.genres.split(",").firstOrNull()?.trim().orEmpty()
                            if (genre.isNotBlank()) {
                                Text(text = "•", color = Color.White.copy(alpha = 0.2f))
                                Text(
                                    text = genre,
                                    color = Color.White.copy(alpha = 0.65f),
                                    style = MaterialTheme.typography.labelMedium,
                                    letterSpacing = 1.2.sp
                                )
                            }

                            if (currentMovie.duration.isNotBlank()) {
                                Text(text = "•", color = Color.White.copy(alpha = 0.2f))
                                Text(
                                    text = currentMovie.duration,
                                    color = Color.White.copy(alpha = 0.65f),
                                    style = MaterialTheme.typography.labelMedium,
                                    letterSpacing = 1.2.sp
                                )
                            }
                        }

                        // 4. CAST ROW
                        if (currentMovie.cast.isNotBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "CAST:",
                                    color = Color.White.copy(alpha = 0.45f),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                                Text(
                                    text = currentMovie.cast.replace(", ", "  ·  "),
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // 5. DESCRIPTION
                        val synopsisText = remember(currentMovie.description, compactSynopsis) {
                            if (compactSynopsis) {
                                formatHeroSynopsis(currentMovie.description)
                            } else {
                                currentMovie.description
                            }
                        }
                        val synopsisWidthModifier = if (compactSynopsis) {
                            Modifier.widthIn(max = HERO_COMPACT_SYNOPSIS_MAX_WIDTH)
                        } else {
                            Modifier.fillMaxWidth(0.85f)
                        }
                        Text(
                            text = synopsisText,
                            color = Color.White.copy(alpha = 0.60f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = if (compactSynopsis) 20.sp else 24.sp,
                            modifier = synopsisWidthModifier
                                .graphicsLayer { alpha = synopsisAlphaProvider() }
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.fillMaxWidth().height(200.dp))
                }
            }
    }
}
