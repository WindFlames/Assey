package io.savant.assey.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ResultPrunerTest {

    private fun tempDir(): File =
        Files.createTempDirectory("result-pruner").toFile().apply { mkdirs() }

    @Test
    fun `keeps markdown and images, drops mineru intermediates`() {
        val root = tempDir()
        File(root, "full.md").writeText("# hi")
        File(root, "paper_content_list.json").writeText("[]")
        File(root, "paper_middle.json").writeText("{}")
        File(root, "paper_layout.pdf").writeBytes(ByteArray(8))
        File(root, "images").mkdirs()
        File(root, "images/0.jpg").writeBytes(ByteArray(8))
        File(root, "images/1.png").writeBytes(ByteArray(8))

        val removed = ResultPruner.prune(root)

        assertEquals(3, removed)
        assertTrue(File(root, "full.md").isFile)
        assertTrue(File(root, "images/0.jpg").isFile)
        assertTrue(File(root, "images/1.png").isFile)
        assertFalse(File(root, "paper_content_list.json").exists())
        assertFalse(File(root, "paper_layout.pdf").exists())
    }

    @Test
    fun `removes empty directories but keeps ones with content`() {
        val root = tempDir()
        File(root, "full.md").writeText("# hi")
        File(root, "images").mkdirs()
        File(root, "images/0.jpg").writeBytes(ByteArray(4))
        File(root, "empty/nested").mkdirs()

        ResultPruner.prune(root)

        assertTrue(File(root, "images").isDirectory)
        assertFalse(File(root, "empty").exists())
    }

    @Test
    fun `prune is a no-op on missing directory`() {
        assertEquals(0, ResultPruner.prune(File(tempDir(), "missing")))
    }
}
