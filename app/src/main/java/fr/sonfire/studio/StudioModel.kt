package fr.sonfire.studio

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal data class StudioState(val project: Project? = null, val selected: String? = null, val preview: Bitmap? = null,
    val original: Bitmap? = null, val busy: Boolean = true, val rendering: Boolean = false, val saved: Boolean = true,
    val canUndo: Boolean = false, val canRedo: Boolean = false, val message: Int? = null,
    val projects: List<Project>? = null, val exported: Uri? = null, val archiveExported: Uri? = null) {
    val layer get() = project?.layers?.find { it.id == selected }
}
internal class StudioModel(application: Application): AndroidViewModel(application) {
    private val store=ProjectStore(application)
    private val renderer=PhotoRenderer(store)
    private val history=History()
    private val mutable=MutableStateFlow(StudioState())
    val state=mutable.asStateFlow()
    private var previewJob: Job?=null
    private var saveJob: Job?=null
    private var gesture: Project?=null
    private var previewLimit=1024
    private val renderMutex=Mutex()
    init {
        viewModelScope.launch {
            val projects=withContext(Dispatchers.IO) { store.list() }
            val project=projects.firstOrNull()
            mutable.value=mutable.value.copy(project=project,selected=project?.layers?.lastOrNull()?.id,busy=false)
            refreshPreview()
        }
    }
    fun previewZoom(zoom: Float) {
        val limit=if(zoom>1.05f) 2048 else 1024
        if(limit!=previewLimit) {previewLimit=limit;refreshPreview()}
    }
    private fun refreshPreview() {
        previewJob?.cancel()
        val project=mutable.value.project ?: return
        val limit=previewLimit
        mutable.value=mutable.value.copy(rendering=true)
        previewJob=viewModelScope.launch {
            try {
                delay(45)
                val (image,original)=withContext(Dispatchers.IO) { renderMutex.withLock {renderer.render(project,limit) to renderer.render(project.original(),limit)} }
                ensureActive()
                mutable.value=mutable.value.copy(preview=image,original=original,rendering=false)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.value=mutable.value.copy(rendering=false,message=R.string.error_render) }
            catch (_: OutOfMemoryError) { mutable.value=mutable.value.copy(rendering=false,message=R.string.error_memory) }
        }
    }
    private fun queueSave(project: Project) {
        val previous=saveJob
        mutable.value=mutable.value.copy(saved=false)
        saveJob=viewModelScope.launch {
            previous?.join()
            try {
                withContext(Dispatchers.IO) { store.save(project) }
                if (mutable.value.project==project) mutable.value=mutable.value.copy(saved=true)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.value=mutable.value.copy(message=R.string.error_save) }
        }
    }
    private fun setProject(project: Project, selected: String? = mutable.value.selected, record: Boolean = true) {
        val old=mutable.value.project
        if (record && old!=null) history.record(old,project)
        mutable.value=mutable.value.copy(project=project,selected=selected?.takeIf { id -> project.layers.any { it.id==id } } ?: project.layers.lastOrNull()?.id,
            canUndo=history.canUndo,canRedo=history.canRedo,exported=null,archiveExported=null)
        queueSave(project);refreshPreview()
    }
    fun save() {if(!mutable.value.busy) mutable.value.project?.let {queueSave(it)}}
    fun select(id: String) {if(!mutable.value.busy) mutable.value=mutable.value.copy(selected=id)}
    fun edit(change: (Layer)->Layer) {
        if (mutable.value.busy) return
        val project=mutable.value.project ?: return;val selected=mutable.value.selected ?: return
        setProject(project.edit(selected,change))
    }
    fun adjustSelection(exposure: Float,contrast: Float,saturation: Float) {
        val p=mutable.value.project ?: return;val layer=mutable.value.layer ?: return
        val region=p.selection?.local(p,layer) ?: return
        if(layer.kind!=LayerKind.IMAGE || layer.localAdjustments.size>=32) return
        val correction=LocalAdjustment(region,exposure,contrast,saturation)
        if(!correction.valid()) return
        val next=runCatching {p.edit(layer.id) {it.copy(localAdjustments=it.localAdjustments+correction)}}.getOrNull() ?: return
        if(!mutable.value.busy) setProject(next)
    }
    fun crop(ratio: Float?) {
        val project=mutable.value.project ?: return
        if (!mutable.value.busy) setProject(project.copy(crop=ratio?.let { Crop.aspect(project.width,project.height,it) } ?: Crop()))
    }
    fun undo() { val p=mutable.value.project ?: return; if (!mutable.value.busy) setProject(history.undo(p),record=false) }
    fun redo() { val p=mutable.value.project ?: return; if (!mutable.value.busy) setProject(history.redo(p),record=false) }
    fun reorder(delta: Int) {if(mutable.value.busy) return; val p=mutable.value.project ?: return; val id=mutable.value.selected ?: return;setProject(p.reorder(id,delta)) }
    fun duplicate() {
        if(mutable.value.busy) return
        val p=mutable.value.project ?: return;val id=mutable.value.selected ?: return
        val copy=p.duplicate(id)
        if(copy==p) notice(if(p.layers.size>=12) R.string.limit_layers else R.string.limit_strokes) else setProject(copy)
    }
    fun remove() {
        if(mutable.value.busy) return
        val p=mutable.value.project ?: return;setProject(p.copy(layers=p.layers.filterNot { it.id==mutable.value.selected }))
    }
    fun addText(text: String, color: Int = Color.WHITE) {
        if(mutable.value.busy) return
        val p=mutable.value.project ?: return
        if (p.layers.size>=12) { notice(R.string.limit_layers);return }
        val layer=Layer(kind=LayerKind.TEXT,label=text.take(40).ifBlank { getApplication<Application>().getString(R.string.text_layer) },text=text.take(2000),color=color)
        setProject(p.copy(layers=p.layers+layer),layer.id)
    }
    fun addPaintLayer() {
        val project=mutable.value.project ?: return
        if(mutable.value.busy) return
        if(project.layers.size>=12) {notice(R.string.limit_layers);return}
        val layer=Layer(kind=LayerKind.PAINT,label=getApplication<Application>().getString(R.string.paint_layer))
        setProject(project.copy(layers=project.layers+layer),layer.id)
    }
    fun stroke(layerId: String,stroke: BrushStroke,mask: Boolean) {
        if(mutable.value.busy) return
        val project=mutable.value.project ?: return
        val layer=project.layers.find {it.id==layerId} ?: return
        if(!stroke.valid()) {notice(R.string.error_stroke);return}
        if((mask && layer.kind!=LayerKind.IMAGE) || (!mask && layer.kind!=LayerKind.PAINT)) return
        val constrained=stroke.copy(clip=project.selection?.local(project,layer))
        if(!constrained.valid()) {notice(R.string.error_stroke);return}
        val existing=if(mask) layer.mask else layer.strokes
        val count=(project.selection?.points?.size ?: 0)+project.layers.sumOf { l -> (l.strokes+l.mask).sumOf {it.pointCount}+(l.selectionMask?.points?.size ?: 0)+l.localAdjustments.sumOf {it.region.points.size} }
        if(existing.size>=200 || count+constrained.pointCount>20_000) {notice(R.string.limit_strokes);return}
        setProject(project.edit(layerId) {if(mask) it.copy(mask=it.mask+constrained) else it.copy(strokes=it.strokes+constrained)})
    }
    fun clearMask() {edit {it.copy(mask=emptyList(),selectionMask=null)}}
    fun selection(value: PolygonSelection?) {
        val project=mutable.value.project ?: return
        if(mutable.value.busy) return
        if(value?.documentValid()==false) {notice(R.string.error_selection);return}
        val count=project.layers.sumOf {l->(l.strokes+l.mask).sumOf {it.pointCount}+(l.selectionMask?.points?.size ?: 0)+l.localAdjustments.sumOf {it.region.points.size}}
        if(count+(value?.points?.size ?: 0)>20_000) {notice(R.string.limit_strokes);return}
        setProject(project.copy(selection=value))
    }
    fun invertSelection() {mutable.value.project?.selection?.let {selection(it.copy(inverted=!it.inverted))}}
    fun maskFromSelection() {
        val project=mutable.value.project ?: return;val layer=mutable.value.layer ?: return
        if(mutable.value.busy || layer.kind!=LayerKind.IMAGE) return
        val region=project.selection?.local(project,layer) ?: return
        if(!region.valid()) {notice(R.string.error_selection);return}
        val count=(project.selection?.points?.size ?: 0)+project.layers.sumOf {l->(l.strokes+l.mask).sumOf {it.pointCount}+(l.selectionMask?.points?.size ?: 0)+l.localAdjustments.sumOf {it.region.points.size}}
        if(count-layer.mask.sumOf {it.pointCount}-(layer.selectionMask?.points?.size ?: 0)+region.points.size>20_000) {notice(R.string.limit_strokes);return}
        setProject(project.edit(layer.id) {it.copy(mask=emptyList(),selectionMask=region,maskEnabled=true)})
    }
    fun import(uri: Uri, newProject: Boolean) {
        if (mutable.value.busy) return
        val before=mutable.value.project
        if (!newProject && before!=null && before.layers.size>=12) { notice(R.string.limit_layers);return }
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                saveJob?.join()
                val id=if(newProject || before==null) UUID.randomUUID().toString() else before.id
                val (asset,w,h)=withContext(Dispatchers.IO) { store.import(uri,id) }
                val project=if (newProject || before==null) Project(id,name=getApplication<Application>().getString(R.string.project_default,SimpleDateFormat("dd MMM HH:mm",Locale.FRANCE).format(Date())),width=w,height=h) else before
                val ratio=h.toFloat()/w
                val scale=if (project.layers.isEmpty()) 1f else minOf(.8f,.8f*project.height/(project.width*ratio))
                val layer=Layer(kind=LayerKind.IMAGE,label=getApplication<Application>().getString(R.string.image_layer,project.layers.count { it.kind==LayerKind.IMAGE }+1),asset=asset,scale=scale.coerceIn(.05f,4f))
                if (newProject || before==null) { history.clear();mutable.value=mutable.value.copy(project=null,preview=null) }
                setProject(project.copy(layers=project.layers+layer),layer.id,record=!(newProject || before==null))
                mutable.value=mutable.value.copy(busy=false,message=R.string.import_notice)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.value=mutable.value.copy(busy=false,message=R.string.error_import) }
            catch (_: OutOfMemoryError) { mutable.value=mutable.value.copy(busy=false,message=R.string.error_memory) }
        }
    }
    fun home() {
        if(mutable.value.busy) return
        val project=mutable.value.project
        if(project==null) {mutable.value=mutable.value.copy(projects=null);return}
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            saveJob?.join()
            if(!mutable.value.saved) {queueSave(project);saveJob?.join()}
            if(!mutable.value.saved) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_save);return@launch}
            previewJob?.cancelAndJoin();gesture=null;history.clear()
            mutable.value=StudioState(busy=false)
        }
    }
    fun deleteProject(id: String) {
        if(mutable.value.busy) return
        val active=mutable.value.project?.id==id
        val previousList=mutable.value.projects
        val listOpen=previousList!=null
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                saveJob?.join()
                if(active) previewJob?.cancelAndJoin()
                val result=withContext(Dispatchers.IO) {renderMutex.withLock {
                    val clean=store.delete(id)
                    clean to runCatching {store.list()}.getOrElse {previousList.orEmpty().filterNot {it.id==id}}
                }}
                val message=if(result.first) R.string.project_deleted else R.string.project_delete_pending
                if(active) {gesture=null;history.clear();mutable.value=StudioState(busy=false,projects=if(listOpen) result.second else null,message=message)}
                else mutable.value=mutable.value.copy(busy=false,projects=if(listOpen) result.second else null,message=message)
            } catch(cancel: CancellationException) {throw cancel}
            catch(_: Exception) {
                mutable.value=mutable.value.copy(busy=false,message=R.string.error_project_delete)
                if(active) refreshPreview()
            }
        }
    }
    fun showProjects() {
        if(mutable.value.busy) return
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                saveJob?.join()
                val list=withContext(Dispatchers.IO) {store.list()}
                mutable.value=mutable.value.copy(busy=false,projects=list)
            } catch(cancel: CancellationException) {throw cancel}
            catch(_: Exception) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_projects)}
        }
    }
    fun closeProjects() { mutable.value=mutable.value.copy(projects=null) }
    fun open(project: Project) {
        history.clear();gesture=null
        mutable.value=mutable.value.copy(project=project,selected=project.layers.lastOrNull()?.id,preview=null,projects=null,canUndo=false,canRedo=false,saved=true,exported=null,archiveExported=null)
        refreshPreview()
    }
    fun beginMove() { if(!mutable.value.busy) gesture=mutable.value.project }
    fun move(dx: Float,dy: Float) {
        val p=mutable.value.project ?: return; val id=mutable.value.selected ?: return
        if(gesture==null || mutable.value.busy) return
        mutable.value=mutable.value.copy(project=p.edit(id) { it.copy(x=(it.x+dx*p.crop.width).coerceIn(-1f,2f),y=(it.y+dy*p.crop.height).coerceIn(-1f,2f)) },saved=false,exported=null,archiveExported=null)
        refreshPreview()
    }
    fun endMove(cancel: Boolean=false) {
        val before=gesture ?: return;gesture=null
        val after=mutable.value.project ?: return
        if(cancel) { mutable.value=mutable.value.copy(project=before);queueSave(before);refreshPreview() }
        else { history.record(before,after);setProject(after,record=false) }
    }
    fun export(jpeg: Boolean, destination: Uri?=null) {
        val project=mutable.value.project ?: return
        if(mutable.value.busy) return
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                val uri=withContext(Dispatchers.IO) {
                    var bitmap=renderMutex.withLock {renderer.render(project,2048)}
                    var inserted: Uri?=null
                    try {
                        if(jpeg) {
                            val opaque=Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888)
                            Canvas(opaque).apply { drawColor(Color.WHITE);drawBitmap(bitmap,0f,0f,null) }
                            bitmap.recycle();bitmap=opaque
                        }
                        val resolver=getApplication<Application>().contentResolver
                        val target=destination ?: run {
                            val values=ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME,"SonFire_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.${if(jpeg) "jpg" else "png"}")
                                put(MediaStore.Images.Media.MIME_TYPE,if(jpeg) "image/jpeg" else "image/png")
                                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/SonFire Studio")
                                put(MediaStore.Images.Media.IS_PENDING,1)
                            }
                            requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)).also { inserted=it }
                        }
                        resolver.openOutputStream(target,"w")?.use { check(bitmap.compress(if(jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG,95,it)) }
                            ?: error("No output stream")
                        if(inserted!=null) check(resolver.update(target,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null)>0)
                        target
                    } catch(failure: Throwable) {
                        // Only remove the MediaStore entry created by this export; retain all project assets.
                        inserted?.let { runCatching { getApplication<Application>().contentResolver.delete(it,null,null) } }
                        throw failure
                    } finally { bitmap.recycle() }
                }
                mutable.value=mutable.value.copy(busy=false,exported=uri,message=R.string.export_done)
            } catch(cancel: CancellationException) { throw cancel }
            catch(_: Exception) { mutable.value=mutable.value.copy(busy=false,message=R.string.error_export) }
            catch(_: OutOfMemoryError) { mutable.value=mutable.value.copy(busy=false,message=R.string.error_memory) }
        }
    }
    fun exportProject(destination: Uri) {
        val project=mutable.value.project ?: return
        if(mutable.value.busy) return
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val app=getApplication<Application>()
                    val temporary=java.io.File.createTempFile("project-",".sfs.zip",app.cacheDir)
                    try {
                        temporary.outputStream().use {ProjectArchive(store).write(project,it)}
                        app.contentResolver.openOutputStream(destination,"w")?.use {out->
                            temporary.inputStream().use {ArchivePolicy.copy(it,out,ArchivePolicy.ARCHIVE_LIMIT)}
                        } ?: error("No output stream")
                    } finally {temporary.delete()}
                }
                mutable.value=mutable.value.copy(busy=false,archiveExported=destination,message=R.string.project_export_done)
            } catch(cancel: CancellationException) {throw cancel}
            catch(_: Exception) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_project_export)}
            catch(_: OutOfMemoryError) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_memory)}
        }
    }
    fun importProject(source: Uri) {
        if(mutable.value.busy) return
        mutable.value=mutable.value.copy(busy=true)
        viewModelScope.launch {
            try {
                saveJob?.join()
                val imported=withContext(Dispatchers.IO) {
                    requireNotNull(getApplication<Application>().contentResolver.openInputStream(source)).use {ProjectArchive(store).read(it)}
                }
                open(imported)
                mutable.value=mutable.value.copy(busy=false,message=R.string.project_import_done)
            } catch(cancel: CancellationException) {throw cancel}
            catch(_: Exception) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_project_import)}
            catch(_: OutOfMemoryError) {mutable.value=mutable.value.copy(busy=false,message=R.string.error_memory)}
        }
    }
    fun notice(message: Int) { mutable.value=mutable.value.copy(message=message) }
    fun dismiss() { mutable.value=mutable.value.copy(message=null) }
}
