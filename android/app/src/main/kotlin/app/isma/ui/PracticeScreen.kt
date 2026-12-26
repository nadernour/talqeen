package app.isma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.isma.R
import app.isma.data.Phrase
import app.isma.data.Repetition
import app.isma.data.Surah
import app.isma.playback.PlayerState
import java.io.File

const val FOLLOWS_PLAYER = -1

private val MaxContentWidth = 480.dp
private val ShortScreenHeight = 480.dp
private val BoxHeight = 72.dp
private val HeaderHeight = 64.dp

// The room that everything needs: what never changes, and what grows with the letters
private val UprightHeight = 340.dp
private val SidewaysHeight = 188.dp
private val UprightLettersHeight = 100.dp
private val SidewaysLettersHeight = 60.dp

// With very large letters, the choices are below everything else
private val UprightHeightWithoutChoices = 342.dp
private val SidewaysHeightWithoutChoices = 216.dp
private val TurnLettersHeight = 44.dp

private val LowScreenHeight = 360.dp
private const val LARGE_FONT_SCALE = 1.3f

/**
 * Practises one surah: the sheikh recites a phrase, then the user.
 *
 * @param playRequest changes with every tap on a surah that should play at once. It is 0 when the
 * surah only opens, and [FOLLOWS_PLAYER] when the player has gone on to it by itself.
 */
@Composable
fun PracticeScreen(
    surah: Surah,
    playRequest: Int,
    onBack: (() -> Unit)?,
    viewModel: PracticeViewModel = viewModel(factory = PracticeViewModel.Factory),
) {
    LaunchedEffect(surah, playRequest) {
        if (playRequest == FOLLOWS_PLAYER) viewModel.follow(surah) else viewModel.open(surah, play = playRequest > 0)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    PracticeScreen(
        surah = surah,
        uiState = uiState,
        onBack = onBack,
        onPlayOrPause = viewModel::playOrPause,
        onPreviousPhrase = viewModel::previousPhrase,
        onNextPhrase = viewModel::nextPhrase,
        onListeningChange = viewModel::setListening,
        onVersesChange = viewModel::setVerses,
        onRepetitionChange = viewModel::setRepetition,
        onGoToVerse = viewModel::goToVerse,
        onRepeatsSurahChange = viewModel::setRepeatsSurah,
    )
}

@Composable
internal fun PracticeScreen(
    surah: Surah,
    uiState: PracticeUiState?,
    onBack: (() -> Unit)?,
    onPlayOrPause: () -> Unit,
    onPreviousPhrase: () -> Unit,
    onNextPhrase: () -> Unit,
    onListeningChange: (Boolean) -> Unit,
    onVersesChange: (IntRange) -> Unit,
    onRepetitionChange: (Repetition) -> Unit,
    onGoToVerse: (Int) -> Unit,
    onRepeatsSurahChange: (Boolean) -> Unit,
) {
    BoxWithConstraints {
        val fontScale = LocalDensity.current.fontScale
        val isWide = maxWidth > maxHeight
        // Letters that are very large for this screen need another layout
        val hasLargeLetters = hasLargeLetters(maxWidth) ||
            (maxHeight < LowScreenHeight * fontScale && fontScale > LARGE_FONT_SCALE)
        Scaffold(
            topBar = { Header(surah, uiState?.player?.phrase, hasLargeLetters, onBack) },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) { innerPadding ->
            val player = uiState?.player ?: return@Scaffold
            val text = @Composable { modifier: Modifier ->
                Box(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    uiState.text?.let { QuranTextView(it, player, Modifier.fillMaxSize()) }
                }
            }
            val choices = @Composable {
                PracticeChoices(
                    surah = surah,
                    uiState = uiState,
                    verse = player.phrase.verses.last,
                    areStacked = hasLargeLetters,
                    onVersesChange = onVersesChange,
                    onRepetitionChange = onRepetitionChange,
                    onGoToVerse = onGoToVerse,
                    onRepeatsSurahChange = onRepeatsSurahChange,
                )
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(innerPadding)) {
                // A phone that is held sideways has no room for everything below each other
                val isSideways = maxHeight < ShortScreenHeight && maxWidth > maxHeight &&
                    (isWide || !hasLargeLetters)
                val scale = fontScale.coerceAtLeast(1f)
                val neededHeight = when {
                    hasLargeLetters && isSideways -> SidewaysHeightWithoutChoices
                    hasLargeLetters -> UprightHeightWithoutChoices + TurnLettersHeight * scale
                    isSideways -> SidewaysHeight + SidewaysLettersHeight * scale
                    else -> UprightHeight + UprightLettersHeight * scale
                }
                val lessonHeight = max(maxHeight, neededHeight)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(lessonHeight),
                        horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                    ) {
                        if (isSideways) {
                            Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp)) {
                                ModeSwitch(uiState.isListening, onListeningChange)
                                text(Modifier.weight(1f))
                            }
                        }
                        Column(
                            modifier = Modifier
                                .widthIn(max = MaxContentWidth)
                                .weight(1f, fill = false)
                                .fillMaxHeight()
                                .padding(vertical = if (isSideways) 4.dp else 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (isSideways) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                ModeSwitch(uiState.isListening, onListeningChange)
                                text(Modifier.weight(1f))
                            }
                            if (!player.isListening) TurnName(player, isOneLine = hasLargeLetters)
                            PlayerControls(player, onPlayOrPause, onPreviousPhrase, onNextPhrase)
                            if (isSideways) Spacer(Modifier.weight(1f))
                            if (!hasLargeLetters) choices()
                        }
                    }
                    // One swipe shows them. The verse and the buttons of the player come first
                    if (hasLargeLetters) {
                        Box(Modifier.widthIn(max = MaxContentWidth).padding(vertical = 8.dp)) { choices() }
                    }
                }
            }
        }
    }
}

