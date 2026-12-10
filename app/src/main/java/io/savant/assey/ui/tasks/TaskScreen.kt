package io.savant.assey.ui.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.savant.assey.data.files.FileIntake
import io.savant.assey.R
import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus
import io.savant.assey.domain.TranslateStatus
import io.savant.assey.ui.AppViewModel
import io.savant.assey.ui.PublicationState
import io.savant.assey.ui.components.MarkdownDocument
import io.savant.assey.ui.components.PillSwitch
import io.savant.assey.ui.components.PillSwitchOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 任务页入口：绑定任务（[TaskIntent.Enter]）后把状态交给纯界面渲染。
 *
 * 「进入即校验结果是否还在下载目录」原本是界面里的 LaunchedEffect，现在跟着
 * [TaskIntent.Enter] 一起进 ViewModel，界面不再自己发查询。
 */
@Composable
fun TaskRoute(taskId: String, app: AppViewModel, snackbarHost: SnackbarHostState) {
    LaunchedEffect(taskId) { app.onTaskIntent(TaskIntent.Enter(taskId)) }
    val state by app.task.collectAsState()

    TaskScreen(
        state = state,
        onIntent = app::onTaskIntent,
        snackbarHost = snackbarHost
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskScreen(
    state: TaskUiState,
    onIntent: (TaskIntent) -> Unit,
    snackbarHost: SnackbarHostState
) {
    val task = state.task

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        task?.title ?: stringResource(R.string.task_fallback),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 16.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onIntent(TaskIntent.Back) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                actions = {
                    if (task != null) {
                        IconButton(onClick = { onIntent(TaskIntent.RequestDelete) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.cd_delete_task))
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        if (task == null) {
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.task_missing))
            }
            return@Scaffold
        }

        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when (task.status) {
                TaskStatus.DONE -> DoneContent(state, task, onIntent)
                TaskStatus.FAILED -> FailedContent(task, onIntent)
                TaskStatus.CANCELED -> CanceledContent(task, onIntent)
                else -> RunningContent(task, onIntent)
            }
        }
    }

    if (state.confirmDelete && task != null) {
        DeleteComfirmAlert()
        AlertDialog(
            onDismissRequest = { onIntent(TaskIntent.DismissDelete) },
            title = { Text(stringResource(R.string.task_delete_title)) },
            text = { Text(stringResource(R.string.task_delete_message)) },
            confirmButton = {
                TextButton(onClick = { onIntent(TaskIntent.Delete) }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(TaskIntent.DismissDelete) }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
fun DeleteComfirmAlert(modifier: Modifier = Modifier) {
    AlertDialog(
        onDismissRequest = {  },
        title = { Text(stringResource(R.string.task_delete_title)) },
        text = { Text(stringResource(R.string.task_delete_message)) },
        confirmButton = {
            TextButton(onClick = {}) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Preview
@Composable
private fun DeleteComfirmAlertPreview() {
    DeleteComfirmAlert()
}
@Composable
private fun RunningContent(task: TaskRecord, onIntent: (TaskIntent) -> Unit) {
    val fraction = task.progressFraction
    val queued = task.status == TaskStatus.QUEUED
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        task.displayStatus,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (fraction != null) {
                        Text(
                            stringResource(R.string.task_percent, (fraction * 100).toInt()),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                // 排队中还没有任何进度可言，别画一条转圈的进度条假装在干活
                if (!queued) {
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                Text(
                    if (queued) stringResource(R.string.task_queued_hint)
                    else task.stageLabel.ifBlank { stringResource(R.string.task_processing) },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (task.pagesTotal > 0) {
                    Text(
                        stringResource(R.string.task_progress_pages, task.pagesDone, task.pagesTotal),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (task.bytesTotal > 0 &&
                    (task.status == TaskStatus.UPLOADING ||
                        task.status == TaskStatus.COPYING ||
                        task.status == TaskStatus.DOWNLOADING)
                ) {
                    Text(
                        "${FileIntake.formatSize(task.bytesDone)} / ${FileIntake.formatSize(task.bytesTotal)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                task.warning?.let {
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                task.backendName?.let {
                    Text(
                        stringResource(R.string.task_backend, it),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { onIntent(TaskIntent.CancelTask) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Text(stringResource(R.string.action_cancel_task))
                }
            }
        }
        Text(
            stringResource(R.string.task_background_hint),
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FailedContent(task: TaskRecord, onIntent: (TaskIntent) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.task_failed),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    task.errorMessage ?: stringResource(R.string.task_unknown_error),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onIntent(TaskIntent.Retry) }) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_retry_parse))
            }
            TextButton(onClick = { onIntent(TaskIntent.Delete) }) { Text(stringResource(R.string.cd_delete_task)) }
        }
        if (task.errorKind == "AUTH") {
            TextButton(onClick = { onIntent(TaskIntent.OpenSettings) }) { Text(stringResource(R.string.action_check_token)) }
        }
    }
}

@Composable
private fun CanceledContent(task: TaskRecord, onIntent: (TaskIntent) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.task_canceled), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onIntent(TaskIntent.Retry) }) { Text(stringResource(R.string.action_retry_parse)) }
            TextButton(onClick = { onIntent(TaskIntent.Delete) }) { Text(stringResource(R.string.cd_delete_task)) }
        }
    }
}

@Composable
private fun ColumnScope.DoneContent(
    state: TaskUiState,
    task: TaskRecord,
    onIntent: (TaskIntent) -> Unit
) {
    if (task.translateStatus == TranslateStatus.FAILED) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.task_translate_failed),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    task.errorMessage ?: stringResource(R.string.task_translate_retry_hint),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                TextButton(onClick = { onIntent(TaskIntent.Retranslate) }) {
                    Text(stringResource(R.string.action_retry_translate))
                }
            }
        }
    }

    if (state.hasTranslation) {
        // 胶囊开关比 Tab 轻，也不占满整行；居中放着，一眼能看出这是「切哪一份」的开关
        PillSwitch(
            options = contentSwitchOptions(),
            selectedIndex = state.tab,
            onSelect = { onIntent(TaskIntent.SelectTab(it)) },
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 6.dp, bottom = 4.dp)
        )
    }

    if (state.publication == PublicationState.MISSING) {
        MissingPublishedCard(task, onIntent)
    }

    ActionRow(translated = state.translated, onIntent = onIntent)

    val published = task.publishedPath
    if (published != null) {
        Text(
            stringResource(R.string.task_saved_to, publishedLabel(published)),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
        )
    } else {
        // 老任务或发布失败时给一个入口：不必重新解析也能补一份出去
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.task_not_saved),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { onIntent(TaskIntent.Republish) }) {
                Text(stringResource(R.string.action_save_copy), fontSize = 11.sp)
            }
        }
    }

    // Markdown 内容只是当前文件的本地缓存，跟着路径走：路径没变就不重读，切 tab 才重新读
    val path = state.markdownPath
    val markdown by produceState<String?>(initialValue = null, path) {
        value = path?.let { p ->
            withContext(Dispatchers.IO) { runCatching { File(p).readText() }.getOrNull() }
        }
    }

    when {
        path == null -> Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.task_content_missing)) }

        markdown == null -> Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }

        else -> MarkdownDocument(
            markdown = markdown.orEmpty(),
            assetsDir = task.assetsPath?.let(::File),
            // 正文贴着屏幕边缘读起来很挤，左右各留一栏；滚动容器在内部，边距不会随滚动消失
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun MissingPublishedCard(task: TaskRecord, onIntent: (TaskIntent) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                stringResource(R.string.task_result_missing_title),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                stringResource(
                    R.string.task_result_missing_message,
                    publishedLabel(task.publishedPath)
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            TextButton(onClick = { onIntent(TaskIntent.Republish) }) {
                Text(stringResource(R.string.action_resave))
            }
        }
    }
}

