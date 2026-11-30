package io.savant.assey.ui.home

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
}
