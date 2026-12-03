package fr.sonfire.studio

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class VideoClip(val uri: Uri,val name: String,val durationMs: Long,val startMs: Long=0,val endMs: Long=durationMs,
    val id: String=UUID.randomUUID().toString(),val style: ClipStyle=ClipStyle(),val image: Boolean=false,val track: Int=0,val offsetMs: Long=0) {
    init {require(durationMs in 100..86_400_000 && startMs>=0 && endMs<=durationMs && endMs-startMs>=100 && name.length<=120 && id.matches(Regex("[a-f0-9-]{36}")) && track in 0..1 && offsetMs in 0..86_400_000)}
    val length get()=style.duration(startMs,endMs)
}
internal data class VideoDocument(val id: String=UUID.randomUUID().toString(),val name: String="Montage",val clips: List<VideoClip> = emptyList(),
    val title: String="",val music: Uri?=null,val musicVolume: Float=.5f,val voice: Uri?=null,val voiceVolume: Float=1f,val voiceOffsetMs: Long=0,
    val captions: List<VideoCaption> = emptyList(),val stickers: List<VideoSticker> = emptyList(),val options: VideoExportOptions=VideoExportOptions(),val musicDurationMs: Long=0,val voiceDurationMs: Long=0) {
    init {require(id.matches(Regex("[a-f0-9-]{36}")) && name.length in 1..80 && clips.size<=40 && clips.map {it.id}.distinct().size==clips.size && title.length<=160 && captions.size<=80 && stickers.size<=12 && musicVolume in 0f..2f && voiceVolume in 0f..2f && voiceOffsetMs in 0..86_400_000)}
    val main get()=clips.filter {it.track==0}
    val placements get()=VideoTiming.place(main.map {it.length},main.map {it.style.transition})
    val duration get()=placements.lastOrNull()?.let {it.startMs+it.durationMs} ?: 0
}
internal class VideoStore(private val context: Context) {
    private val root=File(context.filesDir,"video-projects").apply {mkdirs()}
    fun file(id: String): File {require(id.matches(Regex("[a-f0-9-]{36}")));return File(root,"$id.json")}
    fun save(document: VideoDocument) {val atomic=AtomicFile(file(document.id));val stream=atomic.startWrite();try {stream.write(VideoJson.encode(document).toByteArray());atomic.finishWrite(stream)}catch(t: Throwable){atomic.failWrite(stream);throw t}}
    fun list(): List<VideoDocument> = root.listFiles().orEmpty().filter {it.name.matches(Regex("[a-f0-9-]{36}\\.json(?:\\.bak)?"))}.map {it.name.removeSuffix(".bak").removeSuffix(".json")}.distinct().mapNotNull {id ->runCatching {val bytes=AtomicFile(file(id)).openRead().use {require(it.channel.size()<=1_000_000);it.readBytes()};VideoJson.decode(bytes.toString(Charsets.UTF_8))}.getOrNull()}.sortedByDescending {file(it.id).lastModified()}
    fun delete(id: String) {AtomicFile(file(id)).delete()} // Removes document only, never gallery sources.
    fun importImage(uri: Uri): Uri {
        val dir=File(context.filesDir,"video-assets").apply {mkdirs()};val target=File(dir,UUID.randomUUID().toString()+".png")
        val bitmap=android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver,uri)){d,info,_->val(w,h)=Project.fit(info.size.width,info.size.height,2048);d.setTargetSize(w,h);d.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE}
        try{target.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))};return Uri.fromFile(target)}catch(t: Throwable){target.delete();throw t}finally{bitmap.recycle()}
    }
    fun importUri(uri: Uri): Uri {
        require(uri.scheme in listOf("content","file"))
        if(uri.scheme=="content") {
            try {context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);return uri}catch(_: SecurityException){}
        }
        // Private copies for non-persistable providers (and fixture file URIs).
        val dir=File(context.filesDir,"video-assets").apply {mkdirs()}
        if(uri.scheme=="file" && runCatching {File(requireNotNull(uri.path)).canonicalFile.parentFile==dir.canonicalFile}.getOrDefault(false))return uri
        val file=File(dir,UUID.randomUUID().toString()+".media")
        try {requireNotNull(context.contentResolver.openInputStream(uri)).use {input ->file.outputStream().use {out ->val buffer=ByteArray(65536);var count=input.read(buffer);while(count>=0){check(dir.usableSpace>count+8_000_000);out.write(buffer,0,count);count=input.read(buffer)}}};return Uri.fromFile(file)}catch(t: Throwable){file.delete();throw t}
    }
}
internal object VideoJson {
    fun encode(d: VideoDocument): String = JSONObject().apply {
        put("musicDurationMs",d.musicDurationMs);put("voiceDurationMs",d.voiceDurationMs);put("schema",1);put("id",d.id);put("name",d.name);put("title",d.title);put("music",d.music?.toString());put("voice",d.voice?.toString());put("musicVolume",d.musicVolume);put("voiceVolume",d.voiceVolume);put("voiceOffsetMs",d.voiceOffsetMs)
        put("options",JSONObject().apply {put("output",d.options.output.name);put("height",d.options.height);put("fps",d.options.fps);put("bitrate",d.options.bitrate);put("aspect",d.options.aspect)})
        put("clips",JSONArray().apply {d.clips.forEach {c ->put(JSONObject().apply {
            put("uri",c.uri.toString());put("name",c.name);put("duration",c.durationMs);put("start",c.startMs);put("end",c.endMs);put("id",c.id);put("image",c.image);put("track",c.track);put("offset",c.offsetMs)
            put("style",JSONObject().apply {
                val s=c.style;put("speed",s.speed);put("volume",s.volume);put("mute",s.mute);put("brightness",s.brightness);put("contrast",s.contrast);put("saturation",s.saturation);put("rotation",s.rotation);put("mirror",s.mirror);put("zoom",s.zoom);put("x",s.x);put("y",s.y);put("endZoom",s.endZoom);put("endX",s.endX);put("endY",s.endY);put("animate",s.animate);put("left",s.cropLeft);put("top",s.cropTop);put("right",s.cropRight);put("bottom",s.cropBottom);put("fade",s.fadeAudioMs);put("transition",s.transition.name)
            })
        })}})
        put("captions",JSONArray().apply {d.captions.forEach {c ->put(JSONObject().apply {put("id",c.id);put("text",c.text);put("start",c.startMs);put("end",c.endMs);put("x",c.x);put("y",c.y);put("size",c.size);put("color",c.color);put("background",c.background);put("bold",c.bold);put("font",c.font);put("animation",c.animation);put("outline",c.outline)})}})
        put("stickers",JSONArray().apply {d.stickers.forEach {c->put(JSONObject().apply {put("id",c.id);put("uri",c.uri);put("start",c.startMs);put("end",c.endMs);put("x",c.x);put("y",c.y);put("scale",c.scale)})}})
    }.toString()
    private fun uri(value: String): Uri {require(value.length in 1..4096);return Uri.parse(value).also {require(it.scheme in listOf("content","file"))}}
    fun decode(text: String): VideoDocument {
        require(text.length<=1_000_000);val j=JSONObject(text);require(j.getInt("schema")==1)
        val a=j.getJSONArray("clips");require(a.length()<=40)
        val clips=(0 until a.length()).map {i ->val c=a.getJSONObject(i);val s=c.getJSONObject("style")
            fun f(key: String)=s.getDouble(key).toFloat()
            VideoClip(uri(c.getString("uri")),c.getString("name"),c.getLong("duration"),c.getLong("start"),c.getLong("end"),c.getString("id"),
                ClipStyle(f("speed"),f("volume"),s.getBoolean("mute"),f("brightness"),f("contrast"),f("saturation"),f("rotation"),s.getBoolean("mirror"),f("zoom"),f("x"),f("y"),f("endZoom"),f("endX"),f("endY"),s.getBoolean("animate"),f("left"),f("top"),f("right"),f("bottom"),s.getLong("fade"),VideoTransition.valueOf(s.getString("transition"))),c.getBoolean("image"),c.getInt("track"),c.getLong("offset"))}
        val ca=j.getJSONArray("captions");require(ca.length()<=80)
        val captions=(0 until ca.length()).map {i->val c=ca.getJSONObject(i);VideoCaption(c.getString("id"),c.getString("text"),c.getLong("start"),c.getLong("end"),c.getDouble("x").toFloat(),c.getDouble("y").toFloat(),c.getDouble("size").toFloat(),c.getInt("color"),c.getBoolean("background"),c.getBoolean("bold"),c.getString("font"),c.getBoolean("animation"),c.optBoolean("outline",true))}
        val sa=j.getJSONArray("stickers");require(sa.length()<=12)
        val stickers=(0 until sa.length()).map {i->val c=sa.getJSONObject(i);VideoSticker(c.getString("id"),uri(c.getString("uri")).toString(),c.getLong("start"),c.getLong("end"),c.getDouble("x").toFloat(),c.getDouble("y").toFloat(),c.getDouble("scale").toFloat())}
        val o=j.getJSONObject("options")
        return VideoDocument(j.getString("id"),j.getString("name"),clips,j.getString("title"),if(j.isNull("music"))null else uri(j.getString("music")),j.getDouble("musicVolume").toFloat(),if(j.isNull("voice"))null else uri(j.getString("voice")),j.getDouble("voiceVolume").toFloat(),j.getLong("voiceOffsetMs"),captions,stickers,VideoExportOptions(VideoOutput.valueOf(o.getString("output")),o.getInt("height"),o.getInt("fps"),o.getInt("bitrate"),o.getDouble("aspect").toFloat()),j.optLong("musicDurationMs"),j.optLong("voiceDurationMs"))
    }
}
