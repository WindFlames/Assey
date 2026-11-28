package io.savant.assey.data.parser

import io.savant.assey.core.net.AppJson
import io.savant.assey.core.net.asTextOrNull
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MinerU 响应体的解析契约。
 *
 * 这里的用例都来自实际踩过的坑：官方文档写 `code: 0`，但有中转返回 `"0"`；
 * `file_urls` 既有字符串数组也有对象数组。类型声明错了会在运行时才炸，
 * 所以用测试把两种写法都钉住。
 */
class MineruModelsTest {

    @Test
    fun `numeric code is accepted`() {
        val response = AppJson.decodeFromString<MineruResponse<BatchData>>(
            """{"code":0,"msg":"ok","trace_id":"t","data":{"batch_id":"b-1"}}"""
        )

        assertEquals("0", response.codeText)
        assertTrue(response.isSuccess)
        assertEquals("b-1", response.data?.batchId)
    }

    @Test
    fun `string code is accepted too`() {
        val response = AppJson.decodeFromString<MineruResponse<BatchData>>(
            """{"code":"0","data":{"batch_id":"b-1"}}"""
        )

        assertEquals("0", response.codeText)
        assertTrue(response.isSuccess)
    }

    @Test
    fun `business error code is not success`() {
        val response = AppJson.decodeFromString<MineruResponse<BatchData>>(
            """{"code":-60009,"msg":"queue is full"}"""
        )

        assertFalse(response.isSuccess)
        assertEquals("-60009", response.codeText)
        assertNull(response.data)
    }

    @Test
    fun `missing code counts as success`() {
        val response = AppJson.decodeFromString<MineruResponse<BatchData>>(
            """{"data":{"batch_id":"b-2"}}"""
        )

        assertTrue(response.isSuccess)
    }

    @Test
    fun `file_urls accepts plain string array`() {
        val data = AppJson.decodeFromString<UploadBatchData>(
            """{"batch_id":"b","file_urls":["https://oss.example.com/a.pdf"]}"""
        )

        assertEquals("https://oss.example.com/a.pdf", data.fileUrls?.firstNotNullOfOrNull { it.urlOrNull() })
    }

    @Test
    fun `file_urls accepts object array`() {
        val data = AppJson.decodeFromString<UploadBatchData>(
            """{"batch_id":"b","file_urls":[{"file_url":"https://oss.example.com/b.pdf"}]}"""
        )

        assertEquals("https://oss.example.com/b.pdf", data.fileUrls?.firstNotNullOfOrNull { it.urlOrNull() })
    }

    @Test
    fun `error body exposes code and message`() {
        val body = AppJson.decodeFromString<MineruErrorBody>(
            """{"code":"A0202","msg":"token expired","trace_id":"x"}"""
        )

        assertEquals("A0202", body.code.asTextOrNull())
        assertEquals("token expired", body.msg)
    }
}
