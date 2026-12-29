package cn.pxyb.mycontrol.ui.feature.assistant

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel

internal sealed interface AssistantMarkdownBlock {
    data class Paragraph(val text: String) : AssistantMarkdownBlock
    data class Heading(val text: String) : AssistantMarkdownBlock
    data class Bullet(val marker: String, val text: String) : AssistantMarkdownBlock
    data class Code(val code: String) : AssistantMarkdownBlock
}

internal sealed interface AssistantInlineToken {
    data class Plain(val text: String) : AssistantInlineToken
    data class Bold(val text: String) : AssistantInlineToken
    data class Italic(val text: String) : AssistantInlineToken
    data class Code(val text: String) : AssistantInlineToken
    data class Link(val label: String, val url: String) : AssistantInlineToken
}

private val numberedList = Regex("""^(\d+)[.)]\s+(.*)$""")
private val linkPattern = Regex("""^\[([^\]]+)]\(([^)\s]+)\)""")

internal fun parseAssistantMarkdown(source: String): List<AssistantMarkdownBlock> {
    val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
    if (normalized.isBlank()) return emptyList()
    val blocks = mutableListOf<AssistantMarkdownBlock>()
    val paragraph = mutableListOf<String>()
    val codeLines = mutableListOf<String>()
    var inCode = false
    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks += AssistantMarkdownBlock.Paragraph(paragraph.joinToString("\n"))
            paragraph.clear()
        }
    }
    fun flushCode() {
        if (codeLines.isNotEmpty()) {
            blocks += AssistantMarkdownBlock.Code(codeLines.joinToString("\n"))
            codeLines.clear()
        }
    }
    for (rawLine in normalized.split('\n')) {
        val line = rawLine.trimEnd()
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (inCode) {
                flushCode()
                inCode = false
            } else {
                flushParagraph()
                inCode = true
            }
            continue
        }
        if (inCode) {
            codeLines += line
            continue
        }
        if (trimmed.isEmpty()) {
            flushParagraph()
            continue
        }
        val heading = Regex("""^#{1,4}\s+(.+)$""").matchEntire(trimmed)
        if (heading != null) {
            flushParagraph()
            blocks += AssistantMarkdownBlock.Heading(heading.groupValues[1].trim())
            continue
        }
        val numbered = numberedList.matchEntire(trimmed)
        if (numbered != null) {
            flushParagraph()
            blocks += AssistantMarkdownBlock.Bullet("${numbered.groupValues[1]}.", numbered.groupValues[2].trim())
            continue
        }
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") || trimmed.startsWith("• ")) {
            flushParagraph()
            blocks += AssistantMarkdownBlock.Bullet("•", trimmed.drop(2).trim())
            continue
        }
        if (trimmed.startsWith("> ")) {
            paragraph += trimmed.removePrefix("> ").trim()
            continue
        }
        paragraph += trimmed
    }
    flushParagraph()
    flushCode()
    return blocks
}

internal fun parseAssistantInline(text: String): List<AssistantInlineToken> {
    val tokens = mutableListOf<AssistantInlineToken>()
    val plain = StringBuilder()
    fun flushPlain() {
        if (plain.isNotEmpty()) {
            tokens += AssistantInlineToken.Plain(plain.toString())
            plain.clear()
        }
    }
    var index = 0
    while (index < text.length) {
        val rest = text.substring(index)
        if (rest.startsWith("**") || rest.startsWith("__")) {
            val marker = rest.take(2)
            val end = text.indexOf(marker, index + 2)
            if (end > index + 2) {
                flushPlain()
                tokens += AssistantInlineToken.Bold(text.substring(index + 2, end))
                index = end + 2
                continue
            }
        }
        if (rest.startsWith("`")) {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                flushPlain()
                tokens += AssistantInlineToken.Code(text.substring(index + 1, end))
                index = end + 1
                continue
            }
        }
        if (rest.startsWith("[")) {
            val match = linkPattern.find(rest)
            if (match != null) {
                flushPlain()
                tokens += AssistantInlineToken.Link(match.groupValues[1], match.groupValues[2])
                index += match.value.length
                continue
            }
        }
        if ((rest.startsWith("*") && !rest.startsWith("**")) || rest.startsWith("_")) {
            val marker = rest.take(1)
            val end = text.indexOf(marker, index + 1)
            if (end > index + 1 && end - index <= 80) {
                flushPlain()
                tokens += AssistantInlineToken.Italic(text.substring(index + 1, end))
                index = end + 1
                continue
            }
        }
        plain.append(text[index])
        index += 1
    }
    flushPlain()
    return tokens
}

private fun buildInlineMarkdown(
    text: String,
    linkColor: Color,
    codeBackground: Color,
): AnnotatedString = buildAnnotatedString {
    parseAssistantInline(text).forEach { token ->
        when (token) {
            is AssistantInlineToken.Plain -> append(token.text)
            is AssistantInlineToken.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(token.text)
            }
            is AssistantInlineToken.Italic -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) {
                append(token.text)
            }
            is AssistantInlineToken.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground),
            ) { append(token.text) }
            is AssistantInlineToken.Link -> {
                val url = token.url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                if (url == null) {
                    append(token.label)
                } else {
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(
                                style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                            ),
                        ),
                    ) { append(token.label) }
                }
            }
        }
    }
}

@Composable
internal fun AssistantMarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val blocks = remember(text) { parseAssistantMarkdown(text) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerLow
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is AssistantMarkdownBlock.Heading -> Text(
                    text = buildInlineMarkdown(block.text, linkColor, codeBackground),
                    style = style.copy(fontWeight = FontWeight.SemiBold),
                )
                is AssistantMarkdownBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = block.marker,
                        style = style,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.widthIn(min = 14.dp),
                    )
                    Text(
                        text = buildInlineMarkdown(block.text, linkColor, codeBackground),
                        style = style,
                    )
                }
                is AssistantMarkdownBlock.Code -> AppInsetPanel {
                    Text(
                        text = block.code,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
                is AssistantMarkdownBlock.Paragraph -> Text(
                    text = buildInlineMarkdown(block.text, linkColor, codeBackground),
                    style = style,
                )
            }
        }
    }
}
