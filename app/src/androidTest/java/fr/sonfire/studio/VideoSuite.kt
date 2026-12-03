package fr.sonfire.studio

import android.app.Instrumentation
import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object VideoSuite {
    fun run(runner: Instrumentation) {
        val passed=mutableListOf<String>();var code=0;var result=Bundle()
        val root=File(runner.targetContext.cacheDir,"advanced-video-${UUID.randomUUID()}").apply {check(mkdir())}
        var engine: Transformer?=null
        val store=VideoStore(runner.targetContext);var ownDocument: String?=null
        try {
            check(!VideoExports.state.value.running && !VideoExports.state.value.retry)
            VideoChecks.run(runner,passed)
            val red=File(root,"red.mp4");val blue=File(root,"blue.mp4")
            listOf("clip-red.mp4" to red,"clip-blue.mp4" to blue).forEach {(asset,target)->runner.context.assets.open(asset).use {input->target.outputStream().use {input.copyTo(it)}}}
            val a=VideoClip(Uri.fromFile(red),"Fixture rouge",2000);val b=VideoClip(Uri.fromFile(blue),"Fixture bleue",2000)
            fun render(doc: VideoDocument,name: String): File {
                val out=File(root,name);val latch=CountDownLatch(1);var error: ExportException?=null
                runner.runOnMainSync {
                    val builder=Transformer.Builder(runner.targetContext).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    if(doc.options.output!=VideoOutput.AUDIO)builder.setVideoMimeType(MimeTypes.VIDEO_H264)
                    engine=builder.addListener(object: Transformer.Listener {
                        override fun onCompleted(composition: Composition,exportResult: ExportResult){latch.countDown()}
                        override fun onError(composition: Composition,exportResult: ExportResult,exportException: ExportException){error=exportException;latch.countDown()}
                    }).build()
                    engine!!.start(buildVideoComposition(runner.targetContext,doc,true),out.absolutePath)
                }
                check(latch.await(45,TimeUnit.SECONDS)){"Transform timeout"};check(error==null){"Engine code ${error?.errorCode}: ${error?.cause?.javaClass?.simpleName}: ${error?.cause?.cause?.message?.take(180)}"}
                return out
            }
            val caption=VideoCaption(text="X",startMs=500,endMs=1500,animation=true)
            val original=VideoDocument(name="Fixture vidéo",clips=listOf(a.copy(style=ClipStyle(speed=2f,volume=.5f,animate=true,endZoom=1.4f)),b),music=Uri.fromFile(blue),captions=listOf(caption))
            check(VideoJson.decode(VideoJson.encode(original))==original)
            val before=store.list().map {it.id}.toSet();store.save(original);ownDocument=original.id
            check(store.list().first {it.id==original.id}==original);store.delete(original.id);ownDocument=null
            check(store.list().map {it.id}.toSet()==before)
            passed+="video_project_atomic_roundtrip_and_existing_documents_preserved"
            val speed=render(VideoDocument(clips=listOf(a.copy(style=ClipStyle(speed=2f)))),"speed.mp4")
            val meta=MediaMetadataRetriever()
            try{meta.setDataSource(speed.absolutePath);check(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() in 850..1250)}finally{meta.release()}
            check(VideoChecks.hasDecodedSound(speed));passed+="speed_export_duration_and_audio"
            val cross=render(VideoDocument(clips=listOf(a.copy(endMs=1000),b.copy(endMs=1000,style=ClipStyle(transition=VideoTransition.DISSOLVE)))),"dissolve.mp4")
            val m=MediaMetadataRetriever()
            try {
                m.setDataSource(cross.absolutePath);val frame=requireNotNull(m.getFrameAtTime(800_000,MediaMetadataRetriever.OPTION_CLOSEST))
                try{val pixel=frame.getPixel(frame.width/2,frame.height/2);check(android.graphics.Color.red(pixel)>25 && android.graphics.Color.blue(pixel)>25)}finally{frame.recycle()}
            }finally{m.release()}
            passed+="dissolve_contains_both_sources_in_overlap"
            val pipDoc=VideoDocument(clips=listOf(a,b.copy(track=1,offsetMs=500,endMs=1000,style=ClipStyle(x=.6f,y=-.6f))))
            val settings=buildVideoComposition(runner.targetContext,pipDoc,true).videoCompositorSettings
            val partial=settings.getOutputSize(listOf(androidx.media3.common.util.Size(16,16)))
            val complete=settings.getOutputSize(listOf(androidx.media3.common.util.Size(16,16),androidx.media3.common.util.Size(160,120)))
            check(partial==complete && partial.width==960 && partial.height==720)
            passed+="compositor_size_stable_before_all_inputs_register"
            val pip=render(pipDoc,"pip.mp4")
            val pm=MediaMetadataRetriever()
            try{pm.setDataSource(pip.absolutePath);val frame=requireNotNull(pm.getFrameAtTime(800_000,MediaMetadataRetriever.OPTION_CLOSEST));try{
                val corner=frame.getPixel((frame.width*.8).toInt(),(frame.height*.8).toInt());val base=frame.getPixel((frame.width*.1).toInt(),(frame.height*.1).toInt());check(android.graphics.Color.blue(corner)>150 && android.graphics.Color.red(base)>150)
            }finally{frame.recycle()}}finally{pm.release()}
            passed+="picture_in_picture_overlay_and_base_pixels"
            val audio=render(VideoDocument(clips=listOf(a),music=Uri.fromFile(blue),options=VideoExportOptions(output=VideoOutput.AUDIO)),"audio.m4a")
            check(VideoChecks.hasDecodedSound(audio));val am=MediaMetadataRetriever();try{am.setDataSource(audio.absolutePath);check(am.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)!="yes")}finally{am.release()}
            passed+="audio_only_m4a_contains_sound_without_video"
            val peaks=runBlocking {VideoWaveform.read(runner.targetContext,Uri.fromFile(red))};check(peaks.isNotEmpty() && peaks.any {it>.01f});passed+="waveform_decoded_from_fixture_audio"
            val gif=File(root,"animated.gif");runBlocking {VideoGif.write(cross,gif)}
            @Suppress("DEPRECATION") val movie=requireNotNull(android.graphics.Movie.decodeFile(gif.absolutePath))
            check(movie.duration()>0 && movie.width()==320)
            passed+="gif89a_export_is_decodable_animation"
            val photo=File(root,"photo.png")
            val image=android.graphics.Bitmap.createBitmap(160,120,android.graphics.Bitmap.Config.ARGB_8888)
            for(y in 0 until 120)for(x in 0 until 160)image.setPixel(x,y,if(x<80)android.graphics.Color.YELLOW else android.graphics.Color.GREEN)
            photo.outputStream().use {image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
            val still=VideoClip(Uri.fromFile(photo),"Fixture photo",1000,image=true)
            val photoVideo=render(VideoDocument(clips=listOf(still.copy(style=ClipStyle(mirror=true)))),"photo.mp4")
            val im=MediaMetadataRetriever();try{im.setDataSource(photoVideo.absolutePath);val frame=requireNotNull(im.getFrameAtTime(400_000,MediaMetadataRetriever.OPTION_CLOSEST));try{check(android.graphics.Color.red(frame.getPixel(frame.width/4,frame.height/2))<40 && android.graphics.Color.green(frame.getPixel(frame.width/4,frame.height/2))>180)}finally{frame.recycle()}}finally{im.release()}
            passed+="photo_clip_and_horizontal_mirror_export"
            val photoAudio=render(VideoDocument(clips=listOf(still),music=Uri.fromFile(blue),options=VideoExportOptions(output=VideoOutput.AUDIO)),"photo-audio.m4a")
            check(VideoChecks.hasDecodedSound(photoAudio));passed+="photo_sequence_audio_only_with_music"
            val timed=render(VideoDocument(clips=listOf(a),captions=listOf(VideoCaption(text="X",startMs=500,endMs=1400,outline=true))),"timed.mp4")
            val tm=MediaMetadataRetriever();try{tm.setDataSource(timed.absolutePath)
                fun white(time: Long): Int {val f=requireNotNull(tm.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST));try{var count=0;for(y in 0 until f.height)for(x in 0 until f.width){val pixel=f.getPixel(x,y);if(android.graphics.Color.red(pixel)>180 && android.graphics.Color.green(pixel)>180 && android.graphics.Color.blue(pixel)>180)count++};return count}finally{f.recycle()}}
                check(white(200_000)==0 && white(900_000)>10 && white(1_800_000)==0)
            }finally{tm.release()}
            passed+="caption_only_visible_in_selected_time_interval"
            val animated=render(VideoDocument(clips=listOf(a.copy(style=ClipStyle(zoom=.5f,endZoom=1f,animate=true)))),"animated.mp4")
            val an=MediaMetadataRetriever();try{an.setDataSource(animated.absolutePath);val first=requireNotNull(an.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST));val last=requireNotNull(an.getFrameAtTime(1_800_000,MediaMetadataRetriever.OPTION_CLOSEST));try{check(android.graphics.Color.red(first.getPixel(40,40))<40 && android.graphics.Color.red(last.getPixel(40,40))>180)}finally{first.recycle();last.recycle()}}finally{an.release()}
            passed+="two_keyframe_zoom_changes_exported_pixels_over_time"
            val black=render(VideoDocument(clips=listOf(a.copy(style=ClipStyle(transition=VideoTransition.BLACK)))),"black.mp4")
            val bm=MediaMetadataRetriever();try{bm.setDataSource(black.absolutePath);val first=requireNotNull(bm.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST));val middle=requireNotNull(bm.getFrameAtTime(1_000_000,MediaMetadataRetriever.OPTION_CLOSEST));try{check(android.graphics.Color.red(first.getPixel(40,40))<80 && android.graphics.Color.red(middle.getPixel(40,40))>180)}finally{first.recycle();middle.recycle()}}finally{bm.release()}
            passed+="fade_to_black_changes_boundary_pixels"
            val holder=runner.startActivitySync(android.content.Intent(runner.targetContext,VideoActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                val cancelledDoc=VideoDocument(clips=List(16){a.copy(id=UUID.randomUUID().toString())},options=VideoExportOptions(height=1080))
                runner.runOnMainSync {VideoExports.start(runner.targetContext,cancelledDoc);VideoExports.cancel(runner.targetContext)}
                val deadline=System.currentTimeMillis()+15_000
                while(VideoExports.state.value.running && System.currentTimeMillis()<deadline)Thread.sleep(50)
                check(!VideoExports.state.value.running && VideoExports.state.value.message==R.string.video_cancelled && red.exists() && blue.exists() && cross.exists())
            }finally{runner.runOnMainSync{holder.finish()}}
            passed+="foreground_service_cancel_preserves_sources_and_prior_outputs"
            result=Bundle().apply {putString("stream","PASS ${passed.size} video checks\n"+passed.joinToString("\n")+"\n")}
        }catch(t: Throwable){code=1;result=Bundle().apply {putString("stream","FAIL ${t.javaClass.simpleName} after ${passed.size} video checks\n"+passed.joinToString("\n")+"\n"+t.stackTrace.firstOrNull {it.className.contains("VideoSuite")}+"\n"+(t.message?.takeIf {it.startsWith("Fixture preview") || it.startsWith("Engine code") || it=="Transform timeout"} ?: "")+"\n")}}
        finally {runner.runOnMainSync{engine?.cancel()};ownDocument?.let {store.delete(it)};root.deleteRecursively()}
        runner.finish(code,result)
    }
}
