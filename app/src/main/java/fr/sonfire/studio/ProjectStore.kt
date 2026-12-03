package fr.sonfire.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class ProjectStore(private val context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    fun delete(id: String): Boolean = ProjectDeletion(root).delete(id)
    fun importStage(): File = File(root,".import-"+UUID.randomUUID()).also {check(it.mkdir())}
    fun commitImport(stage: File,project: Project): Project {
        require(stage.parentFile==root && stage.name.startsWith(".import-") && stage.isDirectory)
        val imported=project.copy(id=UUID.randomUUID().toString())
        val output=AtomicFile(File(stage,"project.json"))
        val stream=output.startWrite()
        try {stream.write(ProjectJson.encode(imported).toByteArray(Charsets.UTF_8));output.finishWrite(stream)}
        catch(failure: Throwable) {output.failWrite(stream);throw failure}
        val destination=File(root,imported.id)
        check(!destination.exists() && stage.renameTo(destination))
        return imported
    }
    fun directory(id: String): File {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        return File(root,id).apply { check(exists() || mkdirs()) }
    }
    fun asset(project: Project, name: String): File {
        require(name.matches(Regex("[a-f0-9-]{36}\\.png")))
        return File(directory(project.id),name)
    }
    fun save(project: Project) {
        val atomic = AtomicFile(File(directory(project.id),"project.json"))
        val output = atomic.startWrite()
        try { output.write(ProjectJson.encode(project).toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
        catch (failure: Throwable) { atomic.failWrite(output); throw failure }
    }
    fun load(id: String): Project {
        val file = File(directory(id), "project.json")
        // Let AtomicFile recover a previous committed backup before checking the size.
        val bytes = AtomicFile(file).openRead().use { input ->
            require(input.channel.size() in 1..2_000_000)
            input.readBytes()
        }
        return ProjectJson.decode(bytes.toString(Charsets.UTF_8)).also { require(it.id == id) }
    }
    fun list(): List<Project> {
        ProjectDeletion(root).cleanupPending()
        return root.listFiles().orEmpty().filter {it.isDirectory && it.name.matches(Regex("[a-f0-9-]{36}"))}
            .sortedByDescending {File(it,"project.json").lastModified()}.mapNotNull {runCatching {load(it.name)}.getOrNull()}
    }
    fun import(uri: Uri, projectId: String): Triple<String,Int,Int> {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val (w,h) = Project.fit(info.size.width, info.size.height)
            decoder.setTargetSize(w,h); decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        }
        val name = UUID.randomUUID().toString() + ".png"
        val atomic = AtomicFile(File(directory(projectId),name))
        try {
            val out = atomic.startWrite()
            try { check(image.compress(Bitmap.CompressFormat.PNG,100,out)); atomic.finishWrite(out) }
            catch (failure: Throwable) { atomic.failWrite(out); throw failure }
            return Triple(name,image.width,image.height)
        } finally { image.recycle() }
    }
}

internal object ProjectJson {
    private fun encodeSelection(selection: PolygonSelection?): Any = selection?.let {s->JSONObject().apply {
        put("inverted",s.inverted);put("points",JSONArray().apply {s.points.forEach {put(JSONArray(listOf(it.x.toDouble(),it.y.toDouble())))}})
    }} ?: JSONObject.NULL
    private fun decodeSelection(value: JSONObject?): PolygonSelection? {
        if(value==null) return null
        val points=value.getJSONArray("points");require(points.length() in 3..128)
        return PolygonSelection((0 until points.length()).map {index->val p=points.getJSONArray(index);require(p.length()==2);BrushPoint(p.getDouble(0).toFloat(),p.getDouble(1).toFloat())},value.getBoolean("inverted"))
    }
    private fun encodeStrokes(strokes: List<BrushStroke>): JSONArray = JSONArray().apply {
        strokes.forEach { stroke -> put(JSONObject().apply {
            put("clip",encodeSelection(stroke.clip));put("width",stroke.width.toDouble());put("color",stroke.color);put("opacity",stroke.opacity.toDouble());put("erase",stroke.erase)
            put("points",JSONArray().apply {stroke.points.forEach {put(JSONArray(listOf(it.x.toDouble(),it.y.toDouble())))}})
        }) }
    }
    private fun decodeStrokes(array: JSONArray?): List<BrushStroke> {
        if(array==null) return emptyList()
        require(array.length()<=200)
        return (0 until array.length()).map { index ->
            val stroke=array.getJSONObject(index);val points=stroke.getJSONArray("points");require(points.length() in 1..512)
            BrushStroke((0 until points.length()).map { point -> val p=points.getJSONArray(point);require(p.length()==2);BrushPoint(p.getDouble(0).toFloat(),p.getDouble(1).toFloat()) },
                stroke.getDouble("width").toFloat(),stroke.getInt("color"),stroke.getDouble("opacity").toFloat(),stroke.getBoolean("erase"),decodeSelection(stroke.optJSONObject("clip")))
        }
    }
    fun encode(project: Project): String {
        val layers = JSONArray()
        project.layers.forEach { layer ->
            layers.put(JSONObject().apply {
                put("id",layer.id); put("kind",layer.kind.name); put("label",layer.label); put("asset",layer.asset ?: JSONObject.NULL)
                put("strokes",encodeStrokes(layer.strokes)); put("mask",encodeStrokes(layer.mask));put("maskEnabled",layer.maskEnabled);put("selectionMask",encodeSelection(layer.selectionMask))
                put("localAdjustments",JSONArray().apply {layer.localAdjustments.forEach { a -> put(JSONObject().apply {put("region",encodeSelection(a.region));put("exposure",a.exposure.toDouble());put("contrast",a.contrast.toDouble());put("saturation",a.saturation.toDouble())}) }})
                put("text",layer.text); put("color",layer.color); put("visible",layer.visible); put("mix",layer.mix.name)
                put("x",layer.x.toDouble()); put("y",layer.y.toDouble()); put("scale",layer.scale.toDouble()); put("angle",layer.angle.toDouble())
                put("opacity",layer.opacity.toDouble()); put("exposure",layer.exposure.toDouble()); put("contrast",layer.contrast.toDouble())
                put("saturation",layer.saturation.toDouble()); put("textSize",layer.textSize.toDouble())
            })
        }
        return JSONObject().apply {
            put("schema",4);put("selection",encodeSelection(project.selection)); put("id",project.id); put("name",project.name); put("width",project.width); put("height",project.height); put("layers",layers)
            put("crop",JSONArray(listOf(project.crop.left,project.crop.top,project.crop.right,project.crop.bottom)))
        }.toString()
    }
    fun decode(text: String): Project {
        require(text.length <= 2_000_000)
        val json = JSONObject(text); require(json.getInt("schema") in 1..4)
        val array = json.getJSONArray("layers"); require(array.length() <= 12)
        val layers = (0 until array.length()).map { index ->
            val v = array.getJSONObject(index)
            Layer(id=v.getString("id"),kind=LayerKind.valueOf(v.getString("kind")),label=v.getString("label"),
                asset=if(v.isNull("asset")) null else v.getString("asset"),text=v.getString("text"),color=v.getInt("color"),visible=v.getBoolean("visible"),mix=Mix.valueOf(v.getString("mix")),
                localAdjustments=v.optJSONArray("localAdjustments")?.let { a -> require(a.length()<=32);(0 until a.length()).map { i -> val q=a.getJSONObject(i);LocalAdjustment(requireNotNull(decodeSelection(q.getJSONObject("region"))),q.getDouble("exposure").toFloat(),q.getDouble("contrast").toFloat(),q.getDouble("saturation").toFloat()) } } ?: emptyList(),
                selectionMask=decodeSelection(v.optJSONObject("selectionMask")),strokes=decodeStrokes(v.optJSONArray("strokes")),mask=decodeStrokes(v.optJSONArray("mask")),maskEnabled=v.optBoolean("maskEnabled",true),
                x=v.getDouble("x").toFloat(),y=v.getDouble("y").toFloat(),scale=v.getDouble("scale").toFloat(),angle=v.getDouble("angle").toFloat(),
                opacity=v.getDouble("opacity").toFloat(),exposure=v.getDouble("exposure").toFloat(),contrast=v.getDouble("contrast").toFloat(),saturation=v.getDouble("saturation").toFloat(),textSize=v.getDouble("textSize").toFloat())
        }
        val c=json.getJSONArray("crop");require(c.length()==4)
        return Project(json.getString("id"),json.getString("name"),json.getInt("width"),json.getInt("height"),layers,
            Crop(c.getDouble(0).toFloat(),c.getDouble(1).toFloat(),c.getDouble(2).toFloat(),c.getDouble(3).toFloat()),decodeSelection(json.optJSONObject("selection")))
    }
}
