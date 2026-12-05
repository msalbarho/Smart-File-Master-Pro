package com.smartfilemaster.pro.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily

@Composable
internal fun VectorFileIcon(
    spec: FileIconSpec,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val appColors = LocalAppColors.current
    val strokeColor = if (spec.isLightSurface) {
        Color(0x331E293B)
    } else {
        appColors.divider.copy(alpha = 0.45f)
    }

    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val bodyBrush = Brush.verticalGradient(
                    colors = listOf(spec.topColor, spec.bottomColor),
                    startY = 0f,
                    endY = h,
                )
                val badgeLayout = if (spec.badgeLabel.isNotEmpty() && w >= 12f) {
                    val fontSizePx = when {
                        spec.badgeLabel.length >= 5 -> w * 0.165f
                        spec.badgeLabel.length == 4 -> w * 0.19f
                        else -> w * 0.225f
                    }.coerceAtLeast(6f)
                    textMeasurer.measure(
                        text = spec.badgeLabel,
                        style = TextStyle(
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = fontSizePx.toSp(),
                            color = Color.White,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                } else {
                    null
                }
                val centerText = when (spec.glyph) {
                    FileIconGlyph.LETTER_W -> "W"
                    FileIconGlyph.LETTER_X -> "X"
                    FileIconGlyph.LETTER_P -> "P"
                    FileIconGlyph.MARKDOWN_ARROW -> "M↓"
                    FileIconGlyph.PS_MARK -> "Ps"
                    FileIconGlyph.AI_MARK -> "Ai"
                    FileIconGlyph.FONT_AA -> "Aa"
                    FileIconGlyph.QUESTION_MARK -> "?"
                    else -> null
                }
                val centerLayout = if (centerText != null && w >= 12f) {
                    val scale = if (centerText.length == 1) 0.34f else 0.27f
                    textMeasurer.measure(
                        text = centerText,
                        style = TextStyle(
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = (w * scale).coerceAtLeast(8f).toSp(),
                            color = spec.foregroundColor,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                } else {
                    null
                }

                val foldOffset = w * 0.24f
                val cornerR = w * 0.13f
                val pageLeft = w * 0.12f
                val pageRight = w * 0.88f
                val pageTop = h * 0.06f
                val pageBottom = h * 0.94f

                val pagePath = if (spec.shape == FileIconShape.FOLDED_PAGE) {
                    Path().apply {
                        moveTo(pageLeft + cornerR, pageTop)
                        lineTo(pageRight - foldOffset, pageTop)
                        lineTo(pageRight, pageTop + foldOffset)
                        lineTo(pageRight, pageBottom - cornerR)
                        quadraticTo(pageRight, pageBottom, pageRight - cornerR, pageBottom)
                        lineTo(pageLeft + cornerR, pageBottom)
                        quadraticTo(pageLeft, pageBottom, pageLeft, pageBottom - cornerR)
                        lineTo(pageLeft, pageTop + cornerR)
                        quadraticTo(pageLeft, pageTop, pageLeft + cornerR, pageTop)
                        close()
                    }
                } else {
                    null
                }

                val foldPath = if (spec.shape == FileIconShape.FOLDED_PAGE) {
                    Path().apply {
                        moveTo(pageRight - foldOffset, pageTop)
                        lineTo(pageRight - foldOffset, pageTop + foldOffset - cornerR * 0.35f)
                        quadraticTo(
                            pageRight - foldOffset,
                            pageTop + foldOffset,
                            pageRight - foldOffset + cornerR * 0.35f,
                            pageTop + foldOffset,
                        )
                        lineTo(pageRight, pageTop + foldOffset)
                        close()
                    }
                } else {
                    null
                }

                onDrawBehind {
                    when (spec.shape) {
                        FileIconShape.FOLDED_PAGE -> {
                            drawPath(path = pagePath!!, brush = bodyBrush)
                            drawPath(path = pagePath, color = strokeColor, style = Stroke(width = (w * 0.025f).coerceAtLeast(0.8f)))
                            drawPath(path = foldPath!!, color = spec.foldColor)
                            // Top subtle inner highlight
                            drawLine(
                                color = Color.White.copy(alpha = 0.25f),
                                start = Offset(pageLeft + cornerR, pageTop + w * 0.02f),
                                end = Offset(pageRight - foldOffset, pageTop + w * 0.02f),
                                strokeWidth = (w * 0.02f).coerceAtLeast(0.8f),
                            )
                            if (badgeLayout != null) {
                                val pillLeft = pageLeft + w * 0.08f
                                val pillTop = pageTop + h * 0.08f
                                val pillW = (badgeLayout.size.width + w * 0.14f).coerceAtMost(pageRight - foldOffset - pageLeft + w * 0.08f)
                                val pillH = (badgeLayout.size.height + h * 0.05f)
                                drawRoundRect(
                                    color = spec.badgeColor,
                                    topLeft = Offset(pillLeft, pillTop),
                                    size = Size(pillW, pillH),
                                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                                )
                                drawText(
                                    textLayoutResult = badgeLayout,
                                    topLeft = Offset(
                                        pillLeft + (pillW - badgeLayout.size.width) / 2f,
                                        pillTop + (pillH - badgeLayout.size.height) / 2f,
                                    ),
                                )
                            }
                            val glyphTop = if (badgeLayout != null) h * 0.40f else h * 0.28f
                            val glyphBottom = h * 0.84f
                            spec.glyphPanelColor?.let { panelColor ->
                                drawRoundRect(
                                    color = panelColor,
                                    topLeft = Offset(pageLeft + w * 0.055f, glyphTop),
                                    size = Size(pageRight - pageLeft - w * 0.11f, glyphBottom - glyphTop + h * 0.034f),
                                    cornerRadius = CornerRadius(w * 0.08f),
                                )
                            }
                            drawFileGlyph(
                                glyph = spec.glyph,
                                fg = spec.foregroundColor,
                                accent = spec.accentColor,
                                left = pageLeft + w * 0.11f,
                                top = glyphTop,
                                right = pageRight - w * 0.11f,
                                bottom = glyphBottom,
                                centerLayout = centerLayout,
                                strokeBase = (w * 0.055f).coerceAtLeast(1.2f),
                            )
                        }

                        FileIconShape.ROUNDED_CARD, FileIconShape.APK_BADGE -> {
                            val pad = w * 0.07f
                            val cardW = w - pad * 2f
                            val cardH = h - pad * 2f
                            val cr = CornerRadius(w * 0.20f, w * 0.20f)
                            drawRoundRect(brush = bodyBrush, topLeft = Offset(pad, pad), size = Size(cardW, cardH), cornerRadius = cr)
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.24f),
                                topLeft = Offset(pad + w * 0.04f, pad + h * 0.03f),
                                size = Size(cardW - w * 0.08f, cardH * 0.08f),
                                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                            )
                            drawRoundRect(
                                color = strokeColor,
                                topLeft = Offset(pad, pad),
                                size = Size(cardW, cardH),
                                cornerRadius = cr,
                                style = Stroke(width = (w * 0.025f).coerceAtLeast(0.8f)),
                            )
                            if (spec.shape == FileIconShape.APK_BADGE && spec.badgeLabel != "APK") {
                                // Subtle stacked layer tab at top-right for APKS/XAPK/AAB split packages
                                drawRoundRect(
                                    color = spec.accentColor.copy(alpha = 0.72f),
                                    topLeft = Offset(w * 0.24f, h * 0.02f),
                                    size = Size(w * 0.52f, h * 0.07f),
                                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                                )
                            }
                            if (badgeLayout != null) {
                                val isBottomBadge = spec.shape == FileIconShape.APK_BADGE
                                val pillW = (badgeLayout.size.width + w * 0.16f).coerceAtMost(cardW * 0.86f)
                                val pillH = badgeLayout.size.height + h * 0.05f
                                val pillX = (w - pillW) / 2f
                                val pillY = if (isBottomBadge) h - pad - pillH - h * 0.05f else pad + h * 0.06f
                                drawRoundRect(
                                    color = spec.badgeColor,
                                    topLeft = Offset(pillX, pillY),
                                    size = Size(pillW, pillH),
                                    cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
                                )
                                drawText(
                                    textLayoutResult = badgeLayout,
                                    topLeft = Offset(
                                        pillX + (pillW - badgeLayout.size.width) / 2f,
                                        pillY + (pillH - badgeLayout.size.height) / 2f,
                                    ),
                                )
                            }
                            val glyphTop = if (spec.shape == FileIconShape.APK_BADGE) h * 0.16f else if (badgeLayout != null) h * 0.36f else h * 0.22f
                            val glyphBottom = if (spec.shape == FileIconShape.APK_BADGE) h * 0.62f else h * 0.86f
                            drawFileGlyph(
                                glyph = spec.glyph,
                                fg = spec.foregroundColor,
                                accent = spec.accentColor,
                                left = w * 0.20f,
                                top = glyphTop,
                                right = w * 0.80f,
                                bottom = glyphBottom,
                                centerLayout = centerLayout,
                                strokeBase = (w * 0.055f).coerceAtLeast(1.2f),
                            )
                        }

                        FileIconShape.ARCHIVE_ZIP -> drawArchiveZip(w, h, bodyBrush, spec, badgeLayout)
                        FileIconShape.ARCHIVE_RAR -> drawArchiveRar(w, h, badgeLayout)
                        FileIconShape.ARCHIVE_7Z -> drawArchive7z(w, h, bodyBrush, spec, badgeLayout)
                        FileIconShape.ARCHIVE_BOX -> drawArchiveBox(w, h, bodyBrush, spec, badgeLayout)
                        FileIconShape.ARCHIVE_GZ -> drawArchiveGz(w, h, bodyBrush, spec, badgeLayout)
                        FileIconShape.DATABASE_STACK -> drawDatabaseCard(w, h, bodyBrush, strokeColor, badgeLayout)
                    }
                }
            },
    )
}