/** `Download/Assey/论文/` → `下载/Assey/论文`，跟系统文件管理器的叫法对齐。 */
@Composable
private fun publishedLabel(path: String?): String =
    stringResource(R.string.download_prefix) + path.orEmpty().removePrefix("Download/").trimEnd('/')

/**
 * 任务页顶部的译文切换。改成组合函数按需取字符串资源：图标仍是常量，
 * 但文案来自资源，留在文件级 val 里会拿不到 LocalContext。
 */
@Composable
private fun contentSwitchOptions() = listOf(
    PillSwitchOption(stringResource(R.string.tab_original), Icons.AutoMirrored.Outlined.Article),
    PillSwitchOption(stringResource(R.string.tab_translated), Icons.Outlined.Translate)
)

@Composable
private fun ActionRow(translated: Boolean, onIntent: (TaskIntent) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { onIntent(TaskIntent.ExportMarkdown) }) {
            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                if (translated) stringResource(R.string.action_export_md_translated)
                else stringResource(R.string.action_export_md), fontSize = 12.sp
            )
        }
        TextButton(onClick = { onIntent(TaskIntent.ExportZip) }) {
            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_export_zip), fontSize = 12.sp)
        }
        TextButton(onClick = { onIntent(TaskIntent.ShareMarkdown) }) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_share), fontSize = 12.sp)
        }
        TextButton(onClick = { onIntent(TaskIntent.Retranslate) }) {
            Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_retranslate), fontSize = 12.sp)
        }
    }
}
