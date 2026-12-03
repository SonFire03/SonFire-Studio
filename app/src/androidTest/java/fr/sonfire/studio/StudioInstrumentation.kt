package fr.sonfire.studio

import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.activity.compose.setContent
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID

/** Explicit runner only: never use UTP/connectedDebugAndroidTest on the personal phone. */
class StudioInstrumentation: Instrumentation() {
    private var videoOnly=false
    private var homeOnly=false
    override fun onCreate(arguments: Bundle?) {videoOnly=arguments?.getString("video_suite")=="true";homeOnly=arguments?.getString("home_ui")=="true";super.onCreate(arguments);start()}
    override fun onStart() {
        if(videoOnly) {VideoSuite.run(this);return}
        if(homeOnly) {HomeChecks.run(this);return}
        val app=targetContext.applicationContext as Application
        val store=ProjectStore(app)
        val id=UUID.randomUUID().toString()
        val source=File(app.cacheDir,"fixture-$id.png")
        val exported=mutableListOf<Uri>()
        val importedProjects=mutableListOf<String>()
        val passed=mutableListOf<String>()
        var model: StudioModel?=null
        var activity: android.app.Activity?=null
        var resultCode=0
        var result=Bundle()
        try {
            val sourceBitmap=Bitmap.createBitmap(160,120,Bitmap.Config.ARGB_8888)
            for(y in 0 until 120) for(x in 0 until 160) sourceBitmap.setPixel(x,y,if(x<80) Color.RED else Color.BLUE)
            source.outputStream().use {check(sourceBitmap.compress(Bitmap.CompressFormat.PNG,100,it))};sourceBitmap.recycle()
            val original=source.readBytes()
            val (asset,w,h)=store.import(Uri.fromFile(source),id)
            val base=Layer(kind=LayerKind.IMAGE,label="Fixture",asset=asset)
            val project=Project(id,"Essai contrôlé",w,h,listOf(base))
            check(source.readBytes().contentEquals(original));check(w==160 && h==120)
            passed+="import_and_source_preserved"
            store.save(project)
            check(store.load(id)==project);check(ProjectJson.decode(ProjectJson.encode(project))==project)
            passed+="project_roundtrip"
            val atomic=AtomicFile(File(store.directory(id),"project.json"))
            val write=atomic.startWrite();write.write("interrupted".toByteArray());atomic.failWrite(write)
            check(store.load(id)==project)
            passed+="atomic_failed_write_retains_project"
            val committed=File(store.directory(id),"project.json")
            committed.copyTo(File(store.directory(id),"project.json.bak"),overwrite=true)
            committed.writeText("interrupted")
            check(store.load(id)==project)
            passed+="interrupted_backup_recovery"
            check(runCatching {ProjectJson.decode(org.json.JSONObject(ProjectJson.encode(project)).put("schema",99).toString())}.isFailure)
            passed+="unknown_schema_rejected"
            val legacy=org.json.JSONObject(ProjectJson.encode(project)).put("schema",1)
            val legacyLayer=legacy.getJSONArray("layers").getJSONObject(0)
            listOf("strokes","mask","maskEnabled").forEach {legacyLayer.remove(it)}
            check(ProjectJson.decode(legacy.toString())==project)
            passed+="legacy_schema1_compatibility"
            val legacy2=org.json.JSONObject(ProjectJson.encode(project)).put("schema",2)
            legacy2.remove("selection");legacy2.getJSONArray("layers").getJSONObject(0).remove("selectionMask")
            check(ProjectJson.decode(legacy2.toString())==project)
            passed+="legacy_schema2_compatibility"
            runBlocking {
                val renderer=PhotoRenderer(store)
                val image=renderer.render(project)
                check(image.getPixel(20,60)==Color.RED);check(image.getPixel(140,60)==Color.BLUE);image.recycle()
                passed+="render_original_pixels"
                val mono=renderer.render(project.edit(base.id) {it.copy(saturation=0f)})
                val pixel=mono.getPixel(20,60);check(kotlin.math.abs(Color.red(pixel)-Color.green(pixel))<=1);mono.recycle()
                passed+="adjustment_monochrome"
                val region=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f)).local(project,base)
                val localProject=project.edit(base.id) {it.copy(localAdjustments=listOf(LocalAdjustment(region,saturation=0f)))}
                val locallyAdjusted=renderer.render(localProject)
                check(kotlin.math.abs(Color.red(locallyAdjusted.getPixel(20,60))-Color.green(locallyAdjusted.getPixel(20,60)))<=1)
                check(locallyAdjusted.getPixel(140,60)==Color.BLUE);locallyAdjusted.recycle()
                passed+="local_adjustment_only_selected_region"
                check(ProjectJson.decode(ProjectJson.encode(localProject))==localProject)
                passed+="local_adjustment_schema4_roundtrip"
                val inverse=renderer.render(localProject.edit(base.id) {it.copy(localAdjustments=listOf(LocalAdjustment(region.copy(inverted=true),saturation=0f)))})
                check(inverse.getPixel(20,60)==Color.RED)
                check(kotlin.math.abs(Color.blue(inverse.getPixel(140,60))-Color.green(inverse.getPixel(140,60)))<=1);inverse.recycle()
                passed+="local_adjustment_inverted_selection"
                check(localProject.original()==project && localProject.layers.single().localAdjustments.size==1)
                passed+="comparison_original_does_not_modify_project"
                val hidden=renderer.render(project.edit(base.id) {it.copy(visible=false)})
                check(Color.alpha(hidden.getPixel(20,20))==0);hidden.recycle()
                passed+="hidden_layer_transparency"
                val crop=renderer.render(project.copy(crop=Crop.aspect(w,h,1f)))
                check(crop.width==crop.height && crop.width==120);crop.recycle()
                passed+="non_destructive_crop_dimensions"
                val shifted=renderer.render(project.edit(base.id) {it.copy(x=1.5f)})
                check(Color.alpha(shifted.getPixel(10,60))==0);shifted.recycle()
                passed+="layer_transform"
                val textLayer=Layer(kind=LayerKind.TEXT,label="Fixture text",text="STUDIO",color=Color.WHITE,textSize=.14f)
                val composed=renderer.render(project.copy(layers=listOf(base,textLayer)))
                val pixels=IntArray(composed.width*composed.height);composed.getPixels(pixels,0,composed.width,0,0,composed.width,composed.height)
                check(pixels.any {Color.red(it)>220 && Color.green(it)>220 && Color.blue(it)>220});composed.recycle()
                passed+="text_composition"
                val top=base.copy(id=UUID.randomUUID().toString(),x=1f)
                val layers=project.copy(layers=listOf(base,top))
                val a=renderer.render(layers);val b=renderer.render(layers.reorder(base.id,1))
                check(a.getPixel(130,60)!=b.getPixel(130,60));a.recycle();b.recycle()
                passed+="stack_order"
                val hide=BrushStroke(listOf(BrushPoint(-.375f,0f)),.2f,erase=true)
                val maskedProject=project.edit(base.id) {it.copy(mask=listOf(hide))}
                val masked=renderer.render(maskedProject)
                check(Color.alpha(masked.getPixel(20,60))==0);check(masked.getPixel(140,60)==Color.BLUE);masked.recycle()
                passed+="mask_hides_only_target_pixels"
                val disabled=renderer.render(maskedProject.edit(base.id) {it.copy(maskEnabled=false)})
                check(disabled.getPixel(20,60)==Color.RED);disabled.recycle()
                passed+="mask_can_be_disabled"
                val restored=renderer.render(maskedProject.edit(base.id) {it.copy(mask=it.mask+hide.copy(erase=false))})
                check(restored.getPixel(20,60)==Color.RED);restored.recycle()
                passed+="mask_reveal_restores_original"
                val partial=renderer.render(project.edit(base.id) {it.copy(mask=listOf(hide.copy(opacity=.5f)))})
                check(Color.alpha(partial.getPixel(20,60)) in 126..129);partial.recycle()
                passed+="partial_mask_opacity"
                val dot=BrushStroke(listOf(BrushPoint(0f,0f)),.2f,Color.GREEN)
                val paintLayer=Layer(kind=LayerKind.PAINT,label="Paint",strokes=listOf(dot))
                val paintedProject=project.copy(layers=project.layers+paintLayer)
                val painted=renderer.render(paintedProject)
                check(painted.getPixel(80,60)==Color.GREEN);painted.recycle()
                passed+="paint_layer_draws_real_pixels"
                val erased=renderer.render(paintedProject.edit(paintLayer.id) {it.copy(strokes=it.strokes+dot.copy(erase=true))})
                check(erased.getPixel(80,60)==Color.BLUE);erased.recycle()
                passed+="eraser_preserves_underlying_image"
                val half=renderer.render(paintedProject.edit(paintLayer.id) {it.copy(opacity=.5f)})
                val mixed=half.getPixel(80,60);check(Color.green(mixed)>100 && Color.blue(mixed)>100);half.recycle()
                passed+="paint_layer_opacity_applied_once"
                val complex=maskedProject.copy(layers=maskedProject.layers+paintLayer.copy(strokes=paintLayer.strokes+dot.copy(erase=true,opacity=.4f)))
                store.save(complex);check(store.load(id)==complex);store.save(project)
                passed+="brush_mask_and_eraser_persist"
                val selected=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f))
                val paint=Layer(kind=LayerKind.PAINT,label="Selected paint")
                val local=selected.local(project,paint)
                val line=BrushStroke(listOf(BrushPoint(-.4f,0f),BrushPoint(.4f,0f)),.2f,Color.GREEN,clip=local)
                val clippedProject=project.copy(layers=project.layers+paint.copy(strokes=listOf(line)),selection=selected)
                val clipped=renderer.render(clippedProject)
                check(clipped.getPixel(40,60)==Color.GREEN && clipped.getPixel(120,60)==Color.BLUE);clipped.recycle()
                passed+="selection_clips_brush_pixels"
                val inversePaint=renderer.render(clippedProject.edit(paint.id) {it.copy(strokes=listOf(line.copy(clip=local.copy(inverted=true))))})
                check(inversePaint.getPixel(40,60)==Color.RED && inversePaint.getPixel(120,60)==Color.GREEN);inversePaint.recycle()
                passed+="inverted_selection_clips_outside"
                val erasedSelection=renderer.render(clippedProject.edit(paint.id) {it.copy(strokes=listOf(line.copy(clip=null),line.copy(erase=true)))})
                check(erasedSelection.getPixel(40,60)==Color.RED && erasedSelection.getPixel(120,60)==Color.GREEN);erasedSelection.recycle()
                passed+="selection_limits_eraser_without_touching_other_pixels"
                val maskRegion=selected.local(project,base)
                val regionProject=project.edit(base.id) {it.copy(selectionMask=maskRegion)}
                val selectedMask=renderer.render(regionProject)
                check(selectedMask.getPixel(40,60)==Color.RED && Color.alpha(selectedMask.getPixel(120,60))==0);selectedMask.recycle()
                passed+="selection_creates_mask_region"
                val inverseMask=renderer.render(regionProject.edit(base.id) {it.copy(selectionMask=maskRegion.copy(inverted=true))})
                check(Color.alpha(inverseMask.getPixel(40,60))==0 && inverseMask.getPixel(120,60)==Color.BLUE);inverseMask.recycle()
                passed+="inverted_selection_mask"
                val rotated=base.copy(angle=90f)
                val rotatedProject=project.copy(layers=listOf(rotated.copy(selectionMask=selected.local(project,rotated))))
                val rotatedMask=renderer.render(rotatedProject)
                check(Color.alpha(rotatedMask.getPixel(40,60))==255 && Color.alpha(rotatedMask.getPixel(120,60))==0);rotatedMask.recycle()
                passed+="selection_mask_follows_rotated_image_coordinates"
                val noMarquee=renderer.render(project.copy(selection=selected))
                check(noMarquee.getPixel(40,60)==Color.RED && noMarquee.getPixel(120,60)==Color.BLUE);noMarquee.recycle()
                passed+="active_selection_is_not_burned_into_export"
                val selectionDocument=clippedProject.edit(base.id) {it.copy(selectionMask=maskRegion)}
                store.save(selectionDocument);check(store.load(id)==selectionDocument);store.save(project)
                passed+="selection_clip_and_region_roundtrip_schema3"
                val portableSelection=java.io.ByteArrayOutputStream().also {ProjectArchive(store).write(selectionDocument,it)}.toByteArray()
                val importedSelection=ProjectArchive(store).read(portableSelection.inputStream());importedProjects+=importedSelection.id
                check(importedSelection==selectionDocument.copy(id=importedSelection.id))
                passed+="portable_archive_retains_selections_and_clips"
            }
            runOnMainSync { model=StudioModel(app) }
            fun await(predicate: ()->Boolean) {
                val deadline=System.currentTimeMillis()+15000
                while(!predicate()) {check(System.currentTimeMillis()<deadline) {"Fixture timeout"};Thread.sleep(50)}
            }
            await {!model!!.state.value.busy}
            runOnMainSync {model!!.open(project);model!!.edit {it.copy(opacity=.5f)}}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            check(store.load(id).layers.first().opacity==.5f)
            passed+="model_autosave"
            runOnMainSync {model!!.undo()};await {model!!.state.value.saved}
            check(model!!.state.value.project==project)
            passed+="model_undo_persistence"
            val correctionSelection=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f))
            runOnMainSync {model!!.selection(correctionSelection);model!!.adjustSelection(.2f,1.1f,.7f)}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            check(store.load(id).layers.first().localAdjustments.single().region==correctionSelection.local(project,base))
            runOnMainSync {model!!.undo();model!!.undo()};await {model!!.state.value.saved}
            check(store.load(id)==project)
            passed+="model_local_adjustment_autosaved_and_undoable"
            val brushMask=BrushStroke(listOf(BrushPoint(0f,0f)),.1f,erase=true)
            runOnMainSync {model!!.stroke(base.id,brushMask,true)}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            check(store.load(id).layers.first().mask==listOf(brushMask))
            runOnMainSync {model!!.undo()};await {model!!.state.value.saved}
            check(store.load(id)==project)
            passed+="model_mask_stroke_saved_and_undoable"
            runOnMainSync {model!!.addPaintLayer()}
            val paintId=requireNotNull(model!!.state.value.selected)
            runOnMainSync {model!!.stroke(paintId,brushMask.copy(erase=false,color=Color.GREEN),false)}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            check(store.load(id).layers.last().strokes.size==1)
            runOnMainSync {model!!.undo()};await {model!!.state.value.saved}
            check(store.load(id).layers.last().strokes.isEmpty())
            passed+="model_brush_single_history_step"
            runOnMainSync {model!!.open(project)};store.save(project)
            val selectedRegion=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f))
            runOnMainSync {model!!.selection(selectedRegion);model!!.maskFromSelection()}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            check(store.load(id).layers.first().selectionMask==selectedRegion.local(project,base))
            runOnMainSync {model!!.undo()};await {model!!.state.value.saved}
            check(store.load(id).layers.first().selectionMask==null && store.load(id).selection==selectedRegion)
            passed+="selection_mask_creation_is_saved_and_undoable"
            runOnMainSync {model!!.addPaintLayer();model!!.stroke(requireNotNull(model!!.state.value.selected),brushMask.copy(erase=false),false)}
            await {model!!.state.value.saved && !model!!.state.value.rendering}
            val snapshot=store.load(id).layers.last().strokes.last().clip
            check(snapshot!=null)
            runOnMainSync {model!!.selection(null)};await {model!!.state.value.saved}
            check(store.load(id).layers.last().strokes.last().clip==snapshot)
            passed+="clearing_selection_preserves_applied_stroke_clip"
            runOnMainSync {model!!.open(project)};store.save(project)
            runOnMainSync {model!!.edit {it.copy(exposure=.2f)};model!!.home()}
            await {!model!!.state.value.busy && model!!.state.value.project==null}
            check(store.load(id).layers.first().exposure==.2f && store.asset(project,asset).exists())
            passed+="home_waits_for_save_and_preserves_assets"
            runOnMainSync {model!!.showProjects()};await {!model!!.state.value.busy && model!!.state.value.projects!=null}
            check(model!!.state.value.projects!!.any {it.id==id})
            runOnMainSync {model!!.open(project)};store.save(project)
            passed+="projects_can_be_reopened_after_home"
            runOnMainSync {model!!.export(false)};await {!model!!.state.value.busy}
            val png=requireNotNull(model!!.state.value.exported);exported+=png
            app.contentResolver.openInputStream(png).use { input ->
                val bitmap=BitmapFactory.decodeStream(input);check(bitmap.width==160 && bitmap.height==120);check(bitmap.getPixel(10,60)==Color.RED);bitmap.recycle()
            }
            app.contentResolver.query(png,arrayOf(MediaStore.Images.Media.IS_PENDING),null,null,null)?.use {cursor->check(cursor.moveToFirst());check(cursor.getInt(0)==0)} ?: error("Missing export")
            passed+="real_png_mediastore_export"
            val (copied,iw,ih)=store.import(png,id)
            check(iw==w && ih==h && store.asset(project,copied).isFile)
            passed+="content_uri_import"
            runOnMainSync {model!!.export(true)};await {!model!!.state.value.busy}
            val jpg=requireNotNull(model!!.state.value.exported);exported+=jpg
            check(jpg!=png && app.contentResolver.getType(jpg)=="image/jpeg")
            passed+="jpeg_export_distinct_name"
            runOnMainSync {model!!.export(false,Uri.parse("content://fr.sonfire.studio.fixture-missing/readonly"))};await {!model!!.state.value.busy}
            check(model!!.state.value.message==R.string.error_export && store.load(id)==project && store.asset(project,asset).exists())
            passed+="failed_export_retains_project_and_source"
            val portable=project.edit(base.id) {it.copy(mask=listOf(BrushStroke(listOf(BrushPoint(-.3f,0f)),.1f,erase=true)))}
                .copy(layers=project.layers.map {it.copy(mask=listOf(BrushStroke(listOf(BrushPoint(-.3f,0f)),.1f,erase=true)))}+
                    Layer(kind=LayerKind.PAINT,label="Portable paint",strokes=listOf(BrushStroke(listOf(BrushPoint(0f,0f)),.1f,Color.GREEN))))
            val archive=ProjectArchive(store)
            val bytes=java.io.ByteArrayOutputStream().also {archive.write(portable,it)}.toByteArray()
            fun restored(input: ByteArray): Project=archive.read(input.inputStream()).also {importedProjects+=it.id}
            val restored=restored(bytes)
            check(restored.id!=portable.id && restored==portable.copy(id=restored.id))
            check(store.asset(restored,asset).readBytes().contentEquals(store.asset(project,asset).readBytes()))
            passed+="portable_archive_restores_layers_masks_and_assets"
            val second=restored(bytes)
            check(second.id!=restored.id && store.load(id)==project)
            passed+="reimport_creates_distinct_project"
            runBlocking {
                val renderer=PhotoRenderer(store);val a=renderer.render(portable);val b=renderer.render(restored)
                val ap=IntArray(a.width*a.height);val bp=IntArray(b.width*b.height)
                a.getPixels(ap,0,a.width,0,0,a.width,a.height);b.getPixels(bp,0,b.width,0,0,b.width,b.height)
                check(ap.contentEquals(bp));a.recycle();b.recycle()
            }
            passed+="archive_roundtrip_preserves_rendered_pixels"
            fun zip(entries: List<Pair<String,ByteArray>>): ByteArray=java.io.ByteArrayOutputStream().also {buffer->
                java.util.zip.ZipOutputStream(buffer).use {z->entries.forEach {(name,body)->z.putNextEntry(java.util.zip.ZipEntry(name));z.write(body);z.closeEntry()}}
            }.toByteArray()
            val json=ProjectJson.encode(project).toByteArray(Charsets.UTF_8)
            val assetBytes=store.asset(project,asset).readBytes()
            fun rejected(input: ByteArray) {
                val before=store.list().map {it.id}.toSet()
                check(runCatching {restored(input)}.isFailure)
                check(store.list().map {it.id}.toSet()==before && store.load(id)==project)
            }
            rejected(zip(listOf("../escape.png" to byteArrayOf(1))))
            check(!File(app.filesDir,"escape.png").exists())
            passed+="archive_traversal_rejected_without_project_changes"
            rejected(zip(listOf("project.json" to json)))
            passed+="archive_missing_asset_rejected"
            rejected(zip(listOf("project.json" to json,"assets/$asset" to byteArrayOf(1,2,3))))
            passed+="archive_corrupt_image_rejected"
            rejected(zip(listOf("project.json" to ByteArray(2_000_001) {32})))
            passed+="archive_expansion_limit_enforced"
            rejected(bytes.copyOf(bytes.size/2))
            passed+="truncated_archive_rejected"
            val duplicates=zip(listOf("project.json" to json,"project.jsoX" to json,"assets/$asset" to assetBytes))
                .toString(Charsets.ISO_8859_1).replace("project.jsoX","project.json").toByteArray(Charsets.ISO_8859_1)
            rejected(duplicates)
            passed+="archive_duplicate_entry_rejected"
            val values=android.content.ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME,"SonFire_fixture_$id.sfs.zip")
                put(MediaStore.Downloads.MIME_TYPE,"application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH,"Download/SonFire Studio")
                put(MediaStore.Downloads.IS_PENDING,1)
            }
            val contentArchive=requireNotNull(app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values));exported+=contentArchive
            runOnMainSync {model!!.exportProject(contentArchive)};await {!model!!.state.value.busy}
            check(model!!.state.value.archiveExported==contentArchive && model!!.state.value.message==R.string.project_export_done)
            check(app.contentResolver.update(contentArchive,android.content.ContentValues().apply {put(MediaStore.Downloads.IS_PENDING,0)},null,null)>0)
            passed+="model_archive_export_to_real_content_uri"
            runOnMainSync {model!!.importProject(contentArchive)};await {!model!!.state.value.busy}
            val fromUri=requireNotNull(model!!.state.value.project);importedProjects+=fromUri.id
            check(fromUri.id!=id && fromUri==project.copy(id=fromUri.id))
            passed+="model_archive_import_from_real_content_uri"
            runOnMainSync {model!!.importProject(Uri.parse("content://fr.sonfire.studio.fixture-missing/archive"))};await {!model!!.state.value.busy}
            check(model!!.state.value.project==fromUri && model!!.state.value.message==R.string.error_project_import)
            passed+="failed_archive_import_retains_current_document"
            runOnMainSync { model!!.open(project.copy(layers=project.layers+Layer(kind=LayerKind.TEXT,label="SonFire Studio",text="SONFIRE\\nSTUDIO".replace("\\n","\n"),textSize=.15f))) }
            await {!model!!.state.value.rendering}
            store.save(requireNotNull(model!!.state.value.project))
            // Activity uses the saved controlled fixture, never a personal image.
            activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync();Thread.sleep(1500)
            uiAutomation.takeScreenshot()?.let { bitmap ->
                File(app.cacheDir,"studio-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }
            passed+="activity_launched_on_fixture"
            fun findNode(value: String): android.view.accessibility.AccessibilityNodeInfo? {
                fun search(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
                    if(node.packageName?.toString()==targetContext.packageName && (node.text?.toString()==value || node.contentDescription?.toString()==value)) return node
                    for(i in 0 until node.childCount) {val child=node.getChild(i) ?: continue;val match=search(child);if(match!=null) return match}
                    return null
                }
                return uiAutomation.rootInActiveWindow?.let {search(it)}
            }
            fun click(value: String) {
                val toolLabels=listOf(R.string.tool_adjust,R.string.tool_filters,R.string.tool_layers,R.string.tool_select,R.string.tool_paint,R.string.tool_mask,R.string.tool_text,R.string.tool_transform,R.string.tool_crop,R.string.tool_view).map {targetContext.getString(it)}
                if(findNode(value)==null) {
                    val scrollLabel=targetContext.getString(if(value in toolLabels) R.string.toolbar_label else R.string.tool_panel_label)
                    repeat(4) {findNode(scrollLabel)?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);waitForIdleSync()}
                    var attempts=0
                    while(findNode(value)==null && attempts++<8) {findNode(scrollLabel)?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);waitForIdleSync();Thread.sleep(100)}
                }
                var node=findNode(value) ?: error("Missing fixture control")
                node.performAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                waitForIdleSync()
                node=findNode(value) ?: error("Missing fixture control")
                while(!node.isClickable) node=node.parent ?: error("Not clickable")
                check(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                waitForIdleSync();Thread.sleep(250)
            }
            fun paintGesture(cancel: Boolean=false) {
                val node=requireNotNull(findNode(targetContext.getString(R.string.drawing_surface)))
                val rect=android.graphics.Rect();node.getBoundsInScreen(rect);check(rect.width()>10 && rect.height()>10)
                val downTime=android.os.SystemClock.uptimeMillis()
                fun event(action: Int,fraction: Float) {
                    val motion=android.view.MotionEvent.obtain(downTime,android.os.SystemClock.uptimeMillis(),action,rect.left+rect.width()*fraction,rect.top+rect.height()*.5f,0)
                    sendPointerSync(motion);motion.recycle()
                }
                event(android.view.MotionEvent.ACTION_DOWN,.25f)
                for(i in 1..8) {Thread.sleep(16);event(android.view.MotionEvent.ACTION_MOVE,.25f+i*.0625f)}
                event(if(cancel) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP,.75f)
                waitForIdleSync()
            }
            click(targetContext.getString(R.string.tool_paint))
            click(targetContext.getString(R.string.add_paint_layer))
            await {store.load(id).layers.last().kind==LayerKind.PAINT}
            paintGesture()
            await {store.load(id).layers.last().strokes.size==1}
            passed+="ui_paint_gesture_saved"
            click(targetContext.getString(R.string.eraser))
            paintGesture()
            await {store.load(id).layers.last().strokes.size==2}
            check(store.load(id).layers.last().strokes.last().erase)
            passed+="ui_eraser_gesture_saved"
            paintGesture(true);Thread.sleep(500)
            check(store.load(id).layers.last().strokes.size==2)
            passed+="cancelled_gesture_does_not_commit"
            click(targetContext.getString(R.string.tool_layers))
            click("Fixture")
            click(targetContext.getString(R.string.tool_mask))
            paintGesture()
            await {store.load(id).layers.first().mask.isNotEmpty()}
            passed+="ui_mask_gesture_saved"
            await {findNode(targetContext.getString(R.string.saved))!=null}
            waitForIdleSync();Thread.sleep(1000)
            uiAutomation.takeScreenshot()?.let {bitmap ->
                File(app.cacheDir,"studio-mask-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }
            val beforeView=store.load(id)
            click(targetContext.getString(R.string.view_navigation))
            click(targetContext.getString(R.string.zoom_in));click(targetContext.getString(R.string.zoom_in))
            await {findNode(targetContext.getString(R.string.zoom_value,156))!=null}
            paintGesture() // In navigation mode this pans the view, never draws on the document.
            Thread.sleep(250);check(store.load(id)==beforeView)
            passed+="ui_zoom_and_pan_do_not_edit_document"
            click(targetContext.getString(R.string.tool_layers));click(targetContext.getString(R.string.paint_layer))
            click(targetContext.getString(R.string.tool_paint))
            paintGesture()
            await {store.load(id).layers.last().strokes.size==3}
            check(kotlin.math.abs(store.load(id).layers.last().strokes.last().width-.2f)<.0001f)
            passed+="ui_drawing_while_zoomed_uses_document_units"
            click(targetContext.getString(R.string.fit_view))
            await {findNode(targetContext.getString(R.string.zoom_value,100))!=null}
            passed+="ui_fit_resets_view"
            click(targetContext.getString(R.string.view_navigation))
            val viewBeforePinch=store.load(id)
            val bounds=android.graphics.Rect();requireNotNull(findNode(targetContext.getString(R.string.drawing_surface))).getBoundsInScreen(bounds)
            val started=android.os.SystemClock.uptimeMillis()
            fun pinchEvent(action: Int,half: Float,count: Int) {
                val properties=Array(count) {index->android.view.MotionEvent.PointerProperties().apply {this.id=index;toolType=android.view.MotionEvent.TOOL_TYPE_FINGER}}
                val coordinates=Array(count) {index->android.view.MotionEvent.PointerCoords().apply {
                    x=bounds.exactCenterX()+if(index==0) -half else half;y=bounds.exactCenterY();pressure=1f;size=1f
                }}
                val event=android.view.MotionEvent.obtain(started,android.os.SystemClock.uptimeMillis(),action,count,properties,coordinates,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
                sendPointerSync(event);event.recycle()
            }
            val initial=bounds.width()*.08f
            pinchEvent(android.view.MotionEvent.ACTION_DOWN,initial,1)
            pinchEvent(android.view.MotionEvent.ACTION_POINTER_DOWN or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),initial,2)
            for(i in 1..8) {Thread.sleep(20);pinchEvent(android.view.MotionEvent.ACTION_MOVE,initial*(1f+i/8f),2)}
            pinchEvent(android.view.MotionEvent.ACTION_POINTER_UP or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT),initial*2,2)
            pinchEvent(android.view.MotionEvent.ACTION_UP,initial*2,1)
            waitForIdleSync();Thread.sleep(350)
            check(findNode(targetContext.getString(R.string.zoom_value,100))==null && store.load(id)==viewBeforePinch)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-zoom-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            passed+="ui_two_finger_pinch_changes_only_view"
            click(targetContext.getString(R.string.fit_view))
            fun selectGesture(points: List<Pair<Float,Float>>,cancel: Boolean=false) {
                val rect=android.graphics.Rect();requireNotNull(findNode(targetContext.getString(R.string.drawing_surface))).getBoundsInScreen(rect)
                val start=android.os.SystemClock.uptimeMillis()
                fun event(action: Int,p: Pair<Float,Float>) {
                    val e=android.view.MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),action,rect.left+rect.width()*p.first,rect.top+rect.height()*p.second,0)
                    sendPointerSync(e);e.recycle()
                }
                event(android.view.MotionEvent.ACTION_DOWN,points.first())
                points.drop(1).forEach {Thread.sleep(20);event(android.view.MotionEvent.ACTION_MOVE,it)}
                event(if(cancel) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP,points.last())
                waitForIdleSync()
            }
            click(targetContext.getString(R.string.tool_select))
            val unzoomed=android.graphics.Rect();requireNotNull(findNode(targetContext.getString(R.string.drawing_surface))).getBoundsInScreen(unzoomed)
            click(targetContext.getString(R.string.zoom_in))
            val zoomed=android.graphics.Rect();requireNotNull(findNode(targetContext.getString(R.string.drawing_surface))).getBoundsInScreen(zoomed)
            selectGesture(listOf(.2f to .2f,.7f to .7f))
            await {store.load(id).selection!=null}
            val rectangle=store.load(id).selection!!
            check(rectangle.points.size==4)
            val expectedX=(zoomed.left+zoomed.width()*.2f-unzoomed.exactCenterX())/(unzoomed.width()*1.25f)+.5f
            check(kotlin.math.abs(rectangle.points.first().x-expectedX)<.015f)
            passed+="ui_rectangle_selection_while_zoomed_saved"
            click(targetContext.getString(R.string.fit_view))
            click(targetContext.getString(R.string.tool_paint));paintGesture()
            await {store.load(id).layers.last().strokes.size==4}
            check(store.load(id).layers.last().strokes.last().clip!=null)
            passed+="ui_brush_stroke_captures_active_selection"
            click(targetContext.getString(R.string.tool_select))
            click(targetContext.getString(R.string.selection_lasso))
            selectGesture(listOf(.2f to .3f,.7f to .3f,.45f to .75f,.2f to .3f))
            await {store.load(id).selection!!.points.any {it.y>.7f}}
            check(store.load(id).selection!!.points.size in 3..128)
            passed+="ui_lasso_selection_saved"
            val selectedBeforeCancel=store.load(id).selection
            selectGesture(listOf(.3f to .3f,.8f to .8f),true);Thread.sleep(300)
            check(store.load(id).selection==selectedBeforeCancel)
            passed+="cancelled_selection_keeps_previous_zone"
            click(targetContext.getString(R.string.selection_invert));await {store.load(id).selection!!.inverted}
            passed+="ui_selection_inversion_saved"
            click(targetContext.getString(R.string.tool_layers));click("Fixture");click(targetContext.getString(R.string.tool_select))
            val maskBefore=store.load(id).layers.first()
            click(targetContext.getString(R.string.selection_mask))
            check(findNode(targetContext.getString(R.string.replace_mask))!=null)
            click(targetContext.getString(R.string.cancel));Thread.sleep(250)
            check(store.load(id).layers.first()==maskBefore)
            passed+="mask_replacement_cancel_preserves_existing_mask"
            click(targetContext.getString(R.string.tool_adjust))
            check(findNode(targetContext.getString(R.string.local_mode))!=null)
            passed+="ui_local_adjustment_controls_visible"
            await {findNode(targetContext.getString(R.string.compare_open))?.isEnabled==true}
            val beforeComparison=store.load(id)
            click(targetContext.getString(R.string.compare_open))
            check(findNode(targetContext.getString(R.string.compare_note))!=null)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-comparison-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            click(targetContext.getString(R.string.compare_close));check(store.load(id)==beforeComparison)
            passed+="ui_split_comparison_opens_closes_without_document_changes"
            click(targetContext.getString(R.string.tool_select))
            await {findNode(targetContext.getString(R.string.saved))!=null};Thread.sleep(400)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-selection-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            click(targetContext.getString(R.string.selection_clear));await {store.load(id).selection==null}
            passed+="ui_deselect_saved"
            await {findNode(targetContext.getString(R.string.saved))!=null}
            val beforeLayout=store.load(id)
            click(targetContext.getString(R.string.ui_collapse))
            check(findNode(targetContext.getString(R.string.ui_expand))!=null)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-focus-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            click(targetContext.getString(R.string.ui_expand))
            check(store.load(id)==beforeLayout)
            passed+="ui_focus_panel_changes_only_layout"
            click(targetContext.getString(R.string.export_title))
            check(findNode(targetContext.getString(R.string.export_png))!=null)
            Thread.sleep(700)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-export-ui-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            click(targetContext.getString(R.string.cancel))
            check(store.load(id)==beforeLayout)
            passed+="ui_export_dialog_cancel_preserves_project"
            click(targetContext.getString(R.string.home))
            await {findNode(targetContext.getString(R.string.new_photo))!=null}
            check(store.load(id)==beforeLayout && store.asset(project,asset).exists())
            passed+="ui_home_opens_welcome_without_deleting_project"
            runOnMainSync {(activity as MainActivity).setContent {StudioTheme {
                androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background,contentColor=androidx.compose.material3.MaterialTheme.colorScheme.onSurface) {Welcome(false,{}, {},{})}
            }}}
            waitForIdleSync();Thread.sleep(700)
            uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-welcome-ui-preview.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            passed+="ui_welcome_isolated_preview_rendered"
            val memoryProject=Project(name="Suppression test (mémoire)",width=160,height=120)
            val confirmed=java.util.concurrent.atomic.AtomicBoolean(false)
            runOnMainSync {(activity as MainActivity).setContent {StudioTheme {
                val pending=androidx.compose.runtime.remember {androidx.compose.runtime.mutableStateOf<Project?>(null)}
                val visible=androidx.compose.runtime.remember {androidx.compose.runtime.mutableStateOf(true)}
                androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    Welcome(false,{}, {},{})
                    if(visible.value) ProjectsDialog(listOf(memoryProject),false,{}, {pending.value=it},{visible.value=false})
                    pending.value?.let {selected->ProjectRemovalDialog(selected,false,{confirmed.set(true)},{pending.value=null})}
                }
            }}}
            waitForIdleSync();Thread.sleep(400)
            click(targetContext.getString(R.string.delete_project_named,memoryProject.name))
            check(findNode(targetContext.getString(R.string.project_delete_title,memoryProject.name))!=null)
            click(targetContext.getString(R.string.cancel))
            check(!confirmed.get() && store.load(id)==beforeLayout && store.asset(project,asset).exists())
            click(targetContext.getString(R.string.close))
            passed+="ui_project_removal_cancel_memory_fixture"
            VideoChecks.run(this,passed)
            result=Bundle().apply {putString("stream","PASS ${passed.size} Android checks\n"+passed.joinToString("\n")+"\n")}
        } catch(failure: Throwable) {
            if(activity!=null && uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName) runCatching {
                uiAutomation.takeScreenshot()?.let {bitmap->File(app.cacheDir,"studio-failure-fixture-screen.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            }
            // Report only assertion location/type, never paths or user media metadata.
            resultCode=1
            result=Bundle().apply {putString("stream","FAIL ${failure.javaClass.simpleName} after ${passed.size} checks\n"+passed.joinToString("\n")+"\n"+failure.stackTrace.firstOrNull {it.className.contains("StudioInstrumentation")}+"\n")}
        } finally {
            runOnMainSync {activity?.finish();model?.viewModelScope?.cancel()}
            exported.forEach {uri->runCatching {app.contentResolver.delete(uri,null,null)}}
            source.delete();store.directory(id).deleteRecursively()
            importedProjects.forEach {store.directory(it).deleteRecursively()}
        }
        finish(resultCode,result)
    }
}
