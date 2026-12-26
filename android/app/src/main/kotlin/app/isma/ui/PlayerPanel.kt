package app.isma.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.isma.R
import app.isma.data.Phrase
import app.isma.playback.POSITION_INTERVAL
import app.isma.playback.PlayerState
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

private val RingSize = 124.dp
private val RingRadius = 56.dp
private val RingThickness = 5.5.dp
private val WaveHeight = 2.8.dp
private const val WAVES = 14

/** The empty part between what is over and what is left, as a part of the ring. */
private const val RING_GAP = 0.028f
private const val RING_STEPS = 240
private val PlayButtonSize = 94.dp
private val PlayIconSize = 60.dp
private val ControlsGap = 20.dp
private val SideIconSize = 32.dp
private val ModeIconSize = 22.dp
private val ModeIconGap = 8.dp
private val ModePadding = 12.dp

/** Letters that are too large for one line get smaller, so that no word is broken. */
@Composable
fun TextInOneLine(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = LocalContentColor.current),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/** Uses as many lines as it needs. The letters get smaller until the longest word fits in one. */
@Composable
fun TextInWholeWords(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val size = generateSequence(style.fontSize.value) { it - 1 }.first { size ->
            val sized = style.copy(fontSize = size.sp)
            size <= 8 || text.split(" ").all {
                measurer.measure(it, sized, softWrap = false).size.width <= constraints.maxWidth
            }
        }
        Text(text, style = style.copy(fontSize = size.sp))
    }

