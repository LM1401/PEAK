package com.example.peak.ui.components

import android.util.LruCache
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.BrandPresentationStyle
import com.example.peak.domain.model.Movie
import com.example.peak.ui.image.LogoLegibilityTransformation
import com.example.peak.ui.image.PeakImageLoader
import kotlinx.coroutines.delay

private val HERO_CONTENT_WIDTH = 640.dp
private val HERO_COMPACT_SYNOPSIS_MAX_WIDTH = 330.dp
private const val HERO_SYNOPSIS_SHORT_SENTENCE_MAX = 75
private const val HERO_SYNOPSIS_TWO_SENTENCE_MAX = 150
private const val HERO_SYNOPSIS_SINGLE_SENTENCE_MAX = 155
private const val HERO_SYNOPSIS_CLAUSE_MIN = 90
private val HERO_SYNOPSIS_ABBREVIATIONS = setOf(
    "dr.", "mr.", "mrs.", "ms.", "st.", "jr.", "sr.", "u.s.", "u.k."
)
private val HERO_SYNOPSIS_CLAUSE_DELIMITERS = listOf(
    ", ", "; ", " — ", " - ", " and ", " but ", " while ", " which "
)
private val WHITESPACE_REGEX = Regex("\\s+")
private val STUDIO_LEADING_ARTICLE_REGEX = Regex("^(a|an)\\s+", RegexOption.IGNORE_CASE)
private val STUDIO_TRAILING_SUFFIX_REGEX = Regex(
    "\\s+(presents|original|originals|production|productions|exclusive)$",
    RegexOption.IGNORE_CASE
)

private fun splitFirstTwoSentences(normalized: String): List<String> {
    val sentences = mutableListOf<String>()
    var sentenceStart = 0
    var i = 0
    while (i < normalized.length && sentences.size < 2) {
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
                        val sentence = normalized.substring(sentenceStart, endAfterQuotes + 1).trim()
                        if (sentence.isNotEmpty()) {
                            sentences.add(sentence)
                        }
                        var nextStart = endAfterQuotes + 1
                        while (nextStart < normalized.length && normalized[nextStart].isWhitespace()) {
                            nextStart++
                        }
                        sentenceStart = nextStart
                        i = nextStart
                        continue
                    }
                }
            }
        }
        i++
    }

    if (sentences.size < 2 && sentenceStart < normalized.length) {
        val remainder = normalized.substring(sentenceStart).trim()
        if (remainder.isNotEmpty()) {
            sentences.add(remainder)
        }
    }

    return sentences
}

