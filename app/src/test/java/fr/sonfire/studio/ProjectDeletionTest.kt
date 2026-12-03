package fr.sonfire.studio

import java.io.File
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ProjectDeletionTest {
    private fun fixture(block: (File)->Unit) {
        val root=Files.createTempDirectory("sonfire-deletion-").toFile()
        try {block(root)} finally {root.deleteRecursively()}
    }
    private fun project(root: File): File=File(root,UUID.randomUUID().toString()).apply {
        mkdir();File(this,"project.json").writeText("fixture")
        File(this,UUID.randomUUID().toString()+".png").writeBytes(byteArrayOf(1,2,3))
    }
    @Test fun removesOnlySelectedPrivateProject()=fixture {base->
        val root=File(base,"projects").apply {mkdir()};val selected=project(root);val other=project(root)
        File(selected,UUID.randomUUID().toString()+".png.new").writeText("interrupted import fixture")
        val original=File(base,"original-photo.jpg").apply {writeText("original")}
        val export=File(base,"export.png").apply {writeText("export")}
        assertTrue(ProjectDeletion(root).delete(selected.name))
        assertFalse(selected.exists());assertTrue(other.exists());assertEquals("original",original.readText());assertEquals("export",export.readText())
    }
    @Test fun rejectsTraversalAndUnknownChildrenBeforeAnyMutation()=fixture {root->
        val selected=project(root);val extra=File(selected,"unexpected").apply {mkdir()}
        assertThrows(IllegalArgumentException::class.java) {ProjectDeletion(root).delete("../other")}
        assertThrows(IllegalArgumentException::class.java) {ProjectDeletion(root).delete(selected.name)}
        assertTrue(extra.exists());assertTrue(File(selected,"project.json").exists())
    }
    @Test fun doesNotFollowProjectSymlink()=fixture {base->
        val root=File(base,"projects").apply {mkdir()};val outside=File(base,"outside").apply {mkdir()}
        val source=File(outside,"project.json").apply {writeText("preserve")}
        val id=UUID.randomUUID().toString();Files.createSymbolicLink(File(root,id).toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java) {ProjectDeletion(root).delete(id)}
        assertEquals("preserve",source.readText());Files.delete(File(root,id).toPath())
    }
    @Test fun assetSymlinkBlocksWholeDeletion()=fixture {base->
        val root=File(base,"projects").apply {mkdir()};val selected=project(root)
        val outside=File(base,"outside.png").apply {writeText("preserve")}
        val link=File(selected,UUID.randomUUID().toString()+".png");Files.createSymbolicLink(link.toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java) {ProjectDeletion(root).delete(selected.name)}
        assertTrue(File(selected,"project.json").exists());assertEquals("preserve",outside.readText());Files.delete(link.toPath())
    }
    @Test fun pendingCleanupLeavesLiveProjectsUntouched()=fixture {root->
        val live=project(root);val pending=File(root,".deleting-"+UUID.randomUUID()+"-"+UUID.randomUUID()).apply {mkdir();File(this,"project.json").writeText("fixture")}
        ProjectDeletion(root).cleanupPending()
        assertFalse(pending.exists());assertTrue(File(live,"project.json").exists())
    }
    @Test fun repeatedDeletionOfMissingIdIsSafe()=fixture {root->
        val id=UUID.randomUUID().toString();assertTrue(ProjectDeletion(root).delete(id));assertTrue(ProjectDeletion(root).delete(id))
    }
}