@Composable
internal fun VectorFolderIcon(
    kind: FolderVisualKind,
    goldColor: Color,
    goldDarkColor: Color,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    Box(
        modifier = modifier.drawWithCache {
            val w = this.size.width
            val h = this.size.height
            val isBlue = kind == FolderVisualKind.DOWNLOADS
            val isHidden = kind == FolderVisualKind.HIDDEN
            val alpha = if (isHidden) 0.72f else if (kind == FolderVisualKind.EMPTY) 0.88f else 1f
            val backColor = if (isBlue) Color(0xFF1D4ED8) else goldDarkColor
            val frontBrush = if (isBlue) {
                Brush.verticalGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB)), 0f, h)
            } else {
                Brush.verticalGradient(
                    listOf(
                        goldColor.copy(alpha = alpha),
                        goldDarkColor.copy(alpha = alpha),
                    ),
                    0f,
                    h,
                )
            }
            val backPath = Path().apply {
                moveTo(w * 0.08f, h * 0.24f)
                lineTo(w * 0.08f, h * 0.18f)
                quadraticTo(w * 0.08f, h * 0.12f, w * 0.16f, h * 0.12f)
                lineTo(w * 0.39f, h * 0.12f)
                quadraticTo(w * 0.45f, h * 0.12f, w * 0.49f, h * 0.20f)
                lineTo(w * 0.84f, h * 0.20f)
                quadraticTo(w * 0.92f, h * 0.20f, w * 0.92f, h * 0.28f)
                lineTo(w * 0.92f, h * 0.82f)
                quadraticTo(w * 0.92f, h * 0.88f, w * 0.84f, h * 0.88f)
                lineTo(w * 0.16f, h * 0.88f)
                quadraticTo(w * 0.08f, h * 0.88f, w * 0.08f, h * 0.82f)
                close()
            }
            val openFlapPath = if (kind == FolderVisualKind.OPEN) {
                Path().apply {
                    moveTo(w * 0.11f, h * 0.38f)
                    lineTo(w * 0.95f, h * 0.38f)
                    lineTo(w * 0.87f, h * 0.88f)
                    lineTo(w * 0.08f, h * 0.88f)
                    close()
                }
            } else {
                null
            }

            onDrawBehind {
                drawPath(path = backPath, color = backColor.copy(alpha = alpha))
                if (kind != FolderVisualKind.EMPTY) {
                    drawRoundRect(
                        color = Color(0xFFF8FAFC).copy(alpha = if (isHidden) 0.7f else 0.95f),
                        topLeft = Offset(w * 0.14f, h * 0.25f),
                        size = Size(w * 0.72f, h * 0.16f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                    )
                }
                if (openFlapPath != null) {
                    drawPath(path = openFlapPath, brush = frontBrush)
                } else {
                    drawRoundRect(
                        brush = frontBrush,
                        topLeft = Offset(w * 0.08f, h * 0.32f),
                        size = Size(w * 0.84f, h * 0.56f),
                        cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.28f),
                        topLeft = Offset(w * 0.10f, h * 0.33f),
                        size = Size(w * 0.80f, h * 0.055f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
                    )
                    drawRoundRect(
                        color = appColors.divider.copy(alpha = 0.25f),
                        topLeft = Offset(w * 0.08f, h * 0.32f),
                        size = Size(w * 0.84f, h * 0.56f),
                        cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                        style = Stroke(width = (w * 0.02f).coerceAtLeast(0.7f)),
                    )
                }

                drawFolderEmblem(kind, w, h)
            }
        },
    )
}

