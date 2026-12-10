package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.SignDefinition
import com.example.ml.SignTranscriptToken
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassMeaningPillFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary
import com.example.ui.theme.GlassTextTertiary
import com.example.ui.theme.ObsidianBackdrop

/**
 * Two-way communication panel: converts the hearing user's spoken voice or typed text
 * into a high-contrast visual ASL Sign Language Transcript (whole-word sign cards +
 * automatic fingerspelled letter tiles + ASL gloss line) for a Deaf/non-speaking signer to read.
 */
@Composable
fun SignReplySheet(
    visible: Boolean,
    replyInputText: String,
    replySourceText: String,
    replyGlossSummary: String,
    replyTokens: List<SignTranscriptToken>,
    isListening: Boolean,
    speechPartialText: String,
    activePlaybackStep: Int?,
    activePlaybackLetter: Int = 0,
    isPlayingSequence: Boolean,
    onInputChange: (String) -> Unit,
    onSubmitText: (String) -> Unit,
    onToggleListening: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSelectStep: (Int) -> Unit,
    onSelectLetter: (Int, Int) -> Unit = { _, _ -> },
    onClearTranscript: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
            slideInVertically(initialOffsetY = { it / 2 }, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
            slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
        modifier = modifier
    ) {
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        val totalAnimationSteps = countTotalAnimationSteps(replyTokens)
        val listState = rememberLazyListState()

        LaunchedEffect(activePlaybackStep) {
            if (activePlaybackStep != null && activePlaybackStep in replyTokens.indices) {
                listState.animateScrollToItem(activePlaybackStep)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .clip(sheetShape)
                .background(Color(0xF00B111E))
                .border(1.dp, GlassCapsuleBorder, sheetShape)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .testTag("sign_reply_sheet")
        ) {
            // Header row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(AuroraCyan.copy(alpha = 0.28f), AuroraIndigo.copy(alpha = 0.34f))
                            )
                        )
                        .border(1.dp, GlassCapsuleBorder, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SignLanguage,
                        contentDescription = null,
                        tint = AuroraCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.reply_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = GlassTextPrimary
                    )
                    Text(
                        text = stringResource(R.string.reply_sheet_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = GlassTextSecondary
                    )
                }

                if (replyTokens.isNotEmpty()) {
                    IconButton(
                        onClick = onClearTranscript,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reply_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.reply_clear_cd),
                            tint = GlassTextSecondary
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reply_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.reply_close_cd),
                        tint = GlassTextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Quick starter phrases for instant 1-tap sign display
            val quickPhrases = listOf(
                stringResource(R.string.reply_quick_hello),
                stringResource(R.string.reply_quick_thank_you),
                stringResource(R.string.reply_quick_help),
                stringResource(R.string.reply_quick_water),
                stringResource(R.string.reply_quick_good),
                stringResource(R.string.reply_quick_wait)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                quickPhrases.forEach { phrase ->
                    Text(
                        text = phrase,
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextPrimary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(GlassCapsuleFill)
                            .border(1.dp, GlassCapsuleBorder, CircleShape)
                            .clickable(role = Role.Button) { onSubmitText(phrase) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("quick_phrase_${phrase.lowercase().replace(" ", "_")}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Visual Sign Language Transcript Section
            if (isListening) {
                ListeningBanner(partialText = speechPartialText)
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (replyTokens.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(GlassCapsuleFill)
                        .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 18.dp, vertical = 22.dp)
                        .testTag("reply_empty_state")
                ) {
                    Text(
                        text = stringResource(R.string.reply_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GlassTextSecondary
                    )
                }
            } else {
                // Readable Source Text + ASL Gloss Summary + Play Walkthrough Control
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(GlassCapsuleFill)
                        .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(20.dp))
                        .padding(14.dp)
                        .testTag("reply_sign_transcript_box")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = replySourceText,
                                style = MaterialTheme.typography.titleMedium,
                                color = GlassTextPrimary,
                                modifier = Modifier.testTag("reply_source_text")
                            )
                            if (replyGlossSummary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = replyGlossSummary,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = AuroraCyan,
                                    modifier = Modifier.testTag("reply_asl_gloss_summary")
                                )
                            }
                        }

                        if (totalAnimationSteps > 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(AuroraCyan.copy(alpha = 0.18f))
                                    .border(1.dp, AuroraCyan.copy(alpha = 0.55f), CircleShape)
                                    .clickable { onTogglePlayback() }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("reply_play_toggle")
                            ) {
                                Icon(
                                    imageVector = if (isPlayingSequence) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (isPlayingSequence) R.string.reply_pause_signs else R.string.reply_play_signs
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GlassTextPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Visual ASL Sign Sequence Cards
                    LazyRow(
                        state = listState,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(end = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reply_sign_cards_row")
                    ) {
                        itemsIndexed(replyTokens) { index, token ->
                            val isActive = activePlaybackStep == index
                            when (token) {
                                is SignTranscriptToken.WordSign -> {
                                    WordSignCard(
                                        definition = token.definition,
                                        isHighlighted = isActive,
                                        onClick = { onSelectStep(index) }
                                    )
                                }

                                is SignTranscriptToken.FingerspelledWord -> {
                                    FingerspelledWordCard(
                                        word = token.word,
                                        letters = token.letters,
                                        isHighlighted = isActive,
                                        activeLetterIndex = if (isActive) activePlaybackLetter else null,
                                        onClick = { onSelectStep(index) },
                                        onSelectLetter = { letterIdx -> onSelectLetter(index, letterIdx) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Bottom Type + Speak Input Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = replyInputText,
                    onValueChange = onInputChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.reply_input_hint),
                            color = GlassTextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = GlassTextPrimary,
                        unfocusedTextColor = GlassTextPrimary,
                        focusedBorderColor = AuroraCyan,
                        unfocusedBorderColor = GlassCapsuleBorder,
                        focusedContainerColor = GlassCapsuleFill,
                        unfocusedContainerColor = GlassCapsuleFill,
                        cursorColor = AuroraCyan
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (replyInputText.isNotBlank()) {
                                onSubmitText(replyInputText)
                            }
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reply_text_input")
                )

                // Convert typed text button
                val canSend = replyInputText.isNotBlank()
                val sendCd = stringResource(R.string.reply_send_cd)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (canSend) AuroraCyan else GlassCapsuleFill)
                        .border(1.dp, if (canSend) AuroraCyan else GlassCapsuleBorder, CircleShape)
                        .clickable(enabled = canSend, role = Role.Button) { onSubmitText(replyInputText) }
                        .testTag("reply_send_button")
                        .semantics { contentDescription = sendCd }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = null,
                        tint = if (canSend) ObsidianBackdrop else GlassTextTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Speak-to-Sign Mic button
                val micCd = stringResource(
                    if (isListening) R.string.reply_mic_stop_cd else R.string.reply_mic_start_cd
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isListening) {
                                Brush.linearGradient(listOf(AuroraViolet, AuroraCyan))
                            } else {
                                Brush.linearGradient(listOf(AuroraIndigo.copy(alpha = 0.72f), AuroraCyan.copy(alpha = 0.65f)))
                            }
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                        .clickable(role = Role.Button) { onToggleListening() }
                        .testTag("reply_mic_button")
                        .semantics { contentDescription = micCd }
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = GlassTextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ListeningBanner(partialText: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AuroraIndigo.copy(alpha = 0.24f))
            .border(1.dp, AuroraCyan.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("reply_listening_banner")
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = AuroraCyan,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = partialText.ifBlank { stringResource(R.string.reply_listening_hint) },
            style = MaterialTheme.typography.bodyMedium,
            color = GlassTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WordSignCard(
    definition: SignDefinition,
    isHighlighted: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (isHighlighted) AuroraCyan else GlassCapsuleBorder
    val bgColor = if (isHighlighted) AuroraCyan.copy(alpha = 0.16f) else GlassMeaningPillFill

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .widthIn(min = 104.dp, max = 144.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(if (isHighlighted) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("sign_card_${definition.id}")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(AuroraCyan.copy(alpha = 0.28f), AuroraIndigo.copy(alpha = 0.36f))
                    )
                )
                .border(1.dp, GlassCapsuleBorder, CircleShape)
        ) {
            AslHandIllustration(
                signId = definition.id,
                modifier = Modifier.size(40.dp),
                accentColor = AuroraCyan
            )
        }

        Text(
            text = definition.gloss.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = GlassTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = definition.meaning,
            style = MaterialTheme.typography.labelSmall,
            color = GlassTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FingerspelledWordCard(
    word: String,
    letters: List<SignDefinition>,
    isHighlighted: Boolean,
    activeLetterIndex: Int?,
    onClick: () -> Unit,
    onSelectLetter: (Int) -> Unit
) {
    val borderColor = if (isHighlighted) AuroraMint else GlassCapsuleBorder
    val bgColor = if (isHighlighted) AuroraMint.copy(alpha = 0.12f) else GlassMeaningPillFill
    val letterRowState = rememberLazyListState()

    LaunchedEffect(isHighlighted, activeLetterIndex) {
        if (isHighlighted && activeLetterIndex != null && activeLetterIndex in letters.indices) {
            letterRowState.animateScrollToItem(activeLetterIndex)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .widthIn(min = 112.dp, max = 260.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(if (isHighlighted) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("fingerspelled_card_$word")
    ) {
        Text(
            text = "FINGERSPELL: $word",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = AuroraMint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        LazyRow(
            state = letterRowState,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(letters) { idx, letter ->
                val isCurrentLetter = isHighlighted && activeLetterIndex == idx
                val letterCd = stringResource(R.string.stage_letter_chip_cd, letter.gloss)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .widthIn(min = 48.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrentLetter) AuroraMint.copy(alpha = 0.24f) else GlassCapsuleFill)
                        .border(
                            width = if (isCurrentLetter) 1.4.dp else 1.dp,
                            color = if (isCurrentLetter) AuroraMint else GlassCapsuleBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(role = Role.Button) { onSelectLetter(idx) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .semantics(mergeDescendants = true) { contentDescription = letterCd }
                ) {
                    AslHandIllustration(
                        signId = letter.id,
                        modifier = Modifier.size(26.dp),
                        accentColor = AuroraMint,
                        showMotionCues = true
                    )
                    Text(
                        text = letter.gloss,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (isCurrentLetter) GlassTextPrimary else AuroraMint
                    )
                }
            }
        }
    }
}

private fun countTotalAnimationSteps(tokens: List<SignTranscriptToken>): Int =
    tokens.sumOf { token ->
        when (token) {
            is SignTranscriptToken.WordSign -> 1
            is SignTranscriptToken.FingerspelledWord -> token.letters.size.coerceAtLeast(1)
        }
    }
