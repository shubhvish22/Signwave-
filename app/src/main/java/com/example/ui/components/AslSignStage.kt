package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ml.SignLanguageTranslator
import com.example.ml.SignTranscriptToken
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary

/**
 * Large upper visual ASL stage displayed above [SignReplySheet] so the Deaf / non-speaking
 * viewer can clearly see each animated sign language handshape and gesture cue from across the screen.
 */
@Composable
fun AslSignStage(
    replyTokens: List<SignTranscriptToken>,
    activePlaybackStep: Int?,
    activePlaybackLetter: Int = 0,
    isPlayingSequence: Boolean,
    onSelectStep: (Int) -> Unit,
    onSelectLetter: (Int, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val stageShape = RoundedCornerShape(28.dp)

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(stageShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xE60D1628),
                        Color(0xEB08101E)
                    )
                )
            )
            .border(1.5.dp, GlassCapsuleBorder, stageShape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("asl_sign_stage")
    ) {
        val availableHeight = maxHeight
        val isCompactStage = availableHeight < 210.dp

        if (replyTokens.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                if (!isCompactStage) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        AuroraCyan.copy(alpha = 0.22f),
                                        AuroraIndigo.copy(alpha = 0.30f)
                                    )
                                )
                            )
                            .border(1.dp, AuroraCyan.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SignLanguage,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text(
                    text = stringResource(R.string.stage_empty_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = GlassTextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.stage_empty_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = GlassTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            return@BoxWithConstraints
        }

        val currentIdx = (activePlaybackStep ?: 0).coerceIn(0, replyTokens.lastIndex)
        val activeToken = replyTokens[currentIdx]
        val currentLetterIdx = when (activeToken) {
            is SignTranscriptToken.FingerspelledWord ->
                activePlaybackLetter.coerceIn(0, (activeToken.letters.size - 1).coerceAtLeast(0))
            is SignTranscriptToken.WordSign -> 0
        }
        val canStepPrev = currentIdx > 0 || (activeToken is SignTranscriptToken.FingerspelledWord && currentLetterIdx > 0)
        val canStepNext = currentIdx < replyTokens.lastIndex ||
            (activeToken is SignTranscriptToken.FingerspelledWord && currentLetterIdx < activeToken.letters.lastIndex)

        val accentColor = when (activeToken) {
            is SignTranscriptToken.WordSign -> AuroraCyan
            is SignTranscriptToken.FingerspelledWord -> AuroraMint
        }
        val artSize = (availableHeight * 0.44f).coerceIn(52.dp, 180.dp)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxSize()
        ) {
            // Top step bar with Prev / Next controls (steps letter-by-letter inside long words too)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = {
                        if (activeToken is SignTranscriptToken.FingerspelledWord && currentLetterIdx > 0) {
                            onSelectLetter(currentIdx, currentLetterIdx - 1)
                        } else if (currentIdx > 0) {
                            onSelectStep(currentIdx - 1)
                        }
                    },
                    enabled = canStepPrev,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("stage_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.stage_prev_cd),
                        tint = if (canStepPrev) GlassTextPrimary else GlassTextSecondary.copy(alpha = 0.3f)
                    )
                }

                Text(
                    text = stringResource(R.string.reply_step_counter, currentIdx + 1, replyTokens.size),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f))
                        .border(1.dp, accentColor.copy(alpha = 0.45f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )

                IconButton(
                    onClick = {
                        if (activeToken is SignTranscriptToken.FingerspelledWord &&
                            currentLetterIdx < activeToken.letters.lastIndex
                        ) {
                            onSelectLetter(currentIdx, currentLetterIdx + 1)
                        } else if (currentIdx < replyTokens.lastIndex) {
                            onSelectStep(currentIdx + 1)
                        }
                    },
                    enabled = canStepNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("stage_next_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.stage_next_cd),
                        tint = if (canStepNext) {
                            GlassTextPrimary
                        } else {
                            GlassTextSecondary.copy(alpha = 0.3f)
                        }
                    )
                }
            }

            // Giant Animated ASL Handshape Display
            AnimatedContent(
                targetState = currentIdx to activeToken,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "asl_stage_transition",
                modifier = Modifier.weight(1f)
            ) { (_, token) ->
                when (token) {
                    is SignTranscriptToken.WordSign -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                AuroraCyan.copy(alpha = 0.28f),
                                                AuroraIndigo.copy(alpha = 0.22f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                                    .border(1.5.dp, AuroraCyan.copy(alpha = 0.55f), CircleShape)
                            ) {
                                AslHandIllustration(
                                    signId = token.definition.id,
                                    modifier = Modifier.size(artSize * 0.78f),
                                    accentColor = AuroraCyan,
                                    animateMotion = true
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = token.definition.gloss.uppercase(),
                                style = if (isCompactStage) {
                                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                } else {
                                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                },
                                color = GlassTextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (!isCompactStage) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = SignLanguageTranslator.gestureInstruction(token.definition.id),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GlassTextSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }

                    is SignTranscriptToken.FingerspelledWord -> {
                        val safeIdx = currentLetterIdx.coerceIn(0, (token.letters.size - 1).coerceAtLeast(0))
                        val currentLetter = token.letters.getOrNull(safeIdx)
                        val letterRowState = rememberLazyListState()

                        LaunchedEffect(token.word, currentIdx, safeIdx) {
                            if (safeIdx in token.letters.indices) {
                                letterRowState.animateScrollToItem(safeIdx)
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                AuroraMint.copy(alpha = 0.24f),
                                                AuroraIndigo.copy(alpha = 0.20f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                                    .border(1.5.dp, AuroraMint.copy(alpha = 0.60f), RoundedCornerShape(28.dp))
                            ) {
                                AslHandIllustration(
                                    signId = currentLetter?.id ?: "letter_a",
                                    modifier = Modifier.size(artSize * 0.78f),
                                    accentColor = AuroraMint,
                                    animateMotion = isPlayingSequence
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = if (token.letters.size > 1) {
                                    "${token.word}  •  ${safeIdx + 1}/${token.letters.size}: ${currentLetter?.gloss ?: ""}"
                                } else {
                                    "${token.word}  •  ${currentLetter?.gloss ?: ""}"
                                },
                                style = if (isCompactStage) {
                                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                } else {
                                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                },
                                color = AuroraMint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("stage_fingerspell_label")
                            )

                            if (!isCompactStage && token.letters.size > 1) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LazyRow(
                                    state = letterRowState,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.testTag("stage_letter_chips_row")
                                ) {
                                    itemsIndexed(token.letters) { idx, letter ->
                                        val selected = idx == safeIdx
                                        val chipCd = stringResource(R.string.stage_letter_chip_cd, letter.gloss)
                                        Text(
                                            text = letter.gloss,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = if (selected) GlassTextPrimary else GlassTextSecondary,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (selected) AuroraMint.copy(alpha = 0.28f) else GlassCapsuleFill
                                                )
                                                .border(
                                                    1.dp,
                                                    if (selected) AuroraMint else GlassCapsuleBorder,
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .clickable(role = Role.Button) { onSelectLetter(currentIdx, idx) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                                .testTag("stage_letter_chip_$idx")
                                                .semantics { contentDescription = chipCd }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
