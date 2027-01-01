package com.northphoenix.hairdresserclientmanager

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult

/**
 * For Compose UI tests: a text laid out on one line with nothing of it cut off, neither with «…»
 * nor clipped at the end of its place nor broken onto a line past its `maxLines`.
 *
 * Not `TextLayoutResult.hasVisualOverflow`: a text of one line (`maxLines = 1`, or no wrapping) is
 * laid out as wide as its place and then sized to its line, so it reports overflow when it fits.
 */
val isWholeOnOneLine = SemanticsMatcher("whole on one line") { node ->
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    layouts.single().let { layout ->
        layout.lineCount == 1 &&
            !layout.multiParagraph.didExceedMaxLines &&
            !layout.isLineEllipsized(0) &&
            layout.getLineRight(0) <= layout.size.width + 0.5f
    }
}

/** Text that goes on to another line only between words (after a space), never inside a word. */
val noWordBrokenInside = SemanticsMatcher("no word broken inside") { node ->
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    layouts.single().let { layout ->
        val text = layout.layoutInput.text.text

        (0 until layout.lineCount - 1).all { line ->
            val end = layout.getLineEnd(line)

            text.getOrNull(end - 1)?.isWhitespace() == true || text.getOrNull(end)?.isWhitespace() == true
        }
    }
}