fun formatHeroSynopsis(raw: String): String {
    val normalized = raw.trim().replace(WHITESPACE_REGEX, " ")
    if (normalized.isEmpty()) return ""

    val sentences = splitFirstTwoSentences(normalized)
    val firstSentence = sentences.firstOrNull().orEmpty()
    if (firstSentence.isEmpty()) return ""

    val secondSentence = sentences.getOrNull(1)
    if (firstSentence.length <= HERO_SYNOPSIS_SHORT_SENTENCE_MAX && secondSentence != null) {
        val combined = "$firstSentence $secondSentence"
        if (combined.length <= HERO_SYNOPSIS_TWO_SENTENCE_MAX) {
            return combined
        }
    }

    if (firstSentence.length <= HERO_SYNOPSIS_SINGLE_SENTENCE_MAX) {
        return firstSentence
    }

    var bestClauseCut = -1
    for (delimiter in HERO_SYNOPSIS_CLAUSE_DELIMITERS) {
        val cutIndex = firstSentence.lastIndexOf(
            string = delimiter,
            startIndex = HERO_SYNOPSIS_SINGLE_SENTENCE_MAX,
            ignoreCase = true
        )
        if (cutIndex in HERO_SYNOPSIS_CLAUSE_MIN..HERO_SYNOPSIS_SINGLE_SENTENCE_MAX && cutIndex > bestClauseCut) {
            bestClauseCut = cutIndex
        }
    }

    if (bestClauseCut != -1) {
        val trimmed = firstSentence
            .substring(0, bestClauseCut)
            .trimEnd(' ', ',', ';', ':', '-', '—')
        return "$trimmed…"
    }

    val slice = firstSentence.substring(0, HERO_SYNOPSIS_SINGLE_SENTENCE_MAX)
    val wordCut = if (firstSentence[HERO_SYNOPSIS_SINGLE_SENTENCE_MAX].isWhitespace()) {
        HERO_SYNOPSIS_SINGLE_SENTENCE_MAX
    } else {
        slice.lastIndexOf(' ')
    }
    val trimmed = if (wordCut > 0) {
        firstSentence.substring(0, wordCut)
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
    synopsisAlphaProvider: (() -> Float)? = null,
    compactSynopsis: Boolean = false,
) {
    val incomingMovie = focusedMovieProvider()
    var debouncedMovie by remember { mutableStateOf(incomingMovie) }

    LaunchedEffect(incomingMovie) {
        val current = debouncedMovie
        val isSameIdentity = current != null &&
            incomingMovie != null &&
            current.movieId == incomingMovie.movieId &&
            current.mediaType == incomingMovie.mediaType
        if (incomingMovie == null || current == null || isSameIdentity) {
            debouncedMovie = incomingMovie
        } else {
            delay(HERO_FOCUS_DEBOUNCE_MS)
            debouncedMovie = incomingMovie
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        contentAlignment = Alignment.TopStart
    ) {
        AnimatedContent(
            targetState = debouncedMovie,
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
                        val rawStudioName = when {
                            brand != null && brand.isDisplayable ->
                                brand.presentationName?.takeIf { it.isNotBlank() } ?: brand.displayName
                            currentMovie.productionCompany.isNotBlank() ->
                                currentMovie.productionCompany
                            else -> null
                        }
                        val studioLogoUrl = currentMovie.studioLogoUrl?.takeIf { it.isNotBlank() }
                        if (!studioLogoUrl.isNullOrBlank() || !rawStudioName.isNullOrBlank()) {
                            val presentationLabel = when (brand?.presentationStyle) {
                                BrandPresentationStyle.ORIGINAL -> "ORIGINAL"
                                BrandPresentationStyle.EXCLUSIVE -> "EXCLUSIVE"
                                else -> "PRESENTS"
                            }
                            StudioBadgeRow(
                                studioLogoUrl = studioLogoUrl,
                                studioName = rawStudioName.orEmpty(),
                                presentationLabel = presentationLabel
                            )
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
                        val synopsisFontSize = when {
                            !compactSynopsis -> TextUnit.Unspecified
                            synopsisText.length <= 90 -> 13.sp
                            synopsisText.length <= 135 -> 12.5.sp
                            else -> 12.sp
                        }
                        val synopsisLineHeight = when {
                            !compactSynopsis -> 24.sp
                            synopsisText.length <= 90 -> 18.sp
                            synopsisText.length <= 135 -> 17.sp
                            else -> 16.sp
                        }
                        val synopsisMaxLines = when {
                            !compactSynopsis -> 2
                            synopsisText.length <= 90 -> 2
                            else -> 3
                        }
                        Text(
                            text = synopsisText,
                            color = Color.White.copy(alpha = 0.60f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = synopsisFontSize,
                            maxLines = synopsisMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = synopsisLineHeight,
                            modifier = if (synopsisAlphaProvider != null) {
                                synopsisWidthModifier.graphicsLayer { alpha = synopsisAlphaProvider() }
                            } else {
                                synopsisWidthModifier
                            }
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.fillMaxWidth().height(200.dp))
                }
            }
    }
}

private val SHARED_STUDIO_LOGO_TRANSFORMATION =
    LogoLegibilityTransformation(liftDarkInkOnColoredLogos = true)

private const val HERO_FOCUS_DEBOUNCE_MS = 100L
private const val STUDIO_LOGO_MAX_WIDTH_PX = 360
private const val STUDIO_LOGO_MAX_HEIGHT_PX = 68
private const val DEFAULT_STUDIO_LOGO_ASPECT_RATIO = 2.2f
private const val TALL_STUDIO_LOGO_ASPECT_THRESHOLD = 1.85f
private const val WIDE_STUDIO_LOGO_ASPECT_THRESHOLD = 3.6f
private val STUDIO_LOGO_ASPECT_RATIO_CACHE = LruCache<String, Float>(64)

private fun normalizeStudioForMatching(raw: String): String {
    return raw.trim()
        .replace(STUDIO_LEADING_ARTICLE_REGEX, "")
        .replace(STUDIO_TRAILING_SUFFIX_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")
        .trim()
}

@Composable
private fun StudioBadgeRow(
    studioLogoUrl: String?,
    studioName: String,
    presentationLabel: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { PeakImageLoader.getInstance(context) }
    var logoLoadFailed by remember(studioLogoUrl) { mutableStateOf(false) }
    var logoAspectRatio by remember(studioLogoUrl) {
        val cached = studioLogoUrl?.let { STUDIO_LOGO_ASPECT_RATIO_CACHE.get(it) }
        mutableFloatStateOf(cached ?: DEFAULT_STUDIO_LOGO_ASPECT_RATIO)
    }

    val cleanedStudio = remember(studioName) { normalizeStudioForMatching(studioName) }
    val showStudioLogo = !studioLogoUrl.isNullOrBlank() && !logoLoadFailed

    if (!showStudioLogo && cleanedStudio.isEmpty()) return

    val isTallEmblem = showStudioLogo && logoAspectRatio < TALL_STUDIO_LOGO_ASPECT_THRESHOLD
    val isUltraWide = showStudioLogo && logoAspectRatio > WIDE_STUDIO_LOGO_ASPECT_THRESHOLD

    Row(
        modifier = modifier
            .padding(bottom = 8.dp)
            .height(34.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showStudioLogo) {
            val transformation = SHARED_STUDIO_LOGO_TRANSFORMATION
            val logoMemoryKey = remember(studioLogoUrl) {
                PeakImageLoader.getLogoMemoryCacheKey(studioLogoUrl, transformation.cacheKey)
            }
            val logoRequest = remember(studioLogoUrl, logoMemoryKey) {
                ImageRequest.Builder(context)
                    .data(studioLogoUrl)
                    .memoryCacheKey(logoMemoryKey)
                    .diskCacheKey(studioLogoUrl)
                    .size(STUDIO_LOGO_MAX_WIDTH_PX, STUDIO_LOGO_MAX_HEIGHT_PX)
                    .transformations(transformation)
                    .allowHardware(true)
                    .crossfade(false)
                    .build()
            }
            val logoSizeModifier = when {
                isTallEmblem -> Modifier
                    .height(34.dp)
                    .widthIn(max = 96.dp)
                isUltraWide -> Modifier
                    .height(20.dp)
                    .widthIn(max = 180.dp)
                else -> Modifier
                    .height(24.dp)
                    .widthIn(max = 150.dp)
            }
            AsyncImage(
                model = logoRequest,
                imageLoader = imageLoader,
                contentDescription = cleanedStudio.ifEmpty { null },
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                filterQuality = FilterQuality.Medium,
                onSuccess = { state ->
                    val intrinsic = state.painter.intrinsicSize
                    if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
                        val ratio = intrinsic.width / intrinsic.height
                        STUDIO_LOGO_ASPECT_RATIO_CACHE.put(studioLogoUrl, ratio)
                        if (logoAspectRatio != ratio) {
                            logoAspectRatio = ratio
                        }
                    }
                },
                onError = { logoLoadFailed = true },
                modifier = logoSizeModifier
            )
            if (isTallEmblem) {
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = presentationLabel,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.14.em,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1
                )
            } else {
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = presentationLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.12.em,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1
                )
            }
        } else {
            Text(
                text = cleanedStudio.uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.10.em,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = presentationLabel,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.12.em,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1
            )
        }
    }
}
