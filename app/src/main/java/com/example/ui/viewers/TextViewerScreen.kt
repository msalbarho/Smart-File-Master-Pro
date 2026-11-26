package com.example.ui.viewers

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.RobotoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun TextViewerScreen(
    filePath: String,
    onSaved: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val appColors = LocalAppColors.current
    val file = remember(filePath) { File(filePath) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var content by remember { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }

    LaunchedEffect(filePath) {
        content = withContext(Dispatchers.IO) {
            runCatching {
                if (file.length() > 512_000L) {
                    file.inputStream().bufferedReader().use { reader ->
                        val buf = CharArray(100_000)
                        val read = reader.read(buf)
                        if (read > 0) String(buf, 0, read) else ""
                    }
                } else {
                    file.readText()
                }
            }.getOrElse { "تعذر قراءة الملف: ${it.message}" }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = appColors.background,
        topBar = {
            Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(54.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("text_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Text(
                        text = file.name,
                        fontFamily = RobotoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isEditing) {
                        IconButton(onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { file.writeText(content) }.isSuccess
                                }
                                if (ok) {
                                    isEditing = false
                                    onSaved()
                                    snackbarHostState.showSnackbar("تم حفظ الملف")
                                } else {
                                    snackbarHostState.showSnackbar("تعذر حفظ التعديلات")
                                }
                            }
                        }) {
                            Icon(Icons.Rounded.Save, contentDescription = stringResource(R.string.action_save))
                        }
                    } else if (file.canWrite()) {
                        IconButton(onClick = { isEditing = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "تعديل")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .background(appColors.listSurface)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
        ) {
            if (isEditing) {
                BasicTextField(
                    value = content,
                    onValueChange = { content = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = appColors.textPrimary,
                    ),
                    cursorBrush = SolidColor(appColors.activeAccent),
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = content.ifEmpty { "(ملف فارغ)" },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = appColors.textPrimary,
                )
            }
        }
    }
}
