package fr.sonfire.studio

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import java.io.InputStream
import java.io.OutputStream
import java.io.File
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/** A project archive contains only its current document and referenced normalized images. */
internal class ProjectArchive(private val store: ProjectStore) {
    fun write(project: Project,output: OutputStream) {
        val assets=project.layers.filter {it.kind==LayerKind.IMAGE}.map {requireNotNull(it.asset)}.toSet()
        val json=ProjectJson.encode(project).toByteArray(Charsets.UTF_8)
        require(json.size.toLong()<=ArchivePolicy.JSON_LIMIT)
        require(assets.all {store.asset(project,it).isFile && store.asset(project,it).length()<=ArchivePolicy.ASSET_LIMIT})
        require(assets.sumOf {store.asset(project,it).length()}+json.size<=ArchivePolicy.TOTAL_LIMIT)
        ZipOutputStream(output).use {zip ->
            zip.putNextEntry(ZipEntry("project.json"));zip.write(json);zip.closeEntry()
            for(name in assets.sorted()) {
                zip.putNextEntry(ZipEntry("assets/$name"))
                store.asset(project,name).inputStream().use {ArchivePolicy.copy(it,zip,ArchivePolicy.ASSET_LIMIT)}
                zip.closeEntry()
            }
        }
    }
    fun read(input: InputStream): Project {
        val stage=store.importStage()
        try {
            val names=mutableSetOf<String>();var total=0L
            ZipInputStream(LimitedInput(input,ArchivePolicy.ARCHIVE_LIMIT)).use {zip ->
                while(true) {
                    val entry=zip.nextEntry ?: break
                    require(!entry.isDirectory && ArchivePolicy.entry(entry.name) && names.add(entry.name) && names.size<=13)
                    val limit=if(entry.name=="project.json") ArchivePolicy.JSON_LIMIT else ArchivePolicy.ASSET_LIMIT
                    val file=File(stage,entry.name.removePrefix("assets/"))
                    file.outputStream().use {total+=ArchivePolicy.copy(zip,it,minOf(limit,ArchivePolicy.TOTAL_LIMIT-total))}
                    zip.closeEntry()
                }
            }
            require("project.json" in names)
            val project=ProjectJson.decode(File(stage,"project.json").readText(Charsets.UTF_8))
            val assets=project.layers.filter {it.kind==LayerKind.IMAGE}.map {requireNotNull(it.asset)}.toSet()
            require(names==assets.map {"assets/$it"}.toSet()+"project.json")
            // Fully decode one image at a time before publishing a project: valid bounds alone
            // would miss a truncated PNG body. Imported sources never overwrite existing projects.
            for(asset in assets) {
                val file=File(stage,asset)
                val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.path,bounds)
                require(bounds.outMimeType=="image/png" && bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
                val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) {decoder,_,_->decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE}
                bitmap.recycle()
            }
            return store.commitImport(stage,project)
        } finally {if(stage.exists()) stage.deleteRecursively()}
    }
}