/** Below this width, for letters of the normal size, words in boxes and lists would break. */
private val NarrowScreenWidth = 270.dp

@Composable
fun hasLargeLetters(width: Dp): Boolean = width < NarrowScreenWidth * LocalDensity.current.fontScale

/** The name of the surah, and where the sheikh is in it. */
@Composable
private fun Header(surah: Surah, phrase: Phrase?, hasLargeLetters: Boolean, onBack: (() -> Unit)?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .heightIn(min = HeaderHeight),
        contentAlignment = Alignment.Center,
    ) {
        val backPlace = if (hasLargeLetters) Alignment.TopStart else Alignment.CenterStart
        onBack?.let { Box(Modifier.align(backPlace).padding(horizontal = 8.dp)) { BackButton(it) } }
        Column(
            modifier = Modifier.padding(horizontal = if (hasLargeLetters) 8.dp else 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val name = surahName(surah.number)
            val style = MaterialTheme.typography.headlineSmall
            if (hasLargeLetters) {
                Box(Modifier.padding(horizontal = 56.dp).heightIn(min = ControlHeight), Alignment.Center) {
                    TextInOneLine(AnnotatedString(name), style)
                }
            } else {
                Text(name, style = style)
            }
            phrase?.let { PhraseName(it, isOneText = hasLargeLetters) }
        }
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(ControlHeight)) {
        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
    }
}

