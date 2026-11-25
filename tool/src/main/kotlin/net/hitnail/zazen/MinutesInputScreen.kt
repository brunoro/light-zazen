package net.hitnail.zazen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

// The numpad's digit cap bounds the maximum duration (3 digits → 999 minutes).
private const val MAX_DIGITS = 3

/** Returns minutes of at least [MIN_MINUTES]; invalid input keeps the editor open. */
class MinutesInputScreen(
    sealedActivity: SealedLightActivity,
    private val title: String,
    private val initialMinutes: Int,
) : SimpleLightScreen<Int>(sealedActivity) {

    @Composable
    override fun Content() {
        val colors by LightThemeController.colors.collectAsState()
        var value by remember { mutableStateOf(initialMinutes.toString()) }
        var invalid by remember { mutableStateOf(false) }

        fun append(digit: Int) {
            if (value.length < MAX_DIGITS) value += digit.toString()
        }

        fun erase() {
            value = value.dropLast(1)
        }

        fun submit() {
            val minutes = parseMinutes(value)
            if (minutes == null) invalid = true else goBack(minutes)
        }

        LightTheme(colors = colors) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack() },
                    ),
                    center = LightTopBarCenter.Text(title),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 2f.gridUnitsAsDp()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    LightText(
                        text = value.ifEmpty { "0" },
                        variant = LightTextVariant.Subtitle,
                        align = TextAlign.Center,
                        monospace = true,
                    )
                    LightText(
                        text = "minutes",
                        variant = LightTextVariant.Detail,
                        align = TextAlign.Center,
                        lighten = true,
                    )
                    Spacer(Modifier.padding(top = 1f.gridUnitsAsDp()))
                    Numpad(onDigit = ::append, onErase = ::erase)
                }
                LightText(
                    text = if (invalid) "at least $MIN_MINUTES minute" else "",
                    variant = LightTextVariant.Detail,
                    align = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 0.5f.gridUnitsAsDp()),
                )
                LightBottomBar(
                    items = listOf(LightBarButton.Text("DONE", onClick = ::submit)),
                )
            }
        }
    }
}

@Composable
private fun Numpad(onDigit: (Int) -> Unit, onErase: () -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.5f.gridUnitsAsDp()),
    ) {
        for (row in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(0.5f.gridUnitsAsDp()),
            ) {
                row.forEach { digit ->
                    NumpadKey(text = "$digit", modifier = Modifier.weight(1f)) { onDigit(digit) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(0.5f.gridUnitsAsDp()),
        ) {
            // Bottom row: empty left column, 0 centered, erase on the right.
            Spacer(Modifier.weight(1f))
            NumpadKey(text = "0", modifier = Modifier.weight(1f)) { onDigit(0) }
            NumpadKey(text = "⌫", modifier = Modifier.weight(1f)) { onErase() }
        }
    }
}

@Composable
private fun NumpadKey(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .lightClickable(onClick = onClick)
            .padding(vertical = 0.5f.gridUnitsAsDp()),
        contentAlignment = Alignment.Center,
    ) {
        LightText(text = text, variant = LightTextVariant.Heading, align = TextAlign.Center)
    }
}