@Composable
fun StorageRootIcon(
    rootKind: StorageRootVisualKind,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val brush = when (rootKind) {
                    StorageRootVisualKind.INTERNAL_STORAGE -> Brush.verticalGradient(listOf(Color(0xFF38BDF8), Color(0xFF1D4ED8)), 0f, h)
                    StorageRootVisualKind.SD_CARD -> Brush.verticalGradient(listOf(Color(0xFF2DD4BF), Color(0xFF0F766E)), 0f, h)
                    StorageRootVisualKind.USB_STORAGE -> Brush.verticalGradient(listOf(Color(0xFF818CF8), Color(0xFF3730A3)), 0f, h)
                    StorageRootVisualKind.APP_PRIVATE -> Brush.verticalGradient(listOf(Color(0xFF64748B), Color(0xFF1E293B)), 0f, h)
                }
                val sdPath = if (rootKind == StorageRootVisualKind.SD_CARD) {
                    Path().apply {
                        moveTo(w * 0.20f, h * 0.10f)
                        lineTo(w * 0.62f, h * 0.10f)
                        lineTo(w * 0.82f, h * 0.30f)
                        lineTo(w * 0.82f, h * 0.90f)
                        lineTo(w * 0.20f, h * 0.90f)
                        close()
                    }
                } else {
                    null
                }
                onDrawBehind {
                    val cr = CornerRadius(w * 0.18f, w * 0.18f)
                    when (rootKind) {
                        StorageRootVisualKind.INTERNAL_STORAGE -> {
                            drawRoundRect(brush, Offset(w * 0.18f, h * 0.08f), Size(w * 0.64f, h * 0.84f), cr)
                            drawRoundRect(
                                Color(0xFFE0F2FE),
                                Offset(w * 0.25f, h * 0.17f),
                                Size(w * 0.50f, h * 0.58f),
                                CornerRadius(w * 0.08f, w * 0.08f),
                            )
                            drawCircle(Color.White, radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.83f))
                        }

                        StorageRootVisualKind.SD_CARD -> {
                            drawPath(sdPath!!, brush)
                            for (i in 0..3) {
                                drawRect(
                                    Color(0xFFFACC15),
                                    Offset(w * (0.28f + i * 0.10f), h * 0.18f),
                                    Size(w * 0.06f, h * 0.16f),
                                )
                            }
                            drawRoundRect(
                                Color.White.copy(alpha = 0.28f),
                                Offset(w * 0.28f, h * 0.48f),
                                Size(w * 0.46f, h * 0.30f),
                                CornerRadius(w * 0.05f, w * 0.05f),
                            )
                        }

                        StorageRootVisualKind.USB_STORAGE -> {
                            drawRoundRect(
                                Color(0xFFCBD5E1),
                                Offset(w * 0.30f, h * 0.08f),
                                Size(w * 0.40f, h * 0.22f),
                                CornerRadius(w * 0.05f, w * 0.05f),
                            )
                            drawRoundRect(brush, Offset(w * 0.20f, h * 0.28f), Size(w * 0.60f, h * 0.64f), cr)
                            drawRect(Color(0xFF334155), Offset(w * 0.37f, h * 0.14f), Size(w * 0.08f, h * 0.08f))
                            drawRect(Color(0xFF334155), Offset(w * 0.55f, h * 0.14f), Size(w * 0.08f, h * 0.08f))
                            drawCircle(Color.White, radius = w * 0.07f, center = Offset(w * 0.50f, h * 0.60f))
                        }

                        StorageRootVisualKind.APP_PRIVATE -> {
                            drawRoundRect(brush, Offset(w * 0.10f, h * 0.14f), Size(w * 0.80f, h * 0.72f), cr)
                            drawLockEmblem(Color(0xFFFACC15), w * 0.50f, h * 0.52f, w * 0.30f)
                        }
                    }
                }
            },
    )
}

@Composable
fun SpecialSectionIcon(
    kind: SpecialSectionKind,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                onDrawBehind {
                    when (kind) {
                        SpecialSectionKind.INSTALLED_APPS -> {
                            val brush = Brush.verticalGradient(listOf(Color(0xFFA3E635), Color(0xFF16A34A)), 0f, h)
                            drawRoundRect(brush, Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, h * 0.84f), CornerRadius(w * 0.22f, w * 0.22f))
                            drawAndroidEmblem(Color.White, w * 0.24f, h * 0.22f, w * 0.76f, h * 0.78f)
                        }

                        SpecialSectionKind.RECYCLE_BIN -> {
                            val bodyBrush = Brush.verticalGradient(listOf(Color(0xFFA3E635), Color(0xFF16A34A)), 0f, h)
                            drawRoundRect(
                                Color(0xFF84CC16),
                                Offset(w * 0.16f, h * 0.12f),
                                Size(w * 0.68f, h * 0.12f),
                                CornerRadius(w * 0.06f, w * 0.06f),
                            )
                            drawRoundRect(
                                bodyBrush,
                                Offset(w * 0.20f, h * 0.22f),
                                Size(w * 0.60f, h * 0.68f),
                                CornerRadius(w * 0.14f, w * 0.14f),
                            )
                            val stroke = (w * 0.07f).coerceAtLeast(1.4f)
                            drawCircle(
                                color = Color.White,
                                radius = w * 0.16f,
                                center = Offset(w * 0.50f, h * 0.57f),
                                style = Stroke(width = stroke, cap = StrokeCap.Round),
                            )
                            drawCircle(Color(0xFF4ADE80), radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.41f))
                            drawCircle(Color(0xFF4ADE80), radius = w * 0.06f, center = Offset(w * 0.36f, h * 0.66f))
                            drawCircle(Color(0xFF4ADE80), radius = w * 0.06f, center = Offset(w * 0.64f, h * 0.66f))
                        }

                        SpecialSectionKind.APP_PRIVATE_STORAGE -> {
                            val brush = Brush.verticalGradient(listOf(Color(0xFF64748B), Color(0xFF1E293B)), 0f, h)
                            drawRoundRect(brush, Offset(w * 0.10f, h * 0.14f), Size(w * 0.80f, h * 0.72f), CornerRadius(w * 0.18f, w * 0.18f))
                            drawLockEmblem(Color(0xFFFACC15), w * 0.50f, h * 0.52f, w * 0.30f)
                        }
                    }
                }
            },
    )
}

