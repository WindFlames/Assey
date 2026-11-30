package io.savant.assey.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.data.files.FileIntake
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.Settings
import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus
import io.savant.assey.ui.AppViewModel
import io.savant.assey.ui.components.OptionMenuField
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 首页入口：把 AppViewModel 里的 UiState 与跨页数据接到纯界面上。
 *
 * 首页的动作（导入、导航）都在 AppViewModel，所以这里不额外建 ViewModel；
 * 界面仍然只认一个 [HomeUiState] 和一个 `onIntent`。
 */
@Composable
fun HomeRoute(app: AppViewModel, snackbarHost: SnackbarHostState) {
    val state by app.home.collectAsState()
    val tasks by app.tasks.collectAsState()
    val settings by app.settings.collectAsState()

    HomeScreen(
        state = state,
        tasks = tasks,
        settings = settings,
        onIntent = app::onHomeIntent,
        snackbarHost = snackbarHost
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    tasks: List<TaskRecord>,
    settings: Settings,
    onIntent: (HomeIntent) -> Unit,
    snackbarHost: SnackbarHostState
) {
    // 多选：一次挑好几份文档/图片，先落进待上传列表，由用户在列表里确认再开始
    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onIntent(HomeIntent.AddFiles(uris))
    }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onIntent(HomeIntent.AddFiles(uris))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Assey", fontWeight = FontWeight.Bold)
                        Text(
                            "文档 → Markdown → 中文",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onIntent(HomeIntent.OpenChat) }) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "对话")
                    }
                    IconButton(onClick = { onIntent(HomeIntent.OpenSettings) }) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            FloatingActionButton(onClick = { onIntent(HomeIntent.OpenSheet) }) {
                Icon(Icons.Default.Add, contentDescription = "导入文档")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { IntroCard(settings) }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("任务记录", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    if (tasks.isNotEmpty()) {
                        Text(
                            "${tasks.size} 个",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (tasks.isEmpty()) {
                item { EmptyTasksCard() }
            } else {
                items(tasks, key = { it.id }) { task ->
                    TaskRow(
                        task = task,
                        onClick = { onIntent(HomeIntent.OpenTask(task.id)) },
                        onLongClick = { onIntent(HomeIntent.ShowActions(task.id)) },
                        onSwipeDelete = { onIntent(HomeIntent.RequestDelete(task.id)) }
                    )
                }
            }
        }
    }

    if (state.sheetOpen) {
        ModalBottomSheet(onDismissRequest = { onIntent(HomeIntent.CloseSheet) }) {
            ImportSheet(
                state = state,
                settings = settings,
                onIntent = onIntent,
                // 先收起面板再拉起系统选择器，返回时不会看到半截面板
                onPickDocument = {
                    onIntent(HomeIntent.CloseSheet)
                    documentPicker.launch(FileIntake.DOCUMENT_MIME_TYPES)
                },
                onPickImage = {
                    onIntent(HomeIntent.CloseSheet)
                    imagePicker.launch(arrayOf("image/*"))
                }
            )
        }
    }

    // 长按卡片：重命名 / 删除
    state.actionTaskId?.let { actionId ->
        val target = tasks.firstOrNull { it.id == actionId }
        if (target == null) {
            // 任务可能在操作表打开期间被删掉了（比如另一处删完返回）
            LaunchedEffect(actionId) { onIntent(HomeIntent.DismissActions) }
        } else {
            ModalBottomSheet(onDismissRequest = { onIntent(HomeIntent.DismissActions) }) {
                TaskActionSheet(target, onIntent)
            }
        }
    }

    if (state.renaming) {
        AlertDialog(
            onDismissRequest = { onIntent(HomeIntent.CancelRename) },
            title = { Text("重命名") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.renameDraft,
                        onValueChange = { onIntent(HomeIntent.RenameDraftChanged(it)) },
                        singleLine = true,
                        label = { Text("名称") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "只改名字，不影响解析结果；已保存到「下载/Assey」的文件夹会一起改名。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onIntent(HomeIntent.ConfirmRename) },
                    enabled = state.canConfirmRename
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(HomeIntent.CancelRename) }) { Text("取消") }
            }
        )
    }

    state.deleteTaskId?.let { deleteId ->
        val target = tasks.firstOrNull { it.id == deleteId }
        AlertDialog(
            onDismissRequest = { onIntent(HomeIntent.DismissDelete) },
            title = { Text("删除这个任务？") },
            text = {
                Text(
                    "「${target?.title ?: "该任务"}」的 Markdown、图片，以及「下载/Assey」里的那一份都会删掉，无法恢复。"
                )
            },
            confirmButton = {
                TextButton(onClick = { onIntent(HomeIntent.ConfirmDelete) }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(HomeIntent.DismissDelete) }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun TaskActionSheet(task: TaskRecord, onIntent: (HomeIntent) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                task.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${task.status.label} · ${formatTime(task.createdAt)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        ListItem(
            onClick = { onIntent(HomeIntent.StartRename) },
            leadingContent = { Icon(Icons.Default.Edit, contentDescription = null) },
            supportingContent = { Text("已保存到下载目录的文件夹会一起改名") },
            content = { Text("重命名") }
        )
        ListItem(
            onClick = { onIntent(HomeIntent.RequestDelete(task.id)) },
            leadingContent = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
            supportingContent = { Text("Markdown、图片与下载目录里的副本一并删除") },
            colors = ListItemDefaults.colors(
                headlineColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error
            ),
            content = { Text("删除任务与文件") }
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun EmptyTasksCard() {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("还没有任务", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                "点右下角的 + 选择文档或图片，也可以粘贴远程链接开始解析",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun IntroCard(settings: Settings) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "解析、翻译、导出，一步到位",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "MinerU 解析公式/表格/插图，翻译走任意 OpenAI 兼容端点；" +
                    "代码、公式、图片路径与 URL 会被完整保留。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val hasToken = settings.mineruToken.isNotBlank()
                Spacer(
                    Modifier
                        .size(8.dp)
                        .background(
                            if (hasToken) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error,
                            CircleShape
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        hasToken -> "精准解析已就绪（带图片）"
                        settings.parserKind == ParserKind.LITE -> "轻量解析（无图片）"
                        else -> "未配置 Token，自动使用轻量解析（≤10MB，无图片）"
                    },
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ImportSheet(
    state: HomeUiState,
    settings: Settings,
    onIntent: (HomeIntent) -> Unit,
    onPickDocument: () -> Unit,
    onPickImage: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "导入文档",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "PDF、Word、PPT 与图片都可以多选；选完先在下面的列表里确认，再一起排队解析。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 两个来源并排：文档是主用法，用实心按钮；图片入口弱一级
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImportSourceButton(
                icon = Icons.Default.Description,
                title = if (state.pending.isEmpty()) "选择文档" else "继续添加",
                subtitle = "PDF / Word / PPT",
                filled = true,
                onClick = onPickDocument,
                modifier = Modifier.weight(1f)
            )
            ImportSourceButton(
                icon = Icons.Default.Image,
                title = "选择图片",
                subtitle = "扫描页 / 截图",
                filled = false,
                onClick = onPickImage,
                modifier = Modifier.weight(1f)
            )
        }

        PendingSection(state, onIntent)

        HorizontalDivider()

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = state.url,
                onValueChange = { onIntent(HomeIntent.UrlChanged(it)) },
                label = { Text("远程文档链接") },
                placeholder = { Text("https://arxiv.org/pdf/2401.00001") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onIntent(HomeIntent.SubmitUrl) },
                enabled = state.canSubmitUrl,
                modifier = Modifier.height(56.dp)
            ) { Text("解析") }
        }

        OptionsSection(state, onIntent)

        Text(
            buildString {
                append(
                    when {
                        settings.parserKind == ParserKind.LITE ->
                            "当前后端：轻量解析，免 Token，服务端限单文件 ≤10MB / ≤20 页，不返回图片"

                        settings.mineruToken.isNotBlank() ->
                            "当前后端：MinerU 精准解析，服务端限单文件 ≤200MB / ≤600 页，带图片"

                        else -> "未配置 Token，将自动使用轻量解析（≤10MB，无图片）"
                    }
                )
                append("。多个文件会按列表顺序逐个解析。")
            },
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImportSourceButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, fontSize = 13.sp, maxLines = 1)
                Text(subtitle, fontSize = 10.sp)
            }
        }
    }
    val buttonModifier = modifier.height(64.dp)
    if (filled) {
        Button(
            onClick = onClick,
            modifier = buttonModifier,
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) { content() }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = buttonModifier,
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) { content() }
    }
}

/**
 * 待上传列表：多选回来的文件先摆在这里，逐条可删，确认后再一起排队。
 *
 * 之所以不选完就直接开始：一次挑十几份时总有几个选错的，而前台服务一次只跑一个，
 * 排在后面的要等很久——先让用户看清楚「到底传什么、按什么顺序」，比事后去任务列表里删更省事。
 */
@Composable
private fun PendingSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    if (state.pending.isEmpty() && !state.resolvingFiles) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("待上传 ${state.pending.size}", style = MaterialTheme.typography.titleSmall)
            if (state.pendingProblemCount > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "${state.pendingProblemCount} 个有问题",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { onIntent(HomeIntent.ClearPending) },
                enabled = state.pending.isNotEmpty()
            ) { Text("清空") }
        }

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                state.pending.forEachIndexed { index, file ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                    PendingRow(file, onRemove = { onIntent(HomeIntent.RemovePending(file.uri)) })
                }
                if (state.resolvingFiles) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "正在读取文件信息…",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Button(
            onClick = { onIntent(HomeIntent.StartPending) },
            enabled = state.canStartPending,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (state.readyPending.isEmpty()) "没有可上传的文件"
                else "开始解析 ${state.readyPending.size} 个"
            )
        }
    }
}