/** Whose turn it is, in the color of the ring around the play button, and how often it was. */
@Composable
fun TurnName(player: PlayerState, modifier: Modifier = Modifier, isOneLine: Boolean = false) {
    val color = turnColor(player)
    val turn = stringResource(if (player.isUsersTurn) R.string.your_turn else R.string.listen)
    if (isOneLine) {
        val round = stringResource(R.string.round, player.round, player.rounds)
        val roundStyle = SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 0.7.em)
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color)) { append(turn) }
            if (player.hasCountedRounds) withStyle(roundStyle) { append("   $round") }
        }
        TextInOneLine(text, MaterialTheme.typography.headlineSmall, modifier)
        return
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = turn,
            color = color,
            style = MaterialTheme.typography.headlineSmall,
        )
        if (player.hasCountedRounds) {
            Text(
                text = stringResource(R.string.round, player.round, player.rounds),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun turnColor(player: PlayerState): Color {
    val colors = MaterialTheme.colorScheme
    return if (player.isUsersTurn) colors.tertiary else colors.primary
}

/** A ring that fills during a turn: as a wave while he recites, and as a calm line for the user. */
@Composable
private fun Ring(player: PlayerState) {
    // A new turn starts with an empty ring instead of winding the old one back
    val progress by key(player.phrase, player.round, player.rangeRound, player.isUsersTurn) {
        animateFloatAsState(
            targetValue = player.turnProgress,
            animationSpec = tween(POSITION_INTERVAL.inWholeMilliseconds.toInt(), easing = LinearEasing),
            label = "progress of the turn",
        )
    }
    val waveHeight by animateFloatAsState(if (player.isUsersTurn) 0f else 1f, label = "wave")
    val movement = waveMovement(isMoving = player.isPlaying && !player.isUsersTurn)
    val color = turnColor(player)
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.size(RingSize)) {
        val stroke = Stroke(RingThickness.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (progress < 1 - 2 * RING_GAP) {
            drawPath(ringPart(progress + RING_GAP, 1 - RING_GAP, 0f, 0f), trackColor, style = stroke)
        }
        val end = progress.coerceAtLeast(0.002f) // Shows a dot at the start
        drawPath(ringPart(0f, end, waveHeight, movement.floatValue), color, style = stroke)
    }
}

/** How far the wave has moved. It stands still when the phone shows no animations. */
@Composable
private fun waveMovement(isMoving: Boolean): FloatState {
    val movement = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isMoving) {
        if (!isMoving || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var last = withInfiniteAnimationFrameMillis { it }
        while (true) {
            withInfiniteAnimationFrameMillis {
                // Half a wave in a second
                movement.floatValue = (movement.floatValue + (it - last) / 1000f * PI.toFloat()) % (2 * PI.toFloat())
                last = it
            }
        }
    }
    return movement
}

/** A part of the ring, from 0 at the top to 1. */
private fun DrawScope.ringPart(from: Float, to: Float, waveHeight: Float, movement: Float): Path {
    val path = Path()
    val steps = ceil((to - from) * RING_STEPS).toInt().coerceAtLeast(2)
    repeat(steps + 1) { step ->
        val angle = (from + (to - from) * step / steps) * 2 * PI.toFloat()
        val radius = RingRadius.toPx() + WaveHeight.toPx() * waveHeight * sin(WAVES * angle - movement)
        val x = center.x + radius * sin(angle)
        val y = center.y - radius * cos(angle)
        if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
}

/** Switches between practising and only listening. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModeSwitch(
    isListening: Boolean,
    onChange: (isListening: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val modes = listOf(
        Triple(false, R.string.practise, R.drawable.ic_repeat),
        Triple(true, R.string.listen_only, R.drawable.ic_headphones),
    )
    val style = MaterialTheme.typography.titleMedium
    val roomForWords = (maxWidth - JoinedGap) / modes.size - ModePadding * 2 - ModeIconSize - ModeIconGap
    val words = modes.flatMap { stringResource(it.second).split(" ") }
    val measurer = rememberTextMeasurer()
    val widestWord = words.maxOf { measurer.measure(it, style, softWrap = false).size.width }
    // Without room for whole words, the icons go, and the letters get smaller
    val hasRoom = widestWord <= with(LocalDensity.current) { roomForWords.toPx() }
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(JoinedGap),
    ) {
        modes.forEachIndexed { index, (isListeningMode, name, icon) ->
            val shape = shapeInRow(index, modes.size)
            ToggleButton(
                checked = isListening == isListeningMode,
                onCheckedChange = { if (it) onChange(isListeningMode) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = ControlHeight)
                    .semantics { role = Role.RadioButton },
                shapes = ToggleButtonShapes(shape, pressedShape = shape, checkedShape = SingleShape),
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = ModePadding),
            ) {
                if (hasRoom) {
                    Icon(painterResource(icon), contentDescription = null, Modifier.size(ModeIconSize))
                    Spacer(Modifier.width(ModeIconGap))
                    Text(stringResource(name), textAlign = TextAlign.Center, style = style)
                } else {
                    TextInOneLine(AnnotatedString(stringResource(name)), style)
                }
            }
        }
    }
}

@Composable
fun PhraseName(phrase: Phrase, modifier: Modifier = Modifier, isOneText: Boolean = false) {
    if (isOneText) {
        val part = stringResource(R.string.phrase, phrase.number, phrase.phrasesInVerse)
        val name = versesName(phrase.verses) + if (phrase.phrasesInVerse > 1) " · $part" else ""
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            TextInOneLine(AnnotatedString(name), MaterialTheme.typography.bodyLarge, modifier)
        }
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val style = MaterialTheme.typography.bodyLarge
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(versesName(phrase.verses), color = color, style = style)
        if (phrase.phrasesInVerse > 1) {
            Text("·", color = color, style = style)
            Text(
                text = stringResource(R.string.phrase, phrase.number, phrase.phrasesInVerse),
                color = color,
                style = style,
            )
        }
    }
}

@Composable
fun PlayerControls(
    player: PlayerState,
    onPlayOrPause: () -> Unit,
    onPreviousPhrase: () -> Unit,
    onNextPhrase: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playIcon = if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
    val playLabel = if (player.isPlaying) R.string.pause else R.string.play

    // Media buttons keep their order in languages that are written from right to left
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier.widthIn(max = RingSize + (ControlHeight + ControlsGap) * 2).fillMaxWidth(),
            // On the smallest screens the gaps get smaller, and never a button
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = onPreviousPhrase,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(ControlHeight),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_previous),
                    contentDescription = stringResource(R.string.previous_phrase),
                    modifier = Modifier.size(SideIconSize),
                )
            }
            Box(Modifier.size(RingSize), contentAlignment = Alignment.Center) {
                Ring(player)
                FilledIconButton(
                    onClick = onPlayOrPause,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(PlayButtonSize),
                ) {
                    Icon(
                        painter = painterResource(playIcon),
                        contentDescription = stringResource(playLabel),
                        modifier = Modifier.size(PlayIconSize),
                    )
                }
            }
            FilledTonalIconButton(
                onClick = onNextPhrase,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(ControlHeight),
                enabled = player.hasNextPhrase,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_next),
                    contentDescription = stringResource(R.string.next_phrase),
                    modifier = Modifier.size(SideIconSize),
                )
            }
        }
    }
}
