package com.example.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalPraqniColors
import com.example.ui.theme.bilingualFontFamily

@Composable
fun VoiceListeningBar(
    partialText: String,
    rmsDb: Float,
    onStopClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalPraqniColors.current
    val normalizedLevel = ((rmsDb + 2f) / 12f).coerceIn(0.15f, 1f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Audio-reactive 5-bar waveform
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(28.dp),
            ) {
                val multipliers = listOf(0.55f, 0.9f, 1.0f, 0.8f, 0.5f)
                multipliers.forEachIndexed { idx, mult ->
                    val targetHeight by animateDpAsState(
                        targetValue = (6 + (20 * normalizedLevel * mult)).dp,
                        animationSpec = spring(stiffness = 500f),
                        label = "wave_$idx",
                    )
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(targetHeight)
                            .background(
                                color = if (idx == 2) extended.accentSpark else MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                            ),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (partialText.isBlank()) {
                        stringResource(R.string.listening_label)
                    } else {
                        partialText
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = bilingualFontFamily(partialText),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onStopClick,
                modifier = Modifier.testTag("voice_stop_button"),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = stringResource(R.string.voice_stop),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
