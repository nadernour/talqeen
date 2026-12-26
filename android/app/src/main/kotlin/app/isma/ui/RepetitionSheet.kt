package app.isma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.isma.R
import app.isma.data.Repetition
import kotlinx.coroutines.launch

private const val MAX_ROUNDS = 10

/** One step after the last number, a verse or all the chosen ones are practised without end. */
private const val WITHOUT_END_STEP = MAX_ROUNDS + 1

/**
 * Lets the user choose how often to practise each part, each verse, and all of them together.
 *
 * It looks the same for all verses, because the choice is kept for all of them.
 *
 * @param range the name of the chosen verses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepetitionSheet(
    initial: Repetition,
    range: String,
    onChange: (Repetition) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    // Saving takes a moment, and quick taps must not count from the old number
    var repetition by remember { mutableStateOf(initial) }
    fun change(changed: Repetition) {
        repetition = changed
        onChange(changed)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SheetTitle(stringResource(R.string.repeat))
            Column(verticalArrangement = Arrangement.spacedBy(JoinedGap)) {
                Stepper(
                    label = stringResource(R.string.each_part),
                    value = repetition.partRounds,
                    max = MAX_ROUNDS,
                    text = times(repetition.partRounds),
                    onChange = { change(repetition.copy(partRounds = it)) },
                    shape = shapeInColumn(0, 3),
                )
                Stepper(
                    label = stringResource(R.string.each_verse),
                    value = stepOf(repetition.verseRounds),
                    max = WITHOUT_END_STEP,
                    text = times(repetition.verseRounds),
                    onChange = { change(repetition.copy(verseRounds = roundsOf(it))) },
                    shape = shapeInColumn(1, 3),
                )
                Stepper(
                    label = range,
                    value = stepOf(repetition.rangeRounds),
                    max = WITHOUT_END_STEP,
                    text = times(repetition.rangeRounds),
                    onChange = { change(repetition.copy(rangeRounds = roundsOf(it))) },
                    shape = shapeInColumn(2, 3),
                )
            }
            Text(
                text = explanation(repetition),
                modifier = Modifier.padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                minLines = 2, // Keeps the button below in its place
            )
            DoneButton(
                onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
            )
        }
    }
}

private fun stepOf(rounds: Int): Int = minOf(rounds, WITHOUT_END_STEP)

private fun roundsOf(step: Int): Int = if (step == WITHOUT_END_STEP) Repetition.WITHOUT_END else step

/** What will happen, in a few words. */
@Composable
private fun explanation(repetition: Repetition): String {
    val (parts, verses, range) = repetition
    val isVerseWithoutEnd = verses == Repetition.WITHOUT_END
    return listOfNotNull(
        when {
            isVerseWithoutEnd -> stringResource(R.string.verse_without_end)
            else -> pluralStringResource(R.plurals.practise_each_verse, verses, verses)
        },
        if (parts > 1) pluralStringResource(R.plurals.practise_each_part, parts, parts) else null,
        when {
            range == 1 || isVerseWithoutEnd -> null
            range == Repetition.WITHOUT_END -> stringResource(R.string.range_without_end)
            else -> pluralStringResource(R.plurals.practise_range, range, range)
        },
    ).joinToString(" ")
}

@Composable
fun times(rounds: Int): String = when (rounds) {
    Repetition.WITHOUT_END -> stringResource(R.string.without_end)
    else -> pluralStringResource(R.plurals.times, rounds, rounds)
}

@Composable
private fun Stepper(
    label: String,
    value: Int,
    max: Int,
    text: String,
    onChange: (Int) -> Unit,
    shape: Shape,
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StepButton(
                    icon = R.drawable.ic_remove,
                    description = stringResource(R.string.less, label),
                    isEnabled = value > 1,
                    onClick = { onChange(value - 1) },
                )
                Text(
                    text = text,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge,
                )
                StepButton(
                    icon = R.drawable.ic_add,
                    description = stringResource(R.string.more, label),
                    isEnabled = value < max,
                    onClick = { onChange(value + 1) },
                )
            }
        }
    }
}

@Composable
private fun StepButton(icon: Int, description: String, isEnabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(ControlHeight),
        enabled = isEnabled,
    ) {
        Icon(painterResource(icon), description, Modifier.size(28.dp))
    }
}

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.headlineSmall)
}

@Composable
fun DoneButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = ControlHeight)) {
        Text(stringResource(R.string.done), style = MaterialTheme.typography.titleMedium)
    }
}

/** A sheet that is either open as far as it needs, or closed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
)
