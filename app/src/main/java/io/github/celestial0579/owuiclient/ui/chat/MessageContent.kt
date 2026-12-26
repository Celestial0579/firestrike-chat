// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownInlineContent
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.utils.getUnescapedTextInNode
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.chat.MessageSources
import io.github.celestial0579.owuiclient.ui.theme.Brand
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import io.github.celestial0579.owuiclient.ui.theme.brandMono
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.findChildOfType

/** Copies text to the clipboard; Android 13+ shows its own confirmation. */
fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("message", text))
}

/**
 * Markdown rendering with separately rendered, copyable code blocks and images loaded by the
 * app. Inline references to [citations] (`[1]`) become links that call [onCitation].
 */
@Composable
fun MessageContent(
    content: String,
    modifier: Modifier = Modifier,
    citations: Set<Int> = emptySet(),
    onCitation: (Int) -> Unit = {},
) {
    val segments = remember(content) { splitMarkdown(content) }
    val fallback = LocalUriHandler.current
    val citationClick by rememberUpdatedState(onCitation)
    val handler = remember(fallback) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val number = MessageSources.citationNumber(uri)
                if (number != null) {
                    citationClick(number)
                } else {
                    try {
                        fallback.openUri(uri)
                    } catch (e: RuntimeException) {
                        // No app for this link (ActivityNotFoundException) or an invalid URI.
                    }
                }
            }
        }
    }
    // Inline references are drawn as small source chips (like the web UI), not as links.
    val labelFormat = stringResource(R.string.citation_source)
    val annotator = remember(labelFormat) { citationAnnotator(labelFormat) }
    val chips = citationInlineContent(citations, labelFormat) { number -> citationClick(number) }
    Column(modifier) {
        segments.forEach { segment ->
            when (segment) {
                is Segment.Prose -> {
                    val text = remember(segment.text, citations) { MessageSources.linkify(paragraphBreaks(segment.text), citations) }
                    CompositionLocalProvider(LocalUriHandler provides handler) {
                        Markdown(
                            content = text,
                            modifier = Modifier.fillMaxWidth(),
                            // A small visible gap between paragraphs (library default 2 dp).
                            padding = markdownPadding(block = 4.dp),
                            annotator = annotator,
                            inlineContent = chips,
                        )
                    }
                }
                is Segment.Code -> CodeBlock(segment)
                is Segment.Image -> AnswerImage(url = segment.url, alt = segment.alt, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun CodeBlock(segment: Segment.Code) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        // Brand: Mono on Flaeche tief with a 3 dp bar in Funke on the left.
        val bar = Brand.colors.funke
        Column(
            Modifier
                .drawBehind { drawRect(bar, size = Size(3.dp.toPx(), size.height)) }
                .padding(start = 3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    segment.language.ifBlank { stringResource(R.string.chat_code) },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { copyToClipboard(context, segment.code) }, shape = BrandShapes.square) {
                    Text(stringResource(R.string.action_copy))
                }
            }
            SelectionContainer {
                Text(
                    segment.code,
                    fontFamily = brandMono(),
                    style = MaterialTheme.typography.bodySmall,
                    softWrap = false,
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}

// ===================================================================== inline citations

/** Inline content id of the chip for source [number]. */
internal fun citationInlineId(number: Int): String = MessageSources.CITE_SCHEME + number

/**
 * Placeholder width of a chip in em of the surrounding text: digits at about 70 % of the text
 * size plus a little padding. The height stays at 1 em, so lines keep their height.
 */
internal fun citationChipWidthEm(number: Int): Float = 0.42f * number.toString().length + 0.5f

/** Replaces `[n](owui-cite:n)` links with the inline chip of source n (TalkBack: [labelFormat]). */
private fun citationAnnotator(labelFormat: String) = markdownAnnotator { content, child ->
    if (child.type != MarkdownElementTypes.INLINE_LINK) return@markdownAnnotator false
    val destination = child.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)?.getUnescapedTextInNode(content)
    val number = destination?.let { MessageSources.citationNumber(it) } ?: return@markdownAnnotator false
    appendInlineContent(citationInlineId(number), labelFormat.format(number))
    true
}

@Composable
private fun citationInlineContent(numbers: Set<Int>, labelFormat: String, onOpen: (Int) -> Unit) = markdownInlineContent(
    numbers.associate { number ->
        citationInlineId(number) to InlineTextContent(
            Placeholder(width = citationChipWidthEm(number).em, height = 1.em, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter),
        ) {
            CitationChip(number, labelFormat.format(number), onOpen)
        }
    },
)

/**
 * Source number drawn small and muted (about 70 % of the text, no underline, no monospace). The
 * tap opens the source sheet; Compose widens the touch area of such a small target to the
 * minimum touch size (48 dp) without changing the layout.
 */
@Composable
private fun CitationChip(number: Int, label: String, onOpen: (Int) -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button) { onOpen(number) }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick { onOpen(number); true }
            },
    ) {
        Text(
            number.toString(),
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

