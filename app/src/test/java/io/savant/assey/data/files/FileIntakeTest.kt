package io.savant.assey.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导入格式判定是「要不要把文件传上去」的第一道闸：
 * 判错就会把不支持的格式送到 MinerU，换回一句 -60002；
 * 或者反过来把 docx 拦在门外。
 */
class FileIntakeTest {

    @Test
    fun `extensionOf 取最后一段后缀并转小写`() {
        assertEquals(".docx", FileIntake.extensionOf("报告.DOCX"))
        assertEquals(".pdf", FileIntake.extensionOf("papers/a.b.pdf"))
        assertEquals("", FileIntake.extensionOf("Unnamed"))
        assertEquals("", FileIntake.extensionOf(".gitignore"))
        assertEquals("", FileIntake.extensionOf("trailing."))
        assertEquals("", FileIntake.extensionOf(null))
    }

    @Test
    fun `Word 与 PPT 都在支持范围内`() {
        assertTrue(FileIntake.isSupported("a.docx"))
        assertTrue(FileIntake.isSupported("a.doc"))
        assertTrue(FileIntake.isSupported("a.pptx"))
        assertTrue(FileIntake.isSupported("a.ppt"))
        assertTrue(FileIntake.isSupported("a.pdf"))
        assertTrue(FileIntake.isSupported("a.PNG"))
    }

    @Test
    fun `不支持的格式被拦下`() {
        assertFalse(FileIntake.isSupported("a.txt"))
        assertFalse(FileIntake.isSupported("a.xlsx"))
        assertFalse(FileIntake.isSupported("a.heic"))
        assertFalse(FileIntake.isSupported(null))
    }

    @Test
    fun `没有后缀时退回 MIME 判断`() {
        assertTrue(FileIntake.isSupported("Unnamed", "application/msword"))
        assertTrue(
            FileIntake.isSupported(
                "Unnamed",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            )
        )
        assertTrue(FileIntake.isSupported("Unnamed", "image/jpeg"))
        assertFalse(FileIntake.isSupported("Unnamed", "text/plain"))
    }

    @Test
    fun `老格式必须走精准解析`() {
        assertTrue(FileIntake.requiresPrecision("a.doc"))
        assertTrue(FileIntake.requiresPrecision("a.PPT"))
        assertFalse(FileIntake.requiresPrecision("a.docx"))
        assertFalse(FileIntake.requiresPrecision("a.pdf"))
    }
}
