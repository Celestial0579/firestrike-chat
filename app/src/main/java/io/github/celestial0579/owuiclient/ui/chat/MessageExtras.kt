// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import io.github.celestial0579.owuiclient.data.chat.BranchPosition
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.Citation
import io.github.celestial0579.owuiclient.data.chat.DetailBlock
import io.github.celestial0579.owuiclient.data.chat.MessageFeedback
import io.github.celestial0579.owuiclient.data.chat.MessageSources
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import io.github.celestial0579.owuiclient.ui.theme.brandMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

// ===================================================================== answer blocks

/** Text, reasoning, tool and code blocks of an answer, in order. */
@Composable
fun AnswerBlocks(
    blocks: List<DetailBlock>,
    citations: Set<Int>,
    onCitation: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        blocks.forEach { block ->
            when (block) {
                is DetailBlock.Text -> SelectionContainer {
                    MessageContent(block.markdown, Modifier.padding(top = 4.dp), citations = citations, onCitation = onCitation)
                }
                is DetailBlock.Reasoning -> ReasoningBlock(block)
                is DetailBlock.ToolCall -> ToolCallBlock(block)
                is DetailBlock.CodeRun -> CodeRunBlock(block)
                is DetailBlock.Collapsible -> CollapsibleBlock(
                    title = block.summary.ifBlank { stringResource(R.string.msg_details) },
                    running = false,
                ) {
                    SelectionContainer { MessageContent(block.body) }
                }
            }
        }
    }
}

@Composable
private fun ReasoningBlock(block: DetailBlock.Reasoning) {
    val title = when {
        !block.done -> stringResource(R.string.msg_thinking)
        block.durationSeconds != null -> {
            val seconds = block.durationSeconds.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            LocalResources.current.getQuantityString(R.plurals.msg_thought_for_seconds, seconds, seconds)
        }
        else -> stringResource(R.string.msg_thought)
    }
    CollapsibleBlock(title = title, running = !block.done) {
        if (block.text.isNotBlank()) {
            SelectionContainer { MessageContent(block.text) }
        }
    }
}

@Composable
private fun ToolCallBlock(block: DetailBlock.ToolCall) {
    val name = block.name.ifBlank { "?" }
    val title = if (block.done) stringResource(R.string.msg_tool_done, name) else stringResource(R.string.msg_tool_running, name)
    CollapsibleBlock(title = title, running = !block.done) {
        if (block.arguments.isNotBlank()) {
            Label(stringResource(R.string.msg_tool_arguments))
            MonoText(block.arguments)
        }
        val result = block.result
        if (result != null) {
            Label(stringResource(R.string.msg_tool_result))
            MonoText(result)
        }
    }
}

@Composable
private fun CodeRunBlock(block: DetailBlock.CodeRun) {
    val title = stringResource(if (block.done) R.string.msg_code_done else R.string.msg_code_running)
    CollapsibleBlock(title = title, running = !block.done) {
        if (block.code.isNotBlank()) {
            MessageContent("```" + block.language + "\n" + block.code + "\n```")
        }
        val output = block.output
        if (output != null) {
            Label(stringResource(R.string.msg_code_output))
            MonoText(output)
        }
    }
}

