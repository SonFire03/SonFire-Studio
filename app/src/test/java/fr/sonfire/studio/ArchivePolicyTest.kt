package fr.sonfire.studio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class ArchivePolicyTest {
    @Test fun onlyCanonicalDocumentAndAssetNamesAreAllowed() {
        assertTrue(ArchivePolicy.entry("project.json"))
        assertTrue(ArchivePolicy.entry("assets/00000000-0000-0000-0000-000000000000.png"))
        listOf("../project.json","/project.json","assets/../project.json","assets\\project.png","project.json/", "assets/x.svg", "assets/x.png").forEach {assertFalse(ArchivePolicy.entry(it))}
    }
    @Test fun copiesRespectTheUncompressedLimit() {
        val output=ByteArrayOutputStream()
        assertEquals(3L,ArchivePolicy.copy(ByteArrayInputStream(byteArrayOf(1,2,3)),output,3))
        assertArrayEquals(byteArrayOf(1,2,3),output.toByteArray())
        assertThrows(IllegalArgumentException::class.java) {ArchivePolicy.copy(ByteArrayInputStream(ByteArray(4)),ByteArrayOutputStream(),3)}
    }
    @Test fun compressedInputBudgetCannotBeBypassedBySingleByteReads() {
        val input=LimitedInput(ByteArrayInputStream(byteArrayOf(1,2,3)),2)
        assertEquals(1,input.read());assertEquals(2,input.read())
        assertThrows(IllegalArgumentException::class.java) {input.read()}
    }
    @Test fun compressedInputBudgetAlsoCoversBufferedReads() {
        val input=LimitedInput(ByteArrayInputStream(ByteArray(10)),9)
        assertThrows(IllegalArgumentException::class.java) {input.read(ByteArray(10))}
    }
}
