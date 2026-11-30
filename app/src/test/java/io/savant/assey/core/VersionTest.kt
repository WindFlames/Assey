package io.savant.assey.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本比较是「要不要弹更新提示」的唯一判据，出错就是天天弹或者永远不弹，
 * 所以边界都在这里钉住。
 */
class VersionTest {

    @Test
    fun `去掉 v 前缀后照常比较`() {
        assertTrue(isNewerVersion("v2.1.0", "2.0.0"))
        assertTrue(isNewerVersion("2.1.0", "v2.0.0"))
    }

    @Test
    fun `段数不同时短的补零`() {
        assertEquals(0, compareVersions("1.0", "1.0.0"))
        assertTrue(isNewerVersion("1.0.1", "1.0"))
        assertFalse(isNewerVersion("1.0", "1.0.0"))
    }

    @Test
    fun `按数字比较而不是字典序`() {
        assertTrue(isNewerVersion("1.10.0", "1.9.9"))
        assertFalse(isNewerVersion("2.0.0", "10.0.0"))
    }

    @Test
    fun `预发布后缀不影响主版本`() {
        assertEquals(0, compareVersions("1.3.0-rc1", "1.3.0"))
        assertFalse(isNewerVersion("1.3.0-beta", "1.3.0"))
    }

    @Test
    fun `畸形输入当成零版本`() {
        assertEquals(0, compareVersions("abc", ""))
        assertTrue(isNewerVersion("0.0.1", "abc"))
    }

    @Test
    fun `同版本不提示更新`() {
        assertFalse(isNewerVersion("2.0.0", "2.0.0"))
        assertFalse(isNewerVersion("v2.0", "2.0.0"))
    }
}
