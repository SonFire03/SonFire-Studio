package fr.sonfire.studio

import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Only private, flat project directories; never follows links or resolves media URIs. */
internal class ProjectDeletion(private val root: File) {
    private val idPattern=Regex("[a-f0-9-]{36}")
    private fun children(directory: File): List<File> {
        require(!Files.isSymbolicLink(directory.toPath()) && directory.canonicalFile.parentFile==root.canonicalFile)
        val files=directory.listFiles()?.toList() ?: error("Cannot inspect private project")
        require(files.all { !Files.isSymbolicLink(it.toPath()) && it.isFile &&
            (it.name in setOf("project.json","project.json.bak","project.json.new") || it.name.matches(Regex("[a-f0-9-]{36}\\.png(?:\\.(?:new|bak))?"))) })
        return files
    }
    fun delete(id: String): Boolean {
        require(id.matches(idPattern))
        require(!Files.isSymbolicLink(root.toPath()))
        val project=File(root,id)
        require(!Files.isSymbolicLink(project.toPath()))
        if(!project.exists()) return true
        children(project) // Validate the complete directory before moving or removing anything.
        val pending=File(root,".deleting-$id-"+UUID.randomUUID())
        check(project.renameTo(pending))
        return purge(pending)
    }
    private fun purge(directory: File): Boolean = runCatching {
        val files=children(directory)
        var complete=true
        files.forEach {if(!it.delete()) complete=false}
        complete && directory.delete()
    }.getOrDefault(false)
    fun cleanupPending() {
        if(Files.isSymbolicLink(root.toPath())) return
        root.listFiles().orEmpty().filter {it.name.matches(Regex("\\.deleting-[a-f0-9-]{36}-[a-f0-9-]{36}"))}.forEach {purge(it)}
    }
}
