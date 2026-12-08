package com.retrogames

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreArchivePolicyTest {
    @Test
    fun acceptsNormalArchiveWithoutExtracting() {
        val result = CoreArchivePolicy.inspect(zip("arm64-v8a/libcore.so" to byteArrayOf(1, 2, 3)))
        assertTrue(result is CoreArchiveInspection.Accepted)
        assertEquals(3L, (result as CoreArchiveInspection.Accepted).expandedBytes)
    }

    @Test
    fun rejectsPathTraversal() {
        val result = CoreArchivePolicy.inspect(zip("../outside.so" to byteArrayOf(1)))
        assertTrue(result is CoreArchiveInspection.Rejected)
    }

    @Test
    fun rejectsAbsoluteAndWindowsPaths() {
        assertTrue(CoreArchivePolicy.inspect(zip("/tmp/core.so" to byteArrayOf(1))) is CoreArchiveInspection.Rejected)
        assertTrue(CoreArchivePolicy.inspect(zip("folder\\\\core.so" to byteArrayOf(1))) is CoreArchiveInspection.Rejected)
    }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { output ->
            files.forEach { (name, content) ->
                output.putNextEntry(ZipEntry(name))
                output.write(content)
                output.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