private fun DrawScope.drawFolderEmblem(kind: FolderVisualKind, w: Float, h: Float) {
    val cx = w * 0.50f
    val cy = h * 0.60f
    val stroke = (w * 0.055f).coerceAtLeast(1.2f)
    when (kind) {
        FolderVisualKind.DOWNLOADS -> {
            drawLine(Color.White, Offset(cx, h * 0.44f), Offset(cx, h * 0.72f), strokeWidth = stroke * 1.3f, cap = StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(w * 0.35f, h * 0.61f)
                lineTo(cx, h * 0.76f)
                lineTo(w * 0.65f, h * 0.61f)
            }
            drawPath(arrow, Color.White, style = Stroke(width = stroke * 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        FolderVisualKind.DOCUMENTS -> {
            drawRoundRect(Color.White, Offset(w * 0.34f, h * 0.42f), Size(w * 0.32f, h * 0.36f), CornerRadius(w * 0.04f, w * 0.04f))
            drawLine(Color(0xFF64748B), Offset(w * 0.40f, h * 0.52f), Offset(w * 0.60f, h * 0.52f), strokeWidth = stroke * 0.7f, cap = StrokeCap.Round)
            drawLine(Color(0xFF64748B), Offset(w * 0.40f, h * 0.61f), Offset(w * 0.60f, h * 0.61f), strokeWidth = stroke * 0.7f, cap = StrokeCap.Round)
            drawLine(Color(0xFF64748B), Offset(w * 0.40f, h * 0.70f), Offset(w * 0.54f, h * 0.70f), strokeWidth = stroke * 0.7f, cap = StrokeCap.Round)
        }

        FolderVisualKind.PICTURES -> {
            drawRoundRect(Color.White, Offset(w * 0.30f, h * 0.42f), Size(w * 0.40f, h * 0.34f), CornerRadius(w * 0.05f, w * 0.05f))
            drawRoundRect(Color(0xFF38BDF8), Offset(w * 0.34f, h * 0.46f), Size(w * 0.32f, h * 0.26f), CornerRadius(w * 0.03f, w * 0.03f))
            drawCircle(Color(0xFFFDE047), radius = w * 0.045f, center = Offset(w * 0.43f, h * 0.54f))
            val mtn = Path().apply {
                moveTo(w * 0.34f, h * 0.72f)
                lineTo(w * 0.47f, h * 0.58f)
                lineTo(w * 0.55f, h * 0.65f)
                lineTo(w * 0.61f, h * 0.59f)
                lineTo(w * 0.66f, h * 0.72f)
                close()
            }
            drawPath(mtn, Color(0xFF0284C7))
        }

        FolderVisualKind.CAMERA -> {
            drawRoundRect(Color(0xFF1E293B), Offset(w * 0.30f, h * 0.46f), Size(w * 0.40f, h * 0.28f), CornerRadius(w * 0.06f, w * 0.06f))
            drawCircle(Color(0xFF38BDF8), radius = w * 0.09f, center = Offset(cx, cy))
            drawCircle(Color(0xFF0F172A), radius = w * 0.045f, center = Offset(cx, cy))
        }

        FolderVisualKind.MUSIC -> {
            val noteColor = Color(0xFFEC4899)
            drawCircle(noteColor, radius = w * 0.07f, center = Offset(w * 0.43f, h * 0.70f))
            drawCircle(noteColor, radius = w * 0.07f, center = Offset(w * 0.60f, h * 0.67f))
            drawLine(noteColor, Offset(w * 0.48f, h * 0.45f), Offset(w * 0.48f, h * 0.70f), strokeWidth = stroke)
            drawLine(noteColor, Offset(w * 0.65f, h * 0.42f), Offset(w * 0.65f, h * 0.67f), strokeWidth = stroke)
            drawLine(noteColor, Offset(w * 0.48f, h * 0.45f), Offset(w * 0.65f, h * 0.42f), strokeWidth = stroke * 1.4f, cap = StrokeCap.Round)
        }

        FolderVisualKind.VIDEOS -> {
            drawRoundRect(Color(0xFF6D28D9), Offset(w * 0.30f, h * 0.43f), Size(w * 0.40f, h * 0.34f), CornerRadius(w * 0.05f, w * 0.05f))
            val play = Path().apply {
                moveTo(w * 0.45f, h * 0.51f)
                lineTo(w * 0.60f, cy)
                lineTo(w * 0.45f, h * 0.69f)
                close()
            }
            drawPath(play, Color.White)
        }

        FolderVisualKind.ARCHIVES -> {
            for (i in 0..3) {
                val y = h * (0.37f + i * 0.10f)
                val x = if (i % 2 == 0) w * 0.44f else w * 0.50f
                drawRect(Color(0xFFF8FAFC), Offset(x, y), Size(w * 0.06f, h * 0.05f))
            }
            drawRoundRect(Color.White, Offset(w * 0.44f, h * 0.76f), Size(w * 0.12f, h * 0.08f), CornerRadius(w * 0.03f, w * 0.03f))
        }

        FolderVisualKind.ANDROID -> {
            drawAndroidEmblem(Color(0xFF15803D), w * 0.34f, h * 0.43f, w * 0.66f, h * 0.77f)
        }

        FolderVisualKind.FAVORITE -> {
            drawStarEmblem(Color(0xFFFFFBEB), cx, cy, w * 0.17f)
        }

        FolderVisualKind.RECENT -> {
            drawCircle(Color(0xFF78350F).copy(alpha = 0.25f), radius = w * 0.17f, center = Offset(cx, cy))
            drawCircle(Color.White, radius = w * 0.17f, center = Offset(cx, cy), style = Stroke(width = stroke))
            drawLine(Color.White, Offset(cx, cy), Offset(cx, h * 0.50f), strokeWidth = stroke * 0.9f, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(cx, cy), Offset(w * 0.59f, cy + h * 0.04f), strokeWidth = stroke * 0.9f, cap = StrokeCap.Round)
        }

        FolderVisualKind.PARENT -> {
            val up = Path().apply {
                moveTo(w * 0.36f, h * 0.59f)
                lineTo(cx, h * 0.45f)
                lineTo(w * 0.64f, h * 0.59f)
            }
            drawPath(up, Color(0xFF78350F), style = Stroke(width = stroke * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(Color(0xFF78350F), Offset(cx, h * 0.47f), Offset(cx, h * 0.74f), strokeWidth = stroke * 1.2f, cap = StrokeCap.Round)
        }

        FolderVisualKind.LOCKED -> {
            drawLockEmblem(Color(0xFF78350F), cx, cy, w * 0.26f)
        }

        FolderVisualKind.HIDDEN -> {
            drawCircle(Color(0xFF78350F).copy(alpha = 0.65f), radius = w * 0.13f, center = Offset(cx, cy), style = Stroke(width = stroke))
            drawLine(Color(0xFF78350F).copy(alpha = 0.85f), Offset(w * 0.36f, h * 0.73f), Offset(w * 0.64f, h * 0.47f), strokeWidth = stroke, cap = StrokeCap.Round)
        }

        FolderVisualKind.STANDARD, FolderVisualKind.OPEN, FolderVisualKind.EMPTY -> Unit
    }
}

private fun DrawScope.drawFileGlyph(
    glyph: FileIconGlyph,
    fg: Color,
    accent: Color,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    centerLayout: androidx.compose.ui.text.TextLayoutResult?,
    strokeBase: Float,
) {
    val gw = right - left
    val gh = bottom - top
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f

    if (centerLayout != null && glyph in setOf(
            FileIconGlyph.LETTER_W,
            FileIconGlyph.LETTER_X,
            FileIconGlyph.LETTER_P,
            FileIconGlyph.MARKDOWN_ARROW,
            FileIconGlyph.PS_MARK,
            FileIconGlyph.AI_MARK,
            FileIconGlyph.FONT_AA,
            FileIconGlyph.QUESTION_MARK,
        )
    ) {
        drawText(
            textLayoutResult = centerLayout,
            topLeft = Offset(cx - centerLayout.size.width / 2f, cy - centerLayout.size.height / 2f),
        )
        return
    }

    when (glyph) {
        FileIconGlyph.TEXT_LINES -> {
            for (i in 0..2) {
                val y = top + gh * (0.20f + i * 0.26f)
                val endX = if (i == 2) left + gw * 0.68f else right
                drawLine(fg, Offset(left, y), Offset(endX, y), strokeWidth = strokeBase * 0.9f, cap = StrokeCap.Round)
            }
        }

        FileIconGlyph.CODE_TAGS -> {
            val leftChev = Path().apply {
                moveTo(left + gw * 0.28f, top + gh * 0.25f)
                lineTo(left + gw * 0.06f, cy)
                lineTo(left + gw * 0.28f, bottom - gh * 0.25f)
            }
            val rightChev = Path().apply {
                moveTo(right - gw * 0.28f, top + gh * 0.25f)
                lineTo(right - gw * 0.06f, cy)
                lineTo(right - gw * 0.28f, bottom - gh * 0.25f)
            }
            drawPath(leftChev, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(rightChev, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(fg, Offset(cx + gw * 0.09f, top + gh * 0.20f), Offset(cx - gw * 0.09f, bottom - gh * 0.20f), strokeBase, cap = StrokeCap.Round)
        }

        FileIconGlyph.BRACES -> {
            val lBrace = Path().apply {
                moveTo(cx - gw * 0.14f, top + gh * 0.18f)
                lineTo(cx - gw * 0.26f, top + gh * 0.28f)
                lineTo(cx - gw * 0.26f, cy - gh * 0.06f)
                lineTo(left + gw * 0.10f, cy)
                lineTo(cx - gw * 0.26f, cy + gh * 0.06f)
                lineTo(cx - gw * 0.26f, bottom - gh * 0.28f)
                lineTo(cx - gw * 0.14f, bottom - gh * 0.18f)
            }
            val rBrace = Path().apply {
                moveTo(cx + gw * 0.14f, top + gh * 0.18f)
                lineTo(cx + gw * 0.26f, top + gh * 0.28f)
                lineTo(cx + gw * 0.26f, cy - gh * 0.06f)
                lineTo(right - gw * 0.10f, cy)
                lineTo(cx + gw * 0.26f, cy + gh * 0.06f)
                lineTo(cx + gw * 0.26f, bottom - gh * 0.28f)
                lineTo(cx + gw * 0.14f, bottom - gh * 0.18f)
            }
            drawPath(lBrace, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(rBrace, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        FileIconGlyph.PDF_RIBBON -> {
            val ribbon = Path().apply {
                moveTo(cx, top + gh * 0.12f)
                quadraticTo(cx - gw * 0.24f, cy + gh * 0.18f, left + gw * 0.14f, bottom - gh * 0.20f)
                quadraticTo(cx, bottom - gh * 0.34f, right - gw * 0.14f, bottom - gh * 0.20f)
                quadraticTo(cx + gw * 0.24f, cy + gh * 0.18f, cx, top + gh * 0.12f)
            }
            drawPath(ribbon, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        FileIconGlyph.TABLE_GRID -> {
            val boxTop = top + gh * 0.14f
            val boxH = gh * 0.72f
            drawRoundRect(
                fg,
                Offset(left + gw * 0.06f, boxTop),
                Size(gw * 0.88f, boxH),
                CornerRadius(gw * 0.08f, gw * 0.08f),
                style = Stroke(strokeBase * 0.85f),
            )
            drawLine(fg, Offset(left + gw * 0.06f, boxTop + boxH * 0.35f), Offset(right - gw * 0.06f, boxTop + boxH * 0.35f), strokeBase * 0.75f)
            drawLine(fg, Offset(left + gw * 0.06f, boxTop + boxH * 0.68f), Offset(right - gw * 0.06f, boxTop + boxH * 0.68f), strokeBase * 0.75f)
            drawLine(fg, Offset(left + gw * 0.42f, boxTop), Offset(left + gw * 0.42f, boxTop + boxH), strokeBase * 0.75f)
            drawLine(fg, Offset(left + gw * 0.70f, boxTop), Offset(left + gw * 0.70f, boxTop + boxH), strokeBase * 0.75f)
        }

        FileIconGlyph.PIE_CHART -> {
            val r = minOf(gw, gh) * 0.36f
            drawCircle(fg, radius = r, center = Offset(cx, cy), style = Stroke(strokeBase))
            drawLine(fg, Offset(cx, cy), Offset(cx, cy - r), strokeBase, cap = StrokeCap.Round)
            drawLine(fg, Offset(cx, cy), Offset(cx + r * 0.85f, cy + r * 0.45f), strokeBase, cap = StrokeCap.Round)
        }

        FileIconGlyph.BOOK -> {
            drawRoundRect(fg, Offset(left + gw * 0.14f, top + gh * 0.12f), Size(gw * 0.72f, gh * 0.76f), CornerRadius(gw * 0.08f, gw * 0.08f), style = Stroke(strokeBase))
            drawLine(fg, Offset(cx, top + gh * 0.14f), Offset(cx, bottom - gh * 0.14f), strokeBase * 0.85f)
        }

        FileIconGlyph.PHOTO_LANDSCAPE -> {
            drawCircle(Color(0xFFFDE047), radius = minOf(gw, gh) * 0.14f, center = Offset(left + gw * 0.28f, top + gh * 0.28f))
            val peaks = Path().apply {
                moveTo(left, bottom)
                lineTo(left + gw * 0.36f, top + gh * 0.34f)
                lineTo(left + gw * 0.58f, top + gh * 0.60f)
                lineTo(left + gw * 0.78f, top + gh * 0.40f)
                lineTo(right, bottom)
                close()
            }
            drawPath(peaks, fg.copy(alpha = 0.92f))
        }

        FileIconGlyph.SVG_BEZIER -> {
            val curve = Path().apply {
                moveTo(left + gw * 0.12f, bottom - gh * 0.18f)
                quadraticTo(cx, top + gh * 0.05f, right - gw * 0.12f, bottom - gh * 0.18f)
            }
            drawPath(curve, fg, style = Stroke(strokeBase, cap = StrokeCap.Round))
            drawCircle(fg, radius = minOf(gw, gh) * 0.09f, center = Offset(left + gw * 0.12f, bottom - gh * 0.18f))
            drawCircle(fg, radius = minOf(gw, gh) * 0.09f, center = Offset(cx, top + gh * 0.24f))
            drawCircle(fg, radius = minOf(gw, gh) * 0.09f, center = Offset(right - gw * 0.12f, bottom - gh * 0.18f))
        }

        FileIconGlyph.AUDIO_NOTE -> {
            drawCircle(fg, radius = minOf(gw, gh) * 0.14f, center = Offset(cx - gw * 0.14f, bottom - gh * 0.20f))
            drawCircle(fg, radius = minOf(gw, gh) * 0.14f, center = Offset(cx + gw * 0.22f, bottom - gh * 0.26f))
            drawLine(fg, Offset(cx - gw * 0.04f, top + gh * 0.14f), Offset(cx - gw * 0.04f, bottom - gh * 0.20f), strokeBase)
            drawLine(fg, Offset(cx + gw * 0.32f, top + gh * 0.08f), Offset(cx + gw * 0.32f, bottom - gh * 0.26f), strokeBase)
            drawLine(fg, Offset(cx - gw * 0.04f, top + gh * 0.14f), Offset(cx + gw * 0.32f, top + gh * 0.08f), strokeBase * 1.4f, cap = StrokeCap.Round)
        }

        FileIconGlyph.AUDIO_WAVE -> {
            val heights = floatArrayOf(0.28f, 0.56f, 0.85f, 0.48f, 0.72f, 0.32f)
            val step = gw / (heights.size + 1)
            heights.forEachIndexed { idx, frac ->
                val x = left + step * (idx + 1)
                val half = (gh * frac) / 2f
                drawLine(fg, Offset(x, cy - half), Offset(x, cy + half), strokeBase, cap = StrokeCap.Round)
            }
        }

        FileIconGlyph.AUDIO_EQ -> {
            val heights = floatArrayOf(0.45f, 0.80f, 0.55f, 0.75f)
            val barW = gw * 0.14f
            val gap = (gw - barW * heights.size) / (heights.size + 1)
            heights.forEachIndexed { idx, frac ->
                val x = left + gap * (idx + 1) + barW * idx
                val bh = gh * frac
                drawRoundRect(fg, Offset(x, bottom - bh - gh * 0.06f), Size(barW, bh), CornerRadius(barW * 0.4f, barW * 0.4f))
            }
        }

        FileIconGlyph.VIDEO_PLAY_CIRCLE -> {
            val r = minOf(gw, gh) * 0.36f
            drawCircle(fg.copy(alpha = 0.22f), radius = r, center = Offset(cx, cy))
            drawCircle(fg, radius = r, center = Offset(cx, cy), style = Stroke(strokeBase * 0.9f))
            val tri = Path().apply {
                moveTo(cx - r * 0.30f, cy - r * 0.42f)
                lineTo(cx + r * 0.48f, cy)
                lineTo(cx - r * 0.30f, cy + r * 0.42f)
                close()
            }
            drawPath(tri, fg)
        }

        FileIconGlyph.VIDEO_CLAPPER -> {
            drawRect(Color.White.copy(alpha = 0.28f), Offset(left, top + gh * 0.06f), Size(gw, gh * 0.18f))
            val tri = Path().apply {
                moveTo(cx - gw * 0.14f, cy - gh * 0.14f)
                lineTo(cx + gw * 0.22f, cy + gh * 0.06f)
                lineTo(cx - gw * 0.14f, cy + gh * 0.26f)
                close()
            }
            drawPath(tri, fg)
        }

        FileIconGlyph.VIDEO_PLAY_BOX -> {
            val tri = Path().apply {
                moveTo(cx - gw * 0.16f, top + gh * 0.20f)
                lineTo(cx + gw * 0.24f, cy)
                lineTo(cx - gw * 0.16f, bottom - gh * 0.20f)
                close()
            }
            drawPath(tri, fg)
        }

        FileIconGlyph.DISC_ISO -> {
            val r = minOf(gw, gh) * 0.38f
            drawCircle(Color(0xFFE2E8F0), radius = r, center = Offset(cx, cy))
            drawCircle(Color(0xFF475569), radius = r * 0.32f, center = Offset(cx, cy))
            drawCircle(Color(0xFF1E293B), radius = r * 0.14f, center = Offset(cx, cy))
        }

        FileIconGlyph.BINARY_BITS -> {
            for (r in 0..2) {
                for (c in 0..2) {
                    val x = left + gw * (0.20f + c * 0.28f)
                    val y = top + gh * (0.22f + r * 0.26f)
                    if ((r + c) % 2 == 0) {
                        drawLine(fg, Offset(x, y - gh * 0.07f), Offset(x, y + gh * 0.07f), strokeBase * 0.85f, cap = StrokeCap.Round)
                    } else {
                        drawCircle(fg, radius = strokeBase * 0.7f, center = Offset(x, y), style = Stroke(strokeBase * 0.65f))
                    }
                }
            }
        }

        FileIconGlyph.WINDOWS_GRID -> {
            val sq = minOf(gw, gh) * 0.30f
            val gap = sq * 0.22f
            drawRect(fg, Offset(cx - sq - gap / 2f, cy - sq - gap / 2f), Size(sq, sq))
            drawRect(fg, Offset(cx + gap / 2f, cy - sq - gap / 2f), Size(sq, sq))
            drawRect(fg, Offset(cx - sq - gap / 2f, cy + gap / 2f), Size(sq, sq))
            drawRect(fg, Offset(cx + gap / 2f, cy + gap / 2f), Size(sq, sq))
        }

        FileIconGlyph.GEAR -> {
            val r = minOf(gw, gh) * 0.28f
            drawCircle(fg, radius = r, center = Offset(cx, cy), style = Stroke(strokeBase * 1.4f))
            for (i in 0..5) {
                val angle = (i * 60.0) * (Math.PI / 180.0)
                val dx = kotlin.math.cos(angle).toFloat()
                val dy = kotlin.math.sin(angle).toFloat()
                drawLine(fg, Offset(cx + dx * r * 0.9f, cy + dy * r * 0.9f), Offset(cx + dx * r * 1.42f, cy + dy * r * 1.42f), strokeBase * 1.1f, cap = StrokeCap.Round)
            }
        }

        FileIconGlyph.LOG_LIST -> {
            for (i in 0..2) {
                val y = top + gh * (0.22f + i * 0.26f)
                drawCircle(fg, radius = strokeBase * 0.55f, center = Offset(left + gw * 0.12f, y))
                drawLine(fg, Offset(left + gw * 0.28f, y), Offset(right - gw * 0.06f, y), strokeBase * 0.9f, cap = StrokeCap.Round)
            }
        }

        FileIconGlyph.SHORTCUT_ARROW -> {
            val arc = Path().apply {
                moveTo(left + gw * 0.18f, bottom - gh * 0.22f)
                quadraticTo(left + gw * 0.24f, top + gh * 0.24f, right - gw * 0.20f, top + gh * 0.28f)
            }
            drawPath(arc, fg, style = Stroke(strokeBase * 1.1f, cap = StrokeCap.Round))
            val head = Path().apply {
                moveTo(right - gw * 0.36f, top + gh * 0.14f)
                lineTo(right - gw * 0.14f, top + gh * 0.29f)
                lineTo(right - gw * 0.34f, top + gh * 0.44f)
            }
            drawPath(head, fg, style = Stroke(strokeBase * 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        FileIconGlyph.CYLINDER_SQL -> {
            val cw = gw * 0.68f
            val cxLeft = cx - cw / 2f
            for (i in 0..2) {
                drawRoundRect(fg.copy(alpha = 0.88f), Offset(cxLeft, top + gh * (0.18f + i * 0.23f)), Size(cw, gh * 0.18f), CornerRadius(cw * 0.3f, gh * 0.08f))
            }
        }

        FileIconGlyph.BACKUP_UNDO, FileIconGlyph.TEMP_CLOCK -> {
            val r = minOf(gw, gh) * 0.32f
            drawCircle(fg, radius = r, center = Offset(cx, cy), style = Stroke(strokeBase))
            drawLine(fg, Offset(cx, cy), Offset(cx, cy - r * 0.55f), strokeBase * 0.9f, cap = StrokeCap.Round)
            drawLine(fg, Offset(cx, cy), Offset(cx + r * 0.45f, cy), strokeBase * 0.9f, cap = StrokeCap.Round)
        }

        FileIconGlyph.ANDROID_ROBOT -> drawAndroidEmblem(fg, left, top, right, bottom)

        FileIconGlyph.TERMINAL_PROMPT -> {
            val chev = Path().apply {
                moveTo(left + gw * 0.14f, top + gh * 0.28f)
                lineTo(left + gw * 0.40f, cy)
                lineTo(left + gw * 0.14f, bottom - gh * 0.28f)
            }
            drawPath(chev, fg, style = Stroke(strokeBase, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(fg, Offset(cx + gw * 0.04f, bottom - gh * 0.28f), Offset(right - gw * 0.10f, bottom - gh * 0.28f), strokeBase, cap = StrokeCap.Round)
        }

        else -> Unit
    }
}

private fun DrawScope.drawArchiveZip(
    w: Float,
    h: Float,
    brush: Brush,
    spec: FileIconSpec,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val pad = w * 0.09f
    val cr = CornerRadius(w * 0.18f, w * 0.18f)
    drawRoundRect(brush, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), cr)
    // Zipper teeth
    val midX = w / 2f
    val tw = w * 0.09f
    val th = h * 0.06f
    for (i in 0..4) {
        val y = h * (0.14f + i * 0.095f)
        val x = if (i % 2 == 0) midX - tw else midX
        drawRect(Color.White.copy(alpha = 0.92f), Offset(x, y), Size(tw, th))
    }
    drawArchiveBadgePill(w, h, spec.badgeColor, badgeLayout)
}

private fun DrawScope.drawArchiveRar(
    w: Float,
    h: Float,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val bands = listOf(Color(0xFFEF4444), Color(0xFF3B82F6), Color(0xFF22C55E))
    val padX = w * 0.11f
    val bandH = h * 0.24f
    bands.forEachIndexed { idx, color ->
        drawRoundRect(
            color = color,
            topLeft = Offset(padX, h * (0.11f + idx * 0.26f)),
            size = Size(w - padX * 2f, bandH),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
        )
    }
    // Golden buckle strap
    drawRect(Color(0xFFFACC15), Offset(w * 0.42f, h * 0.11f), Size(w * 0.16f, h * 0.78f))
    drawRoundRect(Color(0xFF78350F), Offset(w * 0.40f, h * 0.39f), Size(w * 0.20f, h * 0.22f), CornerRadius(w * 0.04f, w * 0.04f), style = Stroke((w * 0.03f).coerceAtLeast(1f)))
    drawArchiveBadgePill(w, h, Color(0xCC1E1B4B), badgeLayout)
}

private fun DrawScope.drawArchive7z(
    w: Float,
    h: Float,
    brush: Brush,
    spec: FileIconSpec,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val pad = w * 0.09f
    drawRoundRect(brush, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(w * 0.18f, w * 0.18f))
    drawRoundRect(Color.White.copy(alpha = 0.14f), Offset(pad + w * 0.06f, pad + h * 0.06f), Size(w * 0.70f, h * 0.10f), CornerRadius(w * 0.05f, w * 0.05f))
    drawArchiveBadgePill(w, h, spec.badgeColor, badgeLayout, centered = true)
}

private fun DrawScope.drawArchiveBox(
    w: Float,
    h: Float,
    brush: Brush,
    spec: FileIconSpec,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val pad = w * 0.09f
    drawRoundRect(brush, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(w * 0.16f, w * 0.16f))
    drawRect(Color.White.copy(alpha = 0.28f), Offset(w * 0.41f, pad), Size(w * 0.18f, h * 0.34f))
    drawArchiveBadgePill(w, h, spec.badgeColor, badgeLayout)
}

private fun DrawScope.drawArchiveGz(
    w: Float,
    h: Float,
    brush: Brush,
    spec: FileIconSpec,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val pad = w * 0.09f
    drawRoundRect(brush, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(w * 0.18f, w * 0.18f))
    for (i in 0..2) {
        drawRoundRect(
            Color.White.copy(alpha = 0.32f),
            Offset(w * 0.20f, h * (0.20f + i * 0.14f)),
            Size(w * 0.60f, h * 0.08f),
            CornerRadius(w * 0.04f, w * 0.04f),
        )
    }
    drawArchiveBadgePill(w, h, spec.badgeColor, badgeLayout)
}

private fun DrawScope.drawDatabaseCard(
    w: Float,
    h: Float,
    brush: Brush,
    strokeColor: Color,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
) {
    val pad = w * 0.08f
    drawRoundRect(brush, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(w * 0.18f, w * 0.18f))
    drawRoundRect(strokeColor, Offset(pad, pad), Size(w - pad * 2f, h - pad * 2f), CornerRadius(w * 0.18f, w * 0.18f), style = Stroke((w * 0.025f).coerceAtLeast(0.8f)))
    for (i in 0..2) {
        drawRoundRect(
            Color(0xFF93C5FD).copy(alpha = 0.85f),
            Offset(w * 0.24f, h * (0.20f + i * 0.16f)),
            Size(w * 0.52f, h * 0.11f),
            CornerRadius(w * 0.10f, h * 0.05f),
        )
    }
    drawArchiveBadgePill(w, h, Color(0xCC020617), badgeLayout)
}

private fun DrawScope.drawArchiveBadgePill(
    w: Float,
    h: Float,
    bg: Color,
    badgeLayout: androidx.compose.ui.text.TextLayoutResult?,
    centered: Boolean = false,
) {
    if (badgeLayout == null) return
    val pillW = (badgeLayout.size.width + w * 0.18f).coerceAtMost(w * 0.84f)
    val pillH = badgeLayout.size.height + h * 0.06f
    val px = (w - pillW) / 2f
    val py = if (centered) (h - pillH) / 2f else h * 0.90f - pillH - h * 0.04f
    drawRoundRect(bg, Offset(px, py), Size(pillW, pillH), CornerRadius(w * 0.08f, w * 0.08f))
    drawText(
        badgeLayout,
        topLeft = Offset(px + (pillW - badgeLayout.size.width) / 2f, py + (pillH - badgeLayout.size.height) / 2f),
    )
}

private fun DrawScope.drawAndroidEmblem(fg: Color, left: Float, top: Float, right: Float, bottom: Float) {
    val gw = right - left
    val gh = bottom - top
    val cx = (left + right) / 2f
    val headR = gw * 0.34f
    val headCy = top + gh * 0.42f
    drawArc(
        color = fg,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(cx - headR, headCy - headR),
        size = Size(headR * 2f, headR * 2f),
    )
    drawLine(fg, Offset(cx - headR * 0.55f, headCy - headR * 0.8f), Offset(cx - headR * 0.85f, top + gh * 0.04f), (gw * 0.07f).coerceAtLeast(1.2f), cap = StrokeCap.Round)
    drawLine(fg, Offset(cx + headR * 0.55f, headCy - headR * 0.8f), Offset(cx + headR * 0.85f, top + gh * 0.04f), (gw * 0.07f).coerceAtLeast(1.2f), cap = StrokeCap.Round)
    drawRoundRect(
        color = fg,
        topLeft = Offset(cx - headR, headCy + gh * 0.06f),
        size = Size(headR * 2f, gh * 0.42f),
        cornerRadius = CornerRadius(gw * 0.08f, gw * 0.08f),
    )
}

private fun DrawScope.drawStarEmblem(fg: Color, cx: Float, cy: Float, radius: Float) {
    val path = Path()
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) radius else radius * 0.45f
        val angle = (-90.0 + i * 36.0) * (Math.PI / 180.0)
        val x = cx + (r * kotlin.math.cos(angle)).toFloat()
        val y = cy + (r * kotlin.math.sin(angle)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, fg)
}

private fun DrawScope.drawLockEmblem(fg: Color, cx: Float, cy: Float, size: Float) {
    val bw = size
    val bh = size * 0.72f
    drawArc(
        color = fg,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - bw * 0.30f, cy - bh * 0.85f),
        size = Size(bw * 0.60f, bh * 0.75f),
        style = Stroke((size * 0.14f).coerceAtLeast(1.5f), cap = StrokeCap.Round),
    )
    drawRoundRect(
        color = fg,
        topLeft = Offset(cx - bw / 2f, cy - bh * 0.15f),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(size * 0.16f, size * 0.16f),
    )
}
