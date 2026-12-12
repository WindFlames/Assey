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
import androidx.annotation.DrawableRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import io.savant.assey.R
import io.savant.assey.ui.AppViewModel
import io.savant.assey.ui.components.AsseySnackbarHost
import io.savant.assey.ui.components.OptionMenuField
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

/**
 * 首页入口：把 AppViewModel 里的 UiState 与跨页数据接到纯界面上。
 *
 * 首页的动作（导入、导航）都在 AppViewModel，所以这里不额外建 ViewModel；
 * 界面仍然只认一个 [HomeUiState] 和一个 `onIntent`。
 */
@Composable
fun HomeRoute(
    app: AppViewModel,
    snackbarHost: SnackbarHostState
) {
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
                        Row {
                            Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold)
                            Spacer(
                                Modifier
                                    .size(8.dp)
                                    .background(
                                        if (!settings.mineruToken.isNullOrEmpty()) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.error,
                                        CircleShape
                                    )
                            )
                        }
                        Text(
                            stringResource(R.string.home_subtitle),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        snackbarHost = { AsseySnackbarHost(snackbarHost) },
        // 导入入口从旧底栏胶囊挪进页面 Scaffold，各窗口尺寸下都摆在惯常位置
        floatingActionButton = {
            SmallFloatingActionButton(
                onClick = { onIntent(HomeIntent.OpenSheet) },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    painterResource(R.drawable.ic_add),
                    contentDescription = stringResource(R.string.import_title)
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.home_task_records), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    if (tasks.isNotEmpty()) {
                        Text(
                            stringResource(R.string.home_task_count, tasks.size),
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
            title = { Text(stringResource(R.string.action_rename)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.renameDraft,
                        onValueChange = { onIntent(HomeIntent.RenameDraftChanged(it)) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.field_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        stringResource(R.string.home_rename_hint),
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
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(HomeIntent.CancelRename) }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    state.deleteTaskId?.let { deleteId ->
        val target = tasks.firstOrNull { it.id == deleteId }
        AlertDialog(
            onDismissRequest = { onIntent(HomeIntent.DismissDelete) },
            title = { Text(stringResource(R.string.home_delete_task_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.home_delete_task_message,
                        target?.title ?: stringResource(R.string.task_default_title)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { onIntent(HomeIntent.ConfirmDelete) }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(HomeIntent.DismissDelete) }) { Text(stringResource(R.string.action_cancel)) }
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
                stringResource(task.status.labelRes) + " · " + formatTime(task.createdAt),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        ListItem(
            onClick = { onIntent(HomeIntent.StartRename) },
            leadingContent = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.home_rename_desc)) },
            content = { Text(stringResource(R.string.action_rename)) }
        )
        ListItem(
            onClick = { onIntent(HomeIntent.RequestDelete(task.id)) },
            leadingContent = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.home_delete_desc)) },
            colors = ListItemDefaults.colors(
                headlineColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error
            ),
            content = { Text(stringResource(R.string.home_delete_files)) }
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
            Text(stringResource(R.string.home_empty_title), fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.home_empty_desc),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                stringResource(R.string.import_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.import_desc),
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 两个来源并排：文档是主用法，用实心按钮；图片入口弱一级
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImportSourceButton(
                iconRes = R.drawable.ic_file_text,
                title = if (state.pending.isEmpty()) stringResource(R.string.import_pick_document)
                else stringResource(R.string.import_pick_more),
                subtitle = stringResource(R.string.import_pick_document_sub),
                filled = true,
                onClick = onPickDocument,
                modifier = Modifier.weight(1f)
            )
            ImportSourceButton(
                iconRes = R.drawable.ic_image,
                title = stringResource(R.string.import_pick_image),
                subtitle = stringResource(R.string.import_pick_image_sub),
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
                label = { Text(stringResource(R.string.import_url_label)) },
                placeholder = { Text("https://arxiv.org/pdf/2401.00001") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { onIntent(HomeIntent.SubmitUrl) },
                enabled = state.canSubmitUrl,
                modifier = Modifier.height(56.dp)
            ) { Text(stringResource(R.string.action_parse)) }
        }

        OptionsSection(state, onIntent)

        Text(
            buildString {
                append(
                    when {
                        settings.parserKind == ParserKind.LITE ->
                            stringResource(R.string.import_backend_lite)

                        settings.mineruToken.isNotBlank() ->
                            stringResource(R.string.import_backend_precise)

                        else -> stringResource(R.string.import_backend_no_token)
                    }
                )
                append(stringResource(R.string.import_backend_suffix))
            },
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImportSourceButton(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(20.dp))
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
            Text(stringResource(R.string.import_pending_count, state.pending.size), style = MaterialTheme.typography.titleSmall)
            if (state.pendingProblemCount > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.import_pending_problem, state.pendingProblemCount),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { onIntent(HomeIntent.ClearPending) },
                enabled = state.pending.isNotEmpty()
            ) { Text(stringResource(R.string.action_clear)) }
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
                            stringResource(R.string.import_reading),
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
                if (state.readyPending.isEmpty()) stringResource(R.string.import_start_disabled)
                else stringResource(R.string.import_start_count, state.readyPending.size)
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
            painterResource(if (file.isImage) R.drawable.ic_image else R.drawable.ic_file_text),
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
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.cd_remove_pending),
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
                    Text(stringResource(R.string.options_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        optionsSummary(state.options),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    painterResource(if (state.advancedOpen) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                    contentDescription = if (state.advancedOpen) stringResource(R.string.cd_collapse)
                    else stringResource(R.string.cd_expand)
                )
            }
        }

        AnimatedVisibility(visible = state.advancedOpen) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // optionDescription 是普通 lambda（非组合上下文），字符串先在组合期取好
                val modelDescriptions = mapOf(
                    MineruModel.VLM to stringResource(R.string.options_model_vlm),
                    MineruModel.PIPELINE to stringResource(R.string.options_model_pipeline),
                    MineruModel.HTML to stringResource(R.string.options_model_html)
                )
                OptionMenuField(
                    label = stringResource(R.string.options_model),
                    selected = state.options.model,
                    options = MineruModel.entries,
                    optionLabel = { it.label },
                    optionDescription = { modelDescriptions[it].orEmpty() },
                    onSelect = { onIntent(HomeIntent.ModelChanged(it)) }
                )
                OutlinedTextField(
                    value = state.options.pageRanges,
                    onValueChange = { onIntent(HomeIntent.PageRangesChanged(it)) },
                    label = { Text(stringResource(R.string.options_page_ranges)) },
                    placeholder = { Text(stringResource(R.string.options_page_ranges_hint)) },
                    singleLine = true,
                    supportingText = { Text(stringResource(R.string.options_page_ranges_support)) },
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(
                    title = stringResource(R.string.options_ocr),
                    description = stringResource(R.string.options_ocr_desc),
                    checked = state.options.isOcr,
                    onCheckedChange = { onIntent(HomeIntent.OcrChanged(it)) }
                )
                SwitchRow(
                    title = stringResource(R.string.options_formula),
                    description = stringResource(R.string.options_formula_desc),
                    checked = state.options.enableFormula,
                    onCheckedChange = { onIntent(HomeIntent.FormulaChanged(it)) }
                )
                SwitchRow(
                    title = stringResource(R.string.options_table),
                    description = stringResource(R.string.options_table_desc),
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
                    .background(
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.shapes.medium
                    )
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.action_delete),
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
                    append(task.backendName ?: stringResource(R.string.task_no_backend))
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
@Composable
private fun taskSubtitle(task: TaskRecord): String? = when {
    task.status == TaskStatus.FAILED -> task.errorMessage?.takeIf { it.isNotBlank() }

    // 「排队中」写在徽标里了，再印一遍是重复
    task.status == TaskStatus.QUEUED -> null

    task.isRunning -> task.stageLabel.takeIf { it.isNotBlank() }

    task.status == TaskStatus.DONE -> buildString {
        if (task.pagesTotal > 0) append(stringResource(R.string.task_pages, task.pagesTotal))
        if (task.translatedPath != null) {
            if (isNotEmpty()) append(" · ")
            append(stringResource(R.string.task_has_translation))
        }
    }.takeIf { it.isNotBlank() }

    else -> null
}

/** 导入面板收起时的选项一句话概括；文案走资源，跟随界面语言。 */
@Composable
private fun optionsSummary(options: ImportOptionsDraft): String = stringResource(
    R.string.options_summary_fmt,
    options.model.label,
    stringResource(if (options.enableFormula) R.string.state_on else R.string.state_off),
    stringResource(if (options.enableTable) R.string.state_on else R.string.state_off)
)

@Composable
fun StatusBadge(task: TaskRecord) {
    val color = statusColor(task.status)
    Text(
        text = stringResource(task.status.labelRes),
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

fun formatTime(time: Instant): String =
    DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault()).format(time.toJavaInstant())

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