@Composable
private fun PendingRow(file: PendingFile, onRemove: () -> Unit) {
    val tint = if (file.ready) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.error
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (file.isImage) Icons.Default.Image else Icons.Default.Description,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                file.name,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (file.ready) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                file.problem ?: FileIntake.formatSize(file.sizeBytes),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = tint
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Default.Close,
                contentDescription = "从列表移除",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun OptionsSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 整行都能点开，不用去瞄右边那个小按钮
        Surface(
            onClick = { onIntent(HomeIntent.ToggleAdvanced) },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("解析选项", style = MaterialTheme.typography.titleSmall)
                    Text(
                        state.options.summary,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (state.advancedOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (state.advancedOpen) "收起" else "展开"
                )
            }
        }

        AnimatedVisibility(visible = state.advancedOpen) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OptionMenuField(
                    label = "解析模型",
                    selected = state.options.model,
                    options = MineruModel.entries,
                    optionLabel = { it.label },
                    optionDescription = { model ->
                        when (model) {
                            MineruModel.VLM -> "多模态大模型，公式与版式还原更好（官方默认）"
                            MineruModel.PIPELINE -> "传统管线，兼容性最好，输出结构最稳定"
                            MineruModel.HTML -> "面向网页 / HTML 类文档"
                        }
                    },
                    onSelect = { onIntent(HomeIntent.ModelChanged(it)) }
                )
                OutlinedTextField(
                    value = state.options.pageRanges,
                    onValueChange = { onIntent(HomeIntent.PageRangesChanged(it)) },
                    label = { Text("页码范围（可选）") },
                    placeholder = { Text("1-10 或 2,4-6") },
                    singleLine = true,
                    supportingText = { Text("留空解析全文") },
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(
                    title = "OCR 识别",
                    description = "电子版论文通常不需要开启",
                    checked = state.options.isOcr,
                    onCheckedChange = { onIntent(HomeIntent.OcrChanged(it)) }
                )
                SwitchRow(
                    title = "公式识别",
                    description = "保留 LaTeX 公式",
                    checked = state.options.enableFormula,
                    onCheckedChange = { onIntent(HomeIntent.FormulaChanged(it)) }
                )
                SwitchRow(
                    title = "表格识别",
                    description = "保留 Markdown 表格",
                    checked = state.options.enableTable,
                    onCheckedChange = { onIntent(HomeIntent.TableChanged(it)) }
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(
                description,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 一条任务记录：左滑删除、长按弹操作表、点击进详情。
 *
 * 滑动本身不直接把卡片划走——删除要先进确认框，确认后数据没了，列表项自然消失；
 * 所以 onDismiss 里只发意图，随即把卡片弹回原位。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(
    task: TaskRecord,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeDelete: () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        // 滑到底只发意图，不把卡片留在划走状态：删除要先确认，确认后数据没了列表项自然消失
        onDismiss = {
            onSwipeDelete()
            scope.launch { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
        },
        backgroundContent = {
            Row(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.medium)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "删除",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    ) {
        TaskCard(task, onClick, onLongClick)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskCard(task: TaskRecord, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusBadge(task)
            }
            // 以前这里无条件印 displayStatus，完成态下和右边的「已完成」徽标一字不差，
            // 同一行信息写了两遍。现在只在有额外内容时出现：失败原因、当前阶段、页数与译文。
            taskSubtitle(task)?.let { subtitle ->
                Spacer(Modifier.height(6.dp))
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val fraction = task.progressFraction
            // 排队还没轮到：转圈的进度条会让人误以为在传，排队中只看徽标就够了
            if (task.isRunning && task.status != TaskStatus.QUEUED) {
                Spacer(Modifier.height(8.dp))
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildString {
                    append(formatTime(task.createdAt))
                    append(" · ")
                    append(task.backendName ?: "等待选择后端")
                    if (task.status == TaskStatus.DONE && task.sizeBytes > 0) {
                        append(" · ")
                        append(FileIntake.formatSize(task.sizeBytes))
                    }
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 卡片第二行：与状态徽标不重复、且确实有信息量时才有内容。 */
private fun taskSubtitle(task: TaskRecord): String? = when {
    task.status == TaskStatus.FAILED -> task.errorMessage?.takeIf { it.isNotBlank() }

    // 「排队中」写在徽标里了，再印一遍是重复
    task.status == TaskStatus.QUEUED -> null

    task.isRunning -> task.stageLabel.takeIf { it.isNotBlank() }

    task.status == TaskStatus.DONE -> buildString {
        if (task.pagesTotal > 0) append("${task.pagesTotal} 页")
        if (task.translatedPath != null) {
            if (isNotEmpty()) append(" · ")
            append("含中文译文")
        }
    }.takeIf { it.isNotBlank() }

    else -> null
}

@Composable
fun StatusBadge(task: TaskRecord) {
    val color = statusColor(task.status)
    Text(
        text = task.status.label,
        fontSize = 10.sp,
        color = color,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
fun statusColor(status: TaskStatus): Color = when (status) {
    TaskStatus.DONE -> MaterialTheme.colorScheme.primary
    TaskStatus.FAILED -> MaterialTheme.colorScheme.error
    TaskStatus.CANCELED -> MaterialTheme.colorScheme.outline
    else -> MaterialTheme.colorScheme.tertiary
}

fun formatTime(time: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(time))

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    HomeScreen(
        state = HomeUiState(),
        tasks = emptyList(),
        settings = Settings(),
        onIntent = {},
        snackbarHost = remember { SnackbarHostState() }
    )
}
