package blue.deniz.vantage.app.ui

import androidx.compose.ui.unit.LayoutDirection
import blue.deniz.vantage.core.MarkdownBlock
import blue.deniz.vantage.core.startsRightToLeft

fun String.contentLayoutDirection(): LayoutDirection = if (startsRightToLeft()) LayoutDirection.Rtl else LayoutDirection.Ltr

fun MarkdownBlock.contentLayoutDirection(): LayoutDirection = if (startsRightToLeft()) LayoutDirection.Rtl else LayoutDirection.Ltr
