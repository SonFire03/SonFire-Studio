package fr.sonfire.studio

import android.content.Context
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableString
import android.text.style.*
import android.util.Pair
import androidx.media3.common.*
import androidx.media3.common.audio.*
import androidx.media3.common.util.Size
import androidx.media3.effect.*
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.nio.ByteBuffer
import kotlin.math.min

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun videoComposition(clips: List<VideoClip>,title: String="",music: Uri?=null): Composition = buildVideoComposition(null,VideoDocument(clips=clips,title=title,music=music,musicVolume=1f))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildVideoComposition(context: Context?,doc: VideoDocument,export: Boolean=false): Composition {
    require(doc.main.isNotEmpty())
    val audioOnly=export && doc.options.output==VideoOutput.AUDIO
    val placements=doc.placements
    data class Window(val clip: VideoClip,val start: Long,val end: Long)
    val windows=doc.main.mapIndexed {i,c ->Window(c,placements[i].startMs,placements[i].startMs+c.length)}
    val sequences=mutableListOf<EditedMediaItemSequence>()
    val videoWindows=mutableListOf<List<Window>>()
    fun item(c: VideoClip,start: Long): EditedMediaItem {
        val b=MediaItem.Builder().setUri(c.uri)
        if(c.image)b.setImageDurationMs(c.endMs-c.startMs) else b.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build())
        val effects=mutableListOf<Effect>();val audio=mutableListOf<AudioProcessor>();val s=c.style
        audio+=VideoGain(s.volume,c.length,s.fadeAudioMs)
        effects+=androidx.media3.effect.Crop(s.cropLeft*2-1,s.cropRight*2-1,1-s.cropBottom*2,1-s.cropTop*2)
        effects+=object: MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): Matrix {
                val t=if(s.animate) (presentationTimeUs/1000f/(c.endMs-c.startMs)).coerceIn(0f,1f) else 0f
                val z=s.zoom+(s.endZoom-s.zoom)*t;val x=s.x+(s.endX-s.x)*t;val y=s.y+(s.endY-s.y)*t
                val slide=if(s.transition==VideoTransition.SLIDE)(1-(presentationTimeUs/400_000f).coerceIn(0f,1f))*2 else 0f
                return Matrix().apply {val scale=if(c.track==1)1f else z;postScale(if(s.mirror)-scale else scale,scale);postRotate(s.rotation);if(c.track==0)postTranslate(x+slide,y)}
            }
        }
        effects+=Brightness(s.brightness);effects+=Contrast(s.contrast);effects+=HslAdjustment.Builder().adjustSaturation(s.saturation).build()
        if(s.transition==VideoTransition.BLACK) effects+=object: RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long,useHdr: Boolean): FloatArray {
                val ms=presentationTimeUs/1000f;val duration=(c.endMs-c.startMs).toFloat();val fade=min(400f,duration/3)
                val a=min(ms/fade,(duration-ms)/fade).coerceIn(0f,1f)
                return floatArrayOf(a,0f,0f,0f,0f,a,0f,0f,0f,0f,a,0f,0f,0f,0f,1f)
            }
        }
        val captions=doc.captions+if(doc.title.isNotBlank())listOf(VideoCaption(text=doc.title,endMs=doc.duration.coerceAtLeast(1),y=0f))else emptyList()
        val overlays=mutableListOf<TextureOverlay>()
        captions.filter {c.track==0 && it.text.isNotBlank() && it.endMs>start && it.startMs<start+c.length}.forEach {caption ->
            val text=SpannableString(caption.text).apply {
                setSpan(ForegroundColorSpan(caption.color),0,length,0)
                if(caption.background)setSpan(BackgroundColorSpan(android.graphics.Color.argb(160,0,0,0)),0,length,0)
                if(caption.outline)setSpan(LineBackgroundSpan {canvas,paint,left,_,_,baseline,_,chars,begin,end,_ ->
                    val edge=android.graphics.Paint(paint).apply {style=android.graphics.Paint.Style.STROKE;strokeWidth=5f;strokeJoin=android.graphics.Paint.Join.ROUND;color=android.graphics.Color.BLACK}
                    canvas.drawText(chars,begin,end,left.toFloat(),baseline.toFloat(),edge)
                },0,length,0)
                setSpan(StyleSpan(if(caption.bold)Typeface.BOLD else Typeface.NORMAL),0,length,0)
                setSpan(TypefaceSpan(when(caption.font){"serif"->"serif";"mono"->"monospace";else->"sans-serif"}),0,length,0)
            }
            overlays+=object: TextOverlay() {
                private val transparent=android.graphics.Bitmap.createBitmap(1,1,android.graphics.Bitmap.Config.ARGB_8888)
                private var raster: android.graphics.Bitmap?=null
                override fun getText(presentationTimeUs: Long)=text
                override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
                    val global=start+presentationTimeUs/1000/s.speed
                    if(global<caption.startMs || global>=caption.endMs){raster?.recycle();raster=null;return transparent}
                    raster?.let {return it}
                    val paint=android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {textSize=if(caption.text.length>300)70f else 100f;typeface=Typeface.create(when(caption.font){"serif"->"serif";"mono"->"monospace";else->"sans-serif"},if(caption.bold)Typeface.BOLD else Typeface.NORMAL)}
                    val width=kotlin.math.ceil(paint.measureText(caption.text).toDouble()).toInt().coerceIn(64,1024)
                    val layout=android.text.StaticLayout.Builder.obtain(text,0,text.length,paint,width).setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).build()
                    val result=android.graphics.Bitmap.createBitmap(width+10,layout.height+10,android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas=android.graphics.Canvas(result);canvas.translate(5f,5f);layout.draw(canvas);raster=result;return result
                }
                override fun release(){super.release();raster?.recycle();transparent.recycle();raster=null}
                override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                    val global=start+presentationTimeUs/1000/s.speed
                    val alpha=if(global<caption.startMs || global>=caption.endMs)0f else if(caption.animation)min((global-caption.startMs)/200f,(caption.endMs-global)/200f).coerceIn(0f,1f) else 1f
                    return StaticOverlaySettings.Builder().setBackgroundFrameAnchor(caption.x,caption.y).setScale(caption.size,caption.size).setAlphaScale(alpha).build()
                }
            }
        }
        if(context!=null) doc.stickers.filter {c.track==0 && it.endMs>start && it.startMs<start+c.length}.forEach {sticker ->
            val base=BitmapOverlay.createStaticBitmapOverlay(context,Uri.parse(sticker.uri),StaticOverlaySettings.Builder().build())
            overlays+=object: BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long)=base.getBitmap(presentationTimeUs)
                override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                    val t=start+presentationTimeUs/1000/s.speed
                    return StaticOverlaySettings.Builder().setBackgroundFrameAnchor(sticker.x,sticker.y).setScale(sticker.scale,sticker.scale).setAlphaScale(if(t>=sticker.startMs && t<sticker.endMs)1f else 0f).build()
                }
                override fun release() {base.release();super.release()}
            }
        }
        if(overlays.isNotEmpty())effects+=OverlayEffect(overlays)
        if(doc.options.aspect>0)effects+=Presentation.createForAspectRatio(doc.options.aspect,Presentation.LAYOUT_SCALE_TO_FIT)
        if(export && !audioOnly)effects+=Presentation.createForHeight(if(doc.options.output==VideoOutput.GIF) 320 else doc.options.height)
        return EditedMediaItem.Builder(b.build()).setDurationUs((if(c.image)c.endMs-c.startMs else c.durationMs)*1000).setRemoveAudio(c.image || s.mute || (export && doc.options.output==VideoOutput.GIF))
            .setRemoveVideo(audioOnly).setSpeed(object: SpeedProvider {
                override fun getSpeed(timeUs: Long)=s.speed
                override fun getNextSpeedChangeTimeUs(timeUs: Long)=C.TIME_UNSET
            }).setFrameRate(doc.options.fps).setEffects(Effects(audio,effects)).build()
    }
    val dissolve=windows.any {it.clip.style.transition==VideoTransition.DISSOLVE}
    if(dissolve) {
        for(parity in 0..1) {
            val group=windows.filterIndexed {i,_->i%2==parity}
            if(group.isEmpty())continue
            val builder=EditedMediaItemSequence.Builder(if(audioOnly)setOf(C.TRACK_TYPE_AUDIO)else setOf(C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_VIDEO))
            var end=0L
            group.forEach {w ->if(w.start>end)builder.addGap((w.start-end)*1000);if(audioOnly && w.clip.image)builder.addGap(w.clip.length*1000)else builder.addItem(item(w.clip,w.start));end=w.end}
            sequences+=builder.build();videoWindows+=group
        }
    } else {
        val sequence=EditedMediaItemSequence.Builder(if(audioOnly)setOf(C.TRACK_TYPE_AUDIO)else setOf(C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_VIDEO))
        windows.forEach {w ->if(audioOnly && w.clip.image)sequence.addGap(w.clip.length*1000)else sequence.addItem(item(w.clip,w.start))}
        sequences+=sequence.build();videoWindows+=windows
    }
    doc.clips.filter {it.track==1 && (!audioOnly || !it.image) && it.offsetMs<doc.duration-100}.forEach {original ->
        val c=original.copy(endMs=minOf(original.endMs,original.startMs+((doc.duration-original.offsetMs)*original.style.speed).toLong()))
        val builder=EditedMediaItemSequence.Builder(if(audioOnly)setOf(C.TRACK_TYPE_AUDIO)else setOf(C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_VIDEO))
        if(c.offsetMs>0)builder.addGap(c.offsetMs*1000)
        builder.addItem(item(c,c.offsetMs));sequences.add(0,builder.build());videoWindows.add(0,listOf(Window(c,c.offsetMs,c.offsetMs+c.length)))
    }
    fun audio(uri: Uri?,volume: Float,offset: Long,loop: Boolean) {
        if(uri==null || volume==0f || offset>=doc.duration)return
        val b=EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if(offset>0)b.addGap(offset*1000)
        val sourceDuration=(if(uri==doc.music)doc.musicDurationMs else doc.voiceDurationMs).takeIf {it>0} ?: context?.let {ctx ->android.media.MediaMetadataRetriever().let {m ->try {m.setDataSource(ctx,uri);m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()}finally{m.release()}}}
        val audioItem=EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(doc.duration-offset).build()).build()).setRemoveVideo(true).setEffects(Effects(listOf(VideoGain(volume,doc.duration,0)),emptyList()))
        if(sourceDuration!=null)audioItem.setDurationUs(sourceDuration*1000)
        b.addItem(audioItem.build())
        sequences+=b.setIsLooping(loop).build()
    }
    audio(doc.music,doc.musicVolume,0,true);audio(doc.voice,doc.voiceVolume,doc.voiceOffsetMs,false)
    val builder=Composition.Builder(sequences).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    // The compositor can request a size before every input has registered. Never
    // index its partial inputSizes list by a composition sequence id.
    val fixedSize=if(!audioOnly && videoWindows.size>1 && context!=null) {
        val base=doc.main.first()
        val dimensions=if(base.image) {
            val options=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
            context.contentResolver.openInputStream(base.uri)?.use {android.graphics.BitmapFactory.decodeStream(it,null,options)}
            options.outWidth to options.outHeight
        } else android.media.MediaMetadataRetriever().let {m ->try {
            m.setDataSource(context,base.uri)
            val w=m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h=m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation=m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if(rotation%180!=0)h to w else w to h
        }finally{m.release()}}
        val ratio=if(doc.options.aspect>0)doc.options.aspect else if(dimensions.first>0 && dimensions.second>0)dimensions.first.toFloat()*(base.style.cropRight-base.style.cropLeft)/(dimensions.second*(base.style.cropBottom-base.style.cropTop)) else 16f/9
        val height=if(export) {if(doc.options.output==VideoOutput.GIF)320 else doc.options.height} else 720
        Size(((height*ratio).toInt()/2*2).coerceAtLeast(2),height)
    } else null
    if(!audioOnly && videoWindows.size>1) builder.setVideoCompositorSettings(object: VideoCompositorSettings {
        override fun getOutputSize(inputSizes: List<Size>): Size = fixedSize ?: inputSizes.firstOrNull() ?: Size(1280,720)
        override fun getOverlaySettings(inputId: Int,presentationTimeUs: Long): OverlaySettings {
            val t=presentationTimeUs/1000
            val window=videoWindows.getOrNull(inputId)?.firstOrNull {t>=it.start && t<it.end}
            val overlay=window?.clip?.track==1
            var alpha=if(window==null)0f else 1f
            val mainTop=videoWindows.indexOfFirst {it.firstOrNull()?.clip?.track==0}
            if(window!=null && !overlay && inputId==mainTop) {
                val index=windows.indexOf(window);val previous=windows.getOrNull(index-1);val next=windows.getOrNull(index+1)
                if(window.clip.style.transition==VideoTransition.DISSOLVE && previous!=null && previous.end>window.start)alpha=((t-window.start).toFloat()/(previous.end-window.start)).coerceIn(0f,1f)
                if(next!=null && next.clip.style.transition==VideoTransition.DISSOLVE && window.end>next.start)alpha=min(alpha,((window.end-t).toFloat()/(window.end-next.start)).coerceIn(0f,1f))
            }
            return StaticOverlaySettings.Builder().setAlphaScale(alpha).apply {
                if(overlay && window!=null) {
                    val s=window.clip.style;val f=if(s.animate)((t-window.start).toFloat()/window.clip.length).coerceIn(0f,1f)else 0f
                    val z=.35f*(s.zoom+(s.endZoom-s.zoom)*f)
                    setScale(z,z).setBackgroundFrameAnchor(s.x+(s.endX-s.x)*f,s.y+(s.endY-s.y)*f)
                }
            }.build()
        }
    })
    return builder.build()
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoGain(private val gain: Float,private val durationMs: Long,private val fadeMs: Long): BaseAudioProcessor() {
    private var frames=0L
    override fun onConfigure(input: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if(input.encoding!=C.ENCODING_PCM_16BIT)throw AudioProcessor.UnhandledAudioFormatException(input)
        return input
    }
    override fun onFlush(){frames=0}
    override fun queueInput(inputBuffer: ByteBuffer) {
        val out=replaceOutputBuffer(inputBuffer.remaining())
        val frameCount=inputBuffer.remaining()/2/inputAudioFormat.channelCount
        repeat(frameCount) {
            val t=frames*1000.0/inputAudioFormat.sampleRate
            val fadeLength=minOf(fadeMs.toDouble(),durationMs/2.0)
            val fade=if(fadeLength>0)min(t/fadeLength,(durationMs-t)/fadeLength).coerceIn(0.0,1.0).toFloat()else 1f
            repeat(inputAudioFormat.channelCount) {out.putShort((inputBuffer.short*gain*fade).toInt().coerceIn(-32768,32767).toShort())};frames++
        }
        out.flip()
    }
}
