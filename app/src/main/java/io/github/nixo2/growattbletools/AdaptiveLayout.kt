package io.github.nixo2.growattbletools

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

@Composable
internal fun wideLayout(): Boolean {
    val c = LocalConfiguration.current
    return c.orientation == Configuration.ORIENTATION_LANDSCAPE && c.screenWidthDp >= 600
}

@Composable
internal fun AdaptivePair(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (wideLayout()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { first() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { second() }
        }
    } else {
        first()
        second()
    }
}

@Composable
internal fun AdaptiveFourGroups(
    spacing: androidx.compose.ui.unit.Dp,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    third: @Composable () -> Unit,
    fourth: @Composable () -> Unit
) {
    if (wideLayout()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing)) {
                first(); third()
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing)) {
                second(); fourth()
            }
        }
    } else {
        first(); second(); third(); fourth()
    }
}
