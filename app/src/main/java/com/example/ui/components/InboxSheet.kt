package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.MessageEntity
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.GlassBubbleBackdrop
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * Local Room Message Inbox sheet displaying completed analyzed sign sentences
 * with gloss breakdown, one-tap TTS replay, clipboard copy, and delete/clear controls.
 */
@Composable
fun InboxSheet(
    visible: Boolean,
    messages: List<MessageEntity>,
    onSpeakMessage: (String) -> Unit,
    onCopyMessage: (String) -> Unit,
    onDeleteMessage: (Long) -> Unit,
    onClearInbox: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    hasMoreMessages: Boolean = false,
    onLoadMoreMessages: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    val currentHasMore by rememberUpdatedState(hasMoreMessages)
    val currentOnLoadMore by rememberUpdatedState(onLoadMoreMessages)

    LaunchedEffect(visible, listState) {
        if (!visible) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            currentHasMore && totalItems > 0 && lastVisible >= totalItems - 2
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                currentOnLoadMore()
            }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = modifier
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("inbox_sheet")
        ) {
            val adaptiveMaxHeight = (maxHeight * 0.86f).coerceIn(220.dp, 560.dp)
            val adaptiveMinHeight = minOf(260.dp, adaptiveMaxHeight)
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .heightIn(min = adaptiveMinHeight, max = adaptiveMaxHeight)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xF50B1120))
                    .border(
                        width = 1.dp,
                        color = GlassCapsuleBorder,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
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
                                    listOf(
                                        AuroraCyan.copy(alpha = 0.28f),
                                        AuroraIndigo.copy(alpha = 0.36f)
                                    )
                                )
                            )
                            .border(1.dp, GlassCapsuleBorder, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.inbox_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = GlassTextPrimary
                        )
                        Text(
                            text = if (messages.isEmpty()) {
                                stringResource(R.string.inbox_subtitle_empty)
                            } else {
                                stringResource(R.string.inbox_subtitle_count, messages.size)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = GlassTextSecondary
                        )
                    }

                    if (messages.isNotEmpty()) {
                        val clearCd = stringResource(R.string.inbox_clear_cd)
                        IconButton(
                            onClick = onClearInbox,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inbox_clear_button")
                                .semantics { contentDescription = clearCd }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = clearCd,
                                tint = GlassTextSecondary
                            )
                        }
                    }

                    val closeCd = stringResource(R.string.inbox_close_cd)
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("inbox_close_button")
                            .semantics { contentDescription = closeCd }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = closeCd,
                            tint = GlassTextPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (messages.isEmpty()) {
                        item(key = "inbox_empty_state_item") {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(GlassBubbleBackdrop)
                                    .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(22.dp))
                                    .padding(24.dp)
                                    .testTag("inbox_empty_state")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forum,
                                    contentDescription = null,
                                    tint = AuroraCyan.copy(alpha = 0.72f),
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.inbox_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = GlassTextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.inbox_empty_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GlassTextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        items(
                            items = messages,
                            key = { it.id }
                        ) { item ->
                            InboxMessageCard(
                                message = item,
                                onSpeak = { onSpeakMessage(item.text) },
                                onCopy = { onCopyMessage(item.text) },
                                onDelete = { onDeleteMessage(item.id) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                CreatorCreditSection()
            }
        }
    }
}

@Composable
private fun InboxMessageCard(
    message: MessageEntity,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val timeLabel = remember(message.timestampMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.timestampMs))
    }
    val speakCd = stringResource(R.string.inbox_speak_cd)
    val copyCd = stringResource(R.string.inbox_copy_cd)
    val deleteCd = stringResource(R.string.inbox_delete_cd)
    val confidencePct = (message.confidence * 100f).roundToInt().coerceIn(0, 100)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(GlassBubbleBackdrop)
            .background(GlassCapsuleFill)
            .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 10.dp)
            .testTag("inbox_message_item_${message.id}")
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GlassTextPrimary
                )
                if (message.glossSequence.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = message.glossSequence,
                        style = MaterialTheme.typography.labelMedium,
                        color = AuroraCyan,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "$timeLabel • ${message.signCount} signs • $confidencePct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = GlassTextSecondary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onSpeak,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("inbox_speak_${message.id}")
                        .semantics { contentDescription = speakCd }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = speakCd,
                        tint = AuroraMint
                    )
                }
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = copyCd }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = copyCd,
                        tint = GlassTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = deleteCd }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = deleteCd,
                        tint = GlassTextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