/** Boxes that show what is practised. A tap changes it, mostly in a sheet. */
@Composable
private fun PracticeChoices(
    surah: Surah,
    uiState: PracticeUiState,
    verse: Int,
    areStacked: Boolean,
    onVersesChange: (IntRange) -> Unit,
    onRepetitionChange: (Repetition) -> Unit,
    onGoToVerse: (Int) -> Unit,
    onRepeatsSurahChange: (Boolean) -> Unit,
) {
    var isChoosingVerses by rememberSaveable { mutableStateOf(false) }
    var isChangingRepetition by rememberSaveable { mutableStateOf(false) }
    var isGoingToVerse by rememberSaveable { mutableStateOf(false) }
    val repetition = uiState.repetition

    val first = if (areStacked) shapeInColumn(0, 2) else shapeInRow(0, 2)
    val second = if (areStacked) shapeInColumn(1, 2) else shapeInRow(1, 2)
    val boxes = @Composable { box: Modifier ->
        if (uiState.isListening) {
            Choice(
                label = stringResource(R.string.go_to_verse),
                value = stringResource(R.string.number, maxOf(verse, 1)),
                onClick = { isGoingToVerse = true },
                shape = first,
                modifier = box,
            )
            Choice(
                label = stringResource(R.string.repeat_surah),
                value = stringResource(if (uiState.repeatsSurah) R.string.on else R.string.off),
                onClick = { onRepeatsSurahChange(!uiState.repeatsSurah) },
                shape = second,
                modifier = box,
            )
        } else {
            Choice(
                label = stringResource(R.string.practised_verses),
                value = rangeName(uiState.verses, surah.verseCount),
                onClick = { isChoosingVerses = true },
                shape = first,
                modifier = box,
            )
            Choice(
                label = stringResource(R.string.repeat_each_verse),
                value = times(repetition.verseRounds),
                onClick = { isChangingRepetition = true },
                shape = second,
                modifier = box,
            )
        }
    }
    if (areStacked) {
        Column(verticalArrangement = Arrangement.spacedBy(JoinedGap)) { boxes(Modifier.fillMaxWidth()) }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(JoinedGap),
        ) { boxes(Modifier.weight(1f).fillMaxHeight()) }
    }

    if (isChoosingVerses) {
        VersesSheet(
            verseCount = surah.verseCount,
            selected = uiState.verses,
            onSelect = onVersesChange,
            onDismiss = { isChoosingVerses = false },
        )
    }
    if (isChangingRepetition) {
        RepetitionSheet(
            initial = repetition,
            range = when (uiState.verses) {
                1..surah.verseCount -> stringResource(R.string.whole_surah)
                else -> versesName(uiState.verses)
            },
            onChange = onRepetitionChange,
            onDismiss = { isChangingRepetition = false },
        )
    }
    if (isGoingToVerse) {
        GoToVerseSheet(
            verseCount = surah.verseCount,
            current = maxOf(verse, 1),
            onSelect = onGoToVerse,
            onDismiss = { isGoingToVerse = false },
        )
    }
}

@Composable
private fun Choice(
    label: String,
    value: String,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = BoxHeight),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun rangeName(verses: IntRange, verseCount: Int): String = when {
    verses == 1..verseCount -> stringResource(R.string.whole_surah)
    verses.first == verses.last -> stringResource(R.string.number, verses.first)
    else -> stringResource(R.string.range, verses.first, verses.last)
}

@Composable
fun versesName(verses: IntRange): String = when {
    verses.last == 0 -> stringResource(R.string.basmala)
    verses.first == verses.last -> stringResource(R.string.verse, verses.first)
    else -> stringResource(R.string.verses, verses.first, verses.last)
}

@Preview
@Composable
private fun PracticePreview() {
    val phrase = Phrase("", 2, 40, 26..26, 2, 6, startMs = 0, recitedMs = 18_000, heardMs = 19_000, File(""))
    IsmaTheme {
        PracticeScreen(
            surah = Surah(2, 286, 17_000_000),
            uiState = PracticeUiState(20..29, false, Repetition(), PlayerState(phrase, 2, 3, 1, 7_000, true), null),
            onBack = {},
            onPlayOrPause = {},
            onPreviousPhrase = {},
            onListeningChange = {},
            onNextPhrase = {},
            onVersesChange = {},
            onRepetitionChange = {},
            onGoToVerse = {},
            onRepeatsSurahChange = {},
        )
    }
}
