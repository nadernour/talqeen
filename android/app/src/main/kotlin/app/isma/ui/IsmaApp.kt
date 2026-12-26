package app.isma.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.isma.R
import app.isma.data.DownloadState
import app.isma.data.reciters
import app.isma.data.surahName
import app.isma.switchLanguage

private val TwoPanesMinWidth = 840.dp

/** A large phone that is held sideways is wide enough, but much lower than any tablet. */
private val TwoPanesMinHeight = 480.dp
private val ListPaneWidth = 400.dp

/** Opens the last practice. The surahs are beside it on a wide screen, and behind it on a phone. */
@Composable
fun IsmaApp(viewModel: SurahListViewModel = viewModel(factory = SurahListViewModel.Factory)) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        uiState?.let { IsmaApp(it, viewModel) }
        // Keeps the system's buttons readable while the list scrolls behind them
        Box(contentAlignment = Alignment.BottomCenter) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsBottomHeight(WindowInsets.navigationBars)
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f)),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IsmaApp(uiState: SurahListUiState, viewModel: SurahListViewModel) {
    val window = LocalWindowInfo.current.containerDpSize
    val hasTwoPanes = window.width >= TwoPanesMinWidth && window.height >= TwoPanesMinHeight
    // The app starts with the list, also with another reciter. Only beside the list is room for the last surah
    var openSurah by rememberSaveable(uiState.reciter.id) {
        mutableStateOf(uiState.lastSurah.takeIf { hasTwoPanes })
    }
    // Changes with every tap that should play at once, see PracticeScreen
    var playRequest by remember { mutableIntStateOf(0) }
    // The surah that opens by itself after its download, unless the user taps something else
    var awaitedSurah by rememberSaveable(uiState.reciter.id) { mutableStateOf<Int?>(null) }
    var isManagingDownloads by rememberSaveable { mutableStateOf(false) }
    // The player goes on to the next surah by itself, also while this screen is closed
    var lastSurah by rememberSaveable(uiState.reciter.id) { mutableStateOf(uiState.lastSurah) }
    if (lastSurah != uiState.lastSurah) {
        if (openSurah != null && openSurah == lastSurah) {
            openSurah = uiState.lastSurah
            playRequest = FOLLOWS_PLAYER
        }
        lastSurah = uiState.lastSurah
    }
    val isAwaitedReady = uiState.surahs
        .any { it.surah.number == awaitedSurah && it.download == DownloadState.Ready }
    if (isAwaitedReady) {
        // It must not replace a practice that is open on a wide screen
        if (openSurah == null) {
            openSurah = awaitedSurah
            playRequest = 0
        }
        awaitedSurah = null
    }
    val activity = LocalActivity.current
    val otherLanguage = stringResource(R.string.other_language)
    // Kept here, so the list is where the user left it after a practice
    val listState = rememberLazyListState()

    val surahList = @Composable { modifier: Modifier ->
        if (isManagingDownloads) {
            BackHandler { isManagingDownloads = false }
            DownloadsScreen(
                onBack = { isManagingDownloads = false },
                modifier = modifier,
            )
        } else {
            SurahListScreen(
                reciters = reciters,
                // The open lesson has its own button to pause
                uiState = if (openSurah == null) uiState else uiState.copy(playingSurah = null),
                openSurah = openSurah.takeIf { hasTwoPanes },
                onReciterChange = viewModel::setReciter,
                onLanguageSwitch = {
                    activity?.switchLanguage(otherLanguage)
                    viewModel.languageChanged()
                },
                onPlay = {
                    openSurah = it.number
                    awaitedSurah = null
                    playRequest = maxOf(playRequest, 0) + 1
                },
                onPause = viewModel::pause,
                onDownload = {
                    awaitedSurah = it.number
                    viewModel.download(it)
                },
                onCancelDownload = {
                    awaitedSurah = null
                    viewModel.cancelDownload(it)
                },
                onCancelDownloadOfAll = viewModel::cancelDownloadOfAll,
                onDownloadAllAgain = viewModel::downloadAll,
                onCloseFailedDownload = viewModel::forgetFailedDownloads,
                onManageDownloads = {
                    awaitedSurah = null
                    isManagingDownloads = true
                },
                modifier = modifier,
                listState = listState,
            )
        }
    }
    val practice = @Composable { number: Int, onBack: (() -> Unit)? ->
        PracticeScreen(uiState.surahs[number - 1].surah, playRequest, onBack)
    }

    if (hasTwoPanes) {
        Row {
            surahList(Modifier.width(ListPaneWidth))
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                openSurah?.let { practice(it, null) } ?: ChooseSurahHint()
            }
        }
    } else {
        BackHandler(enabled = openSurah != null) { openSurah = null }
        AnimatedContent(openSurah, label = "screen", contentKey = { it != null }) { number ->
            if (number == null) surahList(Modifier) else practice(number) { openSurah = null }
        }
    }
}

@Composable
private fun ChooseSurahHint(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.choose_surah),
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun surahName(number: Int): String = LocalResources.current.surahName(number)
