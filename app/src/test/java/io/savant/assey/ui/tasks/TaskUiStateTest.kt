package io.savant.assey.ui.tasks

import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus
import io.savant.assey.ui.PublicationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 任务页的派生量：tab、译文与要渲染的文件，都不该在界面里重复判断。 */
class TaskUiStateTest {

    private val done = TaskRecord(
        id = "t1",
        title = "论文",
        status = TaskStatus.DONE,
        markdownPath = "/tmp/full.md",
        translatedPath = "/tmp/translated.md"
    )

    @Test
    fun `没有任务时界面显示不存在`() {
        val state = TaskUiState()

        assertFalse(state.exists)
        assertNull(state.task)
        assertNull(state.markdownPath)
    }

    @Test
    fun `有译文且停在第二个 tab 时导出译文`() {
        val state = TaskUiState(task = done, tab = 1)

        assertTrue(state.hasTranslation)
        assertTrue(state.translated)
        assertEquals("/tmp/translated.md", state.markdownPath)
    }

    @Test
    fun `没有译文时即使 tab 是 1 也只认原文`() {
        val untranslated = done.copy(translatedPath = null)
        val state = TaskUiState(task = untranslated, tab = 1)

        assertFalse(state.hasTranslation)
        assertFalse(state.translated)
        assertEquals("/tmp/full.md", state.markdownPath)
    }

    @Test
    fun `发布状态直接透传给界面`() {
        val state = TaskUiState(task = done, publication = PublicationState.MISSING)

        assertEquals(PublicationState.MISSING, state.publication)
    }
}
