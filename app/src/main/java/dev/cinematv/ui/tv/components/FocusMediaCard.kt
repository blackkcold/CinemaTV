package dev.cinematv.ui.tv.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.cinematv.ui.typography.CinemaTvText as Text
import coil3.compose.AsyncImage
import dev.cinematv.data.MediaItem
import dev.cinematv.data.MediaUrlPolicy
import dev.cinematv.ui.Ink
import dev.cinematv.ui.Ivory
import dev.cinematv.ui.shared.*
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.motion.*
import dev.cinematv.perf.LocalPerfProbePage
import dev.cinematv.perf.NativePerfProbe
import dev.cinematv.ui.tv.focus.trackTvContentFocus

enum class CardVisualState { DEFAULT, FOCUSED, PRESSED, SELECTED, LOADING, ERROR }

@Composable
fun FocusMediaCard(
    item: MediaItem,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    portrait: Boolean = false,
    selected: Boolean = false,
    continueWatching: Boolean = false,
    showCaption: Boolean = true,
    /**
     * A page-specific caption line. Null keeps the existing home/library text byte-for-byte;
     * the search grid passes [searchMetadataLine] so grouped sources read as "N 个来源" without
     * changing the wording of every other surface.
     */
    metadataOverride: String? = null,
    secondaryAction: (@Composable () -> Unit)? = null,
    statusLabel: String? = null,
) {
    var focused by remember(item.presentationKey) { mutableStateOf(false) }
    var loading by remember(item.poster, item.backdrop) { mutableStateOf(false) }
    var failed by remember(item.poster, item.backdrop) { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val motion = rememberFocusPressMotion(focused, pressed)
    val visual = LocalTvVisual.current
    val observer = LocalPosterMotionObserver.current
    val perfPage = LocalPerfProbePage.current
    SideEffect { observer?.onComposition(item.presentationKey) }
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.zIndex(if (focused) 2f else 0f)
        .graphicsLayer {
            scaleX = motion.scale
            scaleY = motion.scale
            translationY = motion.liftDp * density
            observer?.onFrame(PosterMotionObservation(item.presentationKey, focused, pressed, selected, loading, failed,
                motion.scale, motion.liftDp, motion.rotationX, motion.rotationY,
                motion.depthX * PosterMotionTokens.ARTWORK_PARALLAX_DP,
                motion.depthY * PosterMotionTokens.ARTWORK_PARALLAX_DP))
        }
        .trackTvContentFocus()
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) {
                onFocus()
                NativePerfProbe.record(perfPage, item.presentationKey)
            }
        }
        .semantics(mergeDescendants = true) { contentDescription = item.title }
        .focusProperties { canFocus = true }
        .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val landscape = landscapeArt(item)
        val posterUrl = remember(item.poster) { MediaUrlPolicy.artworkUrl(item.poster) }
        LayeredPosterFrame(motion, focused,
            Modifier.fillMaxWidth().aspectRatio(if (portrait) 2f / 3 else 16f / 9),
            cardDepth = visual.cardDepth,
            cardShadow = visual.cardShadow,
            artwork = {
                // AmbientArtwork is a procedural gradient, not a film still. Two branches below
                // cover it completely with a full-bleed image; drawing it there is invisible
                // work. The third branch ("no landscape, has poster") draws the poster as a
                // 43% right-hand strip over a translucent scrim, so the gradient stays visible
                // on the left — it must keep being drawn exactly as before.
                val coveredByFullBleedArt =
                    (portrait && posterUrl.isNotBlank()) || (!portrait && landscape != null)
                if (!coveredByFullBleedArt || failed) AmbientArtwork(Modifier.matchParentSize(), item.title.hashCode())
                if (portrait || landscape != null) {
                    val image = if (portrait) posterUrl else landscape
                    if (!image.isNullOrBlank()) AsyncImage(
                        model = image, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onLoading = { loading = true; failed = false },
                        onSuccess = { loading = false; failed = false }, onError = { loading = false; failed = true })
                } else {
                    if (posterUrl.isNotBlank()) AsyncImage(
                        model = posterUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.43f),
                        onError = { failed = true })
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        listOf(TvColors.Background.copy(alpha = .25f), TvColors.Background.copy(alpha = .45f), Color.Transparent))))
                }
            }) {
            if (!portrait && landscape == null) {
                Text(item.title, color = TvColors.Text, fontSize = 20.sp, lineHeight = 25.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(.59f).padding(15.dp)
                        .posterTitleMotion(motion))
            }
            if (!portrait && landscape != null && failed) Text(item.title, color = TvColors.Text,
                fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(.7f).padding(15.dp)
                    .posterTitleMotion(motion))
            if (portrait && (posterUrl.isBlank() || failed)) Text(item.title, color = TvColors.Text,
                fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 3,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp).posterTitleMotion(motion))
            if (continueWatching && item.positionMs > 0) {
                Text("已观看 ${formatPlaybackPosition(item.positionMs)}", fontSize = 14.sp,
                    fontWeight = FontWeight.Medium, color = TvColors.Text,
                    modifier = Modifier.align(Alignment.BottomStart).padding(9.dp)
                        .background(TvColors.Background.copy(alpha = .88f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp))
            }
            statusLabel?.let { label ->
                Text(label, color = TvColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                        .background(TvColors.Background.copy(alpha = .88f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 9.dp, vertical = 5.dp))
            }
            item.doubanRankLabel()?.let { rank ->
                Text(rank, fontSize = 11.sp, color = TvColors.Text, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                        .background(TvColors.Background.copy(alpha = .8f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp))
            }
            secondaryAction?.let { action ->
                Box(Modifier.align(Alignment.TopEnd).padding(9.dp)) { action() }
            }
            if (continueWatching && item.watchProgress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .22f))) {
                    Box(Modifier.fillMaxWidth(item.watchProgress!!).fillMaxHeight().background(TvColors.Text))
                }
            }
            Box(Modifier.matchParentSize().drawBehind {
                val radius = 12.dp.toPx()
                if (focused || selected) {
                    // Same pair as the action buttons: the dark rim survives a white poster,
                    // the bright core survives dark artwork. Selection uses the accent core
                    // so a current title remains distinct from the live focus target.
                    val inset = 1.dp.toPx()
                    val outlineSize = Size((size.width - 2 * inset).coerceAtLeast(0f),
                        (size.height - 2 * inset).coerceAtLeast(0f))
                    drawRoundRect(Ink, Offset(inset, inset), outlineSize,
                        CornerRadius(radius), style = Stroke(if (focused) 4.dp.toPx() else 3.dp.toPx()))
                    drawRoundRect(if (focused) Ivory else TvColors.Accent, Offset(inset, inset), outlineSize,
                        CornerRadius(radius), style = Stroke(2.dp.toPx()))
                } else {
                    drawRoundRect(Color.White.copy(alpha = if (selected) .6f else .08f),
                        cornerRadius = CornerRadius(radius), style = Stroke(.5.dp.toPx()))
                }
            })
        }
        if (showCaption) {
          Text(item.title, color = TvColors.Text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A blank override is not a caption: fall back exactly as before, so a search card with
        // no rating/year/category never renders an empty metadata line.
        val override = metadataOverride?.takeIf(String::isNotBlank)
        val fullMetadata = override ?: item.metadataLine().ifBlank { if (item.isTv) "剧集" else "电影" }
        Text(override ?: item.cardMetadataLine().ifBlank { fullMetadata }, color = TvColors.Secondary,
            modifier = Modifier.semantics { text = AnnotatedString(fullMetadata) },
            fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
