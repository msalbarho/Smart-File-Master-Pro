package com.smartfilemaster.pro.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.docs.CsvTableData
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily

@Composable
fun TextEditorActionBar(
    canUndo: Boolean,
    canRedo: Boolean,
    hasSelection: Boolean,
    isDirty: Boolean,
    isSaving: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onSelectAll: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onExitEdit: () -> Unit,
) {
    val appColors = LocalAppColors.current
    Surface(color = appColors.listSurface, contentColor = appColors.textPrimary) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconButton(
                onClick = onSave,
                enabled = isDirty && !isSaving,
                modifier = Modifier.testTag("doc_save_button"),
            ) {
                Icon(Icons.Rounded.Save, contentDescription = stringResource(R.string.action_save), tint = if (isDirty) appColors.activeAccent else appColors.textSecondary)
            }
            IconButton(
                onClick = onSaveAs,
                enabled = !isSaving,
                modifier = Modifier.testTag("doc_save_as_button"),
            ) {
                Icon(Icons.Rounded.SaveAs, contentDescription = stringResource(R.string.doc_action_save_as))
            }
            IconButton(
                onClick = onUndo,
                enabled = canUndo && !isSaving,
                modifier = Modifier.testTag("text_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.doc_action_undo))
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo && !isSaving,
                modifier = Modifier.testTag("text_redo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.doc_action_redo))
            }
            IconButton(
                onClick = onCut,
                enabled = hasSelection && !isSaving,
                modifier = Modifier.testTag("text_cut_button"),
            ) {
                Icon(Icons.Rounded.ContentCut, contentDescription = stringResource(R.string.doc_action_cut))
            }
            IconButton(
                onClick = onCopy,
                enabled = hasSelection,
                modifier = Modifier.testTag("text_copy_sel_button"),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.doc_action_copy))
            }
            IconButton(
                onClick = onPaste,
                enabled = !isSaving,
                modifier = Modifier.testTag("text_paste_button"),
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.doc_action_paste))
            }
            IconButton(
                onClick = onSelectAll,
                modifier = Modifier.testTag("text_select_all_button"),
            ) {
                Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.doc_action_select_all))
            }
            TextButton(
                onClick = onExitEdit,
                modifier = Modifier.testTag("doc_exit_edit_button"),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.doc_action_exit_edit), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
            }
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
}

@Composable
fun TextReplaceRow(
    replaceQuery: String,
    onReplaceQueryChange: (String) -> Unit,
    hasMatch: Boolean,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
) {
    val appColors = LocalAppColors.current
    Surface(color = appColors.listSurface, contentColor = appColors.textPrimary) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(appColors.background)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (replaceQuery.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ui_replace_with),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.5.sp,
                        color = appColors.textSecondary,
                    )
                }
                BasicTextField(
                    value = replaceQuery,
                    onValueChange = onReplaceQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = appColors.textPrimary, fontFamily = RobotoFontFamily, fontSize = 13.sp, textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(appColors.activeAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("text_replace_input"),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            TextButton(
                onClick = onReplaceOne,
                enabled = hasMatch,
                modifier = Modifier.testTag("text_replace_one_button"),
            ) {
                Text(stringResource(R.string.doc_action_replace), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
            }
            TextButton(
                onClick = onReplaceAll,
                enabled = hasMatch,
                modifier = Modifier.testTag("text_replace_all_button"),
            ) {
                Text(stringResource(R.string.doc_action_replace_all), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
            }
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
}

@Composable
fun CsvReadOnlyTableView(
    table: CsvTableData,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val horizontalScroll = rememberScrollState()
    if (table.rows.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.ui_empty_table), fontFamily = NotoSansArabicFontFamily, color = appColors.textSecondary)
        }
        return
    }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .horizontalScroll(horizontalScroll)
            .padding(8.dp)
            .testTag("csv_table_view"),
    ) {
        itemsIndexed(table.rows) { rowIndex, row ->
            Row(
                modifier = Modifier.background(
                    if (rowIndex == 0) appColors.selectionBg.copy(alpha = 0.6f)
                    else if (rowIndex % 2 == 1) appColors.background.copy(alpha = 0.35f)
                    else appColors.listSurface,
                ),
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .border(0.5.dp, appColors.divider)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = (rowIndex + 1).toString(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = (fontSizeSp - 2f).coerceAtLeast(10f).sp,
                        color = appColors.textSecondary,
                    )
                }
                for (c in 0 until table.maxColumns) {
                    val value = row.getOrElse(c) { "" }
                    Box(
                        modifier = Modifier
                            .width(128.dp)
                            .border(0.5.dp, appColors.divider)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = value.ifEmpty { " " },
                            fontFamily = RobotoFontFamily,
                            fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = fontSizeSp.sp,
                            color = appColors.textPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                    }
                }
            }
        }
    }
}
