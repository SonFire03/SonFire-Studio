package fr.sonfire.studio

import java.util.UUID
import kotlin.math.roundToLong

internal enum class VideoTransition { CUT, BLACK, DISSOLVE, SLIDE }
internal enum class VideoOutput { MP4, AUDIO, GIF }
internal data class ClipStyle(
    val speed: Float=1f,val volume: Float=1f,val mute: Boolean=false,val brightness: Float=0f,val contrast: Float=0f,val saturation: Float=0f,
    val rotation: Float=0f,val mirror: Boolean=false,val zoom: Float=1f,val x: Float=0f,val y: Float=0f,
    val endZoom: Float=1f,val endX: Float=0f,val endY: Float=0f,val animate: Boolean=false,
    val cropLeft: Float=0f,val cropTop: Float=0f,val cropRight: Float=1f,val cropBottom: Float=1f,
    val fadeAudioMs: Long=0,val transition: VideoTransition=VideoTransition.CUT
) {
    init {
        require(listOf(speed,volume,brightness,contrast,saturation,rotation,zoom,x,y,endZoom,endX,endY,cropLeft,cropTop,cropRight,cropBottom).all {it.isFinite()})
        require(speed in .25f..4f && volume in 0f..2f && brightness in -1f..1f && contrast in -0.9f..0.9f && saturation in -100f..100f)
        require(rotation in -180f..180f && zoom in .2f..4f && endZoom in .2f..4f && listOf(x,y,endX,endY).all {it in -1f..1f})
        require(cropLeft in 0f..1f && cropTop in 0f..1f && cropRight in 0f..1f && cropBottom in 0f..1f && cropRight-cropLeft>=.05f && cropBottom-cropTop>=.05f && fadeAudioMs in 0..5000)
    }
    fun duration(start: Long,end: Long)=((end-start)/speed.toDouble()).roundToLong().coerceAtLeast(1)
}
internal data class VideoCaption(val id: String=UUID.randomUUID().toString(),val text: String,val startMs: Long=0,val endMs: Long=3000,
    val x: Float=0f,val y: Float=-.65f,val size: Float=.5f,val color: Int=-1,val background: Boolean=true,val bold: Boolean=true,
    val font: String="sans",val animation: Boolean=false,val outline: Boolean=true) {
    init {require(id.matches(Regex("[a-f0-9-]{36}")) && text.length<=500 && startMs>=0 && endMs>startMs && endMs<=86_400_000 && x in -1f..1f && y in -1f..1f && size in .1f..2f && font in listOf("sans","serif","mono"))}
}
internal data class VideoSticker(val id: String=UUID.randomUUID().toString(),val uri: String,val startMs: Long=0,val endMs: Long=3000,val x: Float=.65f,val y: Float=.65f,val scale: Float=.25f) {
    init {require(id.matches(Regex("[a-f0-9-]{36}")) && uri.length in 1..4096 && startMs>=0 && endMs>startMs && endMs<=86_400_000 && x in -1f..1f && y in -1f..1f && scale in .05f..1f)}
}
internal data class VideoExportOptions(val output: VideoOutput=VideoOutput.MP4,val height: Int=720,val fps: Int=30,val bitrate: Int=6_000_000,val aspect: Float=0f) {
    init {require(height in listOf(480,720,1080,2160) && fps in listOf(24,30,60) && bitrate in 1_000_000..40_000_000 && aspect in listOf(0f,16f/9,9f/16,1f))}
}
internal data class VideoPlacement(val startMs: Long,val durationMs: Long,val track: Int=0)
internal object VideoTiming {
    fun place(durations: List<Long>,transitions: List<VideoTransition>): List<VideoPlacement> {
        var end=0L
        return durations.mapIndexed {i,d ->
            require(d>0)
            val overlap=if(i>0 && transitions.getOrNull(i)==VideoTransition.DISSOLVE) minOf(400,d/3,durations[i-1]/3) else 0
            val start=(end-overlap).coerceAtLeast(0);end=start+d;VideoPlacement(start,d)
        }
    }
    fun split(start: Long,end: Long,at: Long): Pair<LongRange,LongRange>? = if(at-start>=100 && end-at>=100) (start until at) to (at until end) else null
    fun estimateBytes(durationMs: Long,bitrate: Int)=durationMs/1000.0*(bitrate+192_000)/8
}
