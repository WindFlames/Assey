package io.savant.assey.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页状态里和任务卡片操作有关的那部分：重命名草稿的可用性、
 * 以及各个弹层之间的互斥关系。都是纯数据，不需要 Android。
 */
class HomeUiStateTest {

    @Test
    fun `没进重命名时不能确认`() {
        val state = HomeUiState()
        assertFalse(state.renaming)
        assertFalse(state.canConfirmRename)
    }

    @Test
    fun `名字为空或只有空白时不能确认`() {
        val blank = HomeUiState(renameTaskId = "t1", renameDraft = "   ")
        assertTrue(blank.renaming)
        assertFalse(blank.canConfirmRename)

        val named = blank.copy(renameDraft = "新的名字")
        assertTrue(named.canConfirmRename)
    }

    @Test
    fun `操作表与删除确认各自独立，互不覆盖`() {
        val actions = HomeUiState(actionTaskId = "t1")
        assertTrue(actions.renaming.not())
        assertTrue(actions.deleteTaskId == null)

        val deleting = actions.copy(actionTaskId = null, deleteTaskId = "t1")
        assertTrue(deleting.deleteTaskId == "t1")
        assertFalse(deleting.renaming)
    }

    @Test
    fun `链接为空时不能提交`() {
        assertFalse(HomeUiState().canSubmitUrl)
        assertTrue(HomeUiState(url = "https://arxiv.org/pdf/1.pdf").canSubmitUrl)
    }

    @Test
    fun `待上传列表只把能传的算进提交`() {
        val pdf = PendingFile("content://docs/1", "论文.pdf", 1024)
        val image = PendingFile("content://docs/2", "扫描.PNG", 2048)
        val bad = PendingFile("content://docs/3", "笔记.txt", 10, problem = "不支持的格式")
        val state = HomeUiState(pending = listOf(pdf, image, bad))

        assertEquals(listOf(pdf, image), state.readyPending)
        assertEquals(1, state.pendingProblemCount)
        assertTrue(state.canStartPending)
        assertTrue(image.isImage)
        assertFalse(pdf.isImage)
    }

    @Test
    fun `列表里没有可传的文件时不能开始`() {
        assertFalse(HomeUiState().canStartPending)

        val onlyBad = HomeUiState(pending = listOf(PendingFile("content://a", "a.txt", 1, "不支持")))
        assertFalse(onlyBad.canStartPending)
    }

    @Test
    fun `读取文件信息期间不能开始`() {
        val resolving = HomeUiState(
            pending = listOf(PendingFile("content://docs/1", "a.pdf", 1)),
            resolvingFiles = true
        )
        assertFalse(resolving.canStartPending)
    }

    @Test
    fun `同名同大小视为同一份文件`() {
        val first = PendingFile("content://docs/1", "论文.pdf", 1024)
        val again = PendingFile("content://docs/9", "论文.PDF", 1024)
        assertEquals(first.dedupeKey, again.dedupeKey)
    }
}