/** Collapsed by default, like the web app's Collapsible; a bar on the left marks the body. */
@Composable
private fun CollapsibleBlock(title: String, running: Boolean, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val bar = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 6.dp),
        ) {
            if (running) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind { drawRect(bar, size = Size(2.dp.toPx(), size.height)) }
                    .padding(start = 12.dp, bottom = 4.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun MonoText(text: String) {
    SelectionContainer {
        Text(
            text.take(MAX_BLOCK_CHARS),
            fontFamily = brandMono(),
            style = MaterialTheme.typography.bodySmall,
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}

/** Status lines the web app stored (searches, tools); the newest first line, all when opened. */
@Composable
fun StatusLines(lines: List<String>) {
    if (lines.isEmpty()) return
    if (lines.size == 1) {
        Text(
            lines[0],
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        return
    }
    CollapsibleBlock(title = lines.last(), running = false) {
        lines.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

// ===================================================================== citations

/** Numbered source chips under an answer. */
@Composable
fun CitationChips(citations: List<Citation>, onOpen: (Int) -> Unit) {
    if (citations.isEmpty()) return
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            stringResource(R.string.msg_sources),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 4.dp),
        ) {
            citations.forEach { citation ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.clickable { onOpen(citation.number) },
                ) {
                    Text(
                        citation.number.toString() + "  " + MessageSources.shortLabel(citation),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** All sources of an answer; [selected] is opened first. Links open in the browser (http/https only). */
@Composable
fun CitationSheet(citations: List<Citation>, selected: Int?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var open by remember(selected) { mutableStateOf(selected ?: citations.firstOrNull()?.number) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BrandShapes.square) {
        Text(
            stringResource(R.string.msg_sources),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth()) {
            items(citations, key = { it.number.toString() + "|" + it.id }) { citation ->
                val expanded = citation.number == open
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open = if (expanded) null else citation.number }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        "[" + citation.number + "] " + citation.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = if (expanded) 4 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val url = citation.url
                    if (url != null) {
                        Text(
                            url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (expanded) {
                        citation.snippets.take(MAX_SNIPPETS).forEach { snippet ->
                            SelectionContainer {
                                Text(
                                    snippet.trim().take(MAX_SNIPPET_CHARS),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                        if (url != null && MessageSources.isHttpUrl(url)) {
                            TextButton(onClick = { openInBrowser(context, url) }, shape = BrandShapes.square) {
                                Text(stringResource(R.string.msg_source_open))
                            }
                        }
                    }
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Opens an http(s) URL in the browser; anything else is ignored. */
fun openInBrowser(context: Context, url: String) {
    if (!MessageSources.isHttpUrl(url)) return
    val intent = Intent(Intent.ACTION_VIEW, url.trim().toUri())
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // No browser installed.
    }
}

// ===================================================================== actions

/** "< 2/3 >" between alternatives of a message. */
@Composable
fun BranchNav(position: BranchPosition, onPrevious: () -> Unit, onNext: () -> Unit, enabled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious, enabled = enabled && position.index > 1, modifier = Modifier.size(36.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.msg_branch_previous))
        }
        Text(
            position.index.toString() + "/" + position.count,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext, enabled = enabled && position.index < position.count, modifier = Modifier.size(36.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.msg_branch_next))
        }
    }
}

/** Thumbs up / down; the active rating is shown in the accent color. */
@Composable
fun RatingButtons(rating: Int?, enabled: Boolean, onRate: (Int) -> Unit) {
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    IconButton(onClick = { onRate(1) }, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(
            Icons.Filled.ThumbUp,
            contentDescription = stringResource(R.string.msg_rate_good),
            tint = if (rating == 1) active else idle,
            modifier = Modifier.size(18.dp),
        )
    }
    IconButton(onClick = { onRate(-1) }, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(
            Icons.Filled.ThumbUp,
            contentDescription = stringResource(R.string.msg_rate_bad),
            tint = if (rating == -1) active else idle,
            modifier = Modifier.size(18.dp).rotate(180f),
        )
    }
}

/** Info button for answers with usage data (the web app's info icon). */
@Composable
fun InfoButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(
            Icons.Filled.Info,
            contentDescription = stringResource(R.string.msg_info),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** True when the answer carries usage data worth showing (like the web app: any key but `incomplete`). */
fun hasUsage(message: ChatMessage): Boolean =
    (message.raw["usage"] as? JsonObject)?.keys?.any { it != "incomplete" } == true

/** Comment form after a rating (RateComment.svelte): reason, comment and an optional 1-10 rating. */
@Composable
fun RateCommentSheet(
    message: ChatMessage,
    onSave: (reason: String?, comment: String, detailRating: Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val rating = MessageFeedback.rating(message.raw)
    val reasons = if (rating == -1) MessageFeedback.DISLIKE_REASONS else MessageFeedback.LIKE_REASONS
    var reason by rememberSaveable(message.id, rating) { mutableStateOf(MessageFeedback.reason(message.raw)?.takeIf { it in reasons }) }
    var comment by rememberSaveable(message.id) { mutableStateOf(MessageFeedback.comment(message.raw).orEmpty()) }
    var detail by rememberSaveable(message.id, rating) { mutableStateOf(MessageFeedback.detailRating(message.raw)) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BrandShapes.square) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(stringResource(R.string.msg_rate_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            reasons.forEach { key ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { reason = if (reason == key) null else key },
                ) {
                    RadioButton(selected = reason == key, onClick = { reason = if (reason == key) null else key })
                    Text(stringResource(reasonLabel(key)), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.msg_rate_scale), style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (value in 1..10) {
                    // Like the web app: a bad answer can get 1-5, a good one 6-10.
                    val allowed = if (rating == -1) value <= 5 else if (rating == 1) value >= 6 else true
                    val selected = detail == value
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clickable(enabled = allowed) { detail = if (selected) null else value },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                value.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (allowed || selected) {
                                    if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it.take(MAX_COMMENT_CHARS) },
                placeholder = { Text(stringResource(R.string.msg_rate_comment_hint)) },
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
                shape = BrandShapes.square,
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(reason, comment, detail) }, shape = BrandShapes.square) { Text(stringResource(R.string.msg_rate_save)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun reasonLabel(key: String): Int = when (key) {
    "accurate_information" -> R.string.msg_reason_accurate_information
    "followed_instructions_perfectly" -> R.string.msg_reason_followed_instructions_perfectly
    "showcased_creativity" -> R.string.msg_reason_showcased_creativity
    "positive_attitude" -> R.string.msg_reason_positive_attitude
    "attention_to_detail" -> R.string.msg_reason_attention_to_detail
    "thorough_explanation" -> R.string.msg_reason_thorough_explanation
    "dont_like_the_style" -> R.string.msg_reason_dont_like_the_style
    "too_verbose" -> R.string.msg_reason_too_verbose
    "not_helpful" -> R.string.msg_reason_not_helpful
    "not_factually_correct" -> R.string.msg_reason_not_factually_correct
    "didnt_fully_follow_instructions" -> R.string.msg_reason_didnt_fully_follow_instructions
    "refused_when_it_shouldnt_have" -> R.string.msg_reason_refused_when_it_shouldnt_have
    "being_lazy" -> R.string.msg_reason_being_lazy
    else -> R.string.msg_reason_other
}

/** Model and usage of an answer (`message.usage`, as the server sent it). */
@Composable
fun MessageInfoSheet(message: ChatMessage, modelName: String, onDismiss: () -> Unit) {
    val usage = message.raw["usage"] as? JsonObject
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BrandShapes.square) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(stringResource(R.string.msg_info), style = MaterialTheme.typography.titleMedium)
            Label(stringResource(R.string.msg_info_model))
            Text(modelName, style = MaterialTheme.typography.bodyMedium)
            val modelId = message.model
            if (modelId != null && modelId != modelName) {
                Text(modelId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Label(stringResource(R.string.msg_info_usage))
            val entries = usage?.entries?.filter { it.key != "incomplete" && it.value != JsonNull }.orEmpty()
            if (entries.isEmpty()) {
                Text(stringResource(R.string.msg_info_none), style = MaterialTheme.typography.bodySmall)
            } else {
                SelectionContainer {
                    Column {
                        entries.forEach { (key, value) ->
                            Text(
                                key + ": " + (value.stringOrNull ?: value.toString()),
                                fontFamily = brandMono(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ===================================================================== images

private sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    class Loaded(val bitmap: ImageBitmap) : ImageLoad
}

/**
 * Image inside an answer, loaded with the app's authenticated HTTP client for server files
 * (generated images) and without credentials for other hosts; decoded downsampled.
 */
@Composable
fun AnswerImage(url: String, alt: String, modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val targetPx = with(LocalDensity.current) { IMAGE_TARGET_WIDTH.roundToPx() }.coerceAtLeast(1)
    val load by produceState<ImageLoad>(initialValue = ImageLoad.Loading, url, targetPx) {
        val bytes = container.messages.image(url)
        val bitmap = if (bytes == null) null else withContext(Dispatchers.Default) { decodeAnswerImage(bytes, targetPx) }
        value = if (bitmap != null) ImageLoad.Loaded(bitmap.asImageBitmap()) else ImageLoad.Failed
    }
    val description = alt.ifBlank { stringResource(R.string.msg_image) }
    when (val state = load) {
        ImageLoad.Loading -> Box(modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        ImageLoad.Failed -> Text(
            stringResource(R.string.msg_image_failed, description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        is ImageLoad.Loaded -> {
            var viewer by rememberSaveable(url) { mutableStateOf(false) }
            val ratio = (state.bitmap.width.toFloat() / state.bitmap.height.toFloat()).coerceIn(0.2f, 5f)
            Image(
                bitmap = state.bitmap,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = modifier
                    .widthIn(max = IMAGE_TARGET_WIDTH)
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .aspectRatio(ratio)
                    .clickable(onClickLabel = stringResource(R.string.msg_image_open)) { viewer = true },
            )
            if (viewer) ImageViewer(url = url, description = description, onDismiss = { viewer = false })
        }
    }
}

/** Decodes with a power-of-two sample size so that the width is about [targetPx]. */
private fun decodeAnswerImage(bytes: ByteArray, targetPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0 || w > MAX_IMAGE_SIDE || h > MAX_IMAGE_SIDE) {
        null
    } else {
        var sample = 1
        while (w / (sample * 2) >= targetPx) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (e: IllegalArgumentException) {
    null
} catch (e: OutOfMemoryError) {
    null
}

private val IMAGE_TARGET_WIDTH = 480.dp
private const val MAX_IMAGE_SIDE = 8192
private const val MAX_BLOCK_CHARS = 20_000
private const val MAX_SNIPPETS = 5
private const val MAX_SNIPPET_CHARS = 1_500
private const val MAX_COMMENT_CHARS = 2_000
