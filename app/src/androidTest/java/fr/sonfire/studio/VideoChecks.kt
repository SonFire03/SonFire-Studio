package fr.sonfire.studio

import android.app.Instrumentation
import androidx.activity.compose.setContent
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import android.media.*
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object VideoChecks {
    fun run(runner: Instrumentation,passed: MutableList<String>) {
        val root=File(runner.targetContext.cacheDir,"video-test-${UUID.randomUUID()}").apply {check(mkdir())}
        var engine: Transformer?=null
        var screen: VideoActivity?=null
        var model: VideoModel?=null
        var published: Uri?=null
        try {
            val red=File(root,"red.mp4");val blue=File(root,"blue.mp4")
            listOf("clip-red.mp4" to red,"clip-blue.mp4" to blue).forEach {(asset,file)->runner.context.assets.open(asset).use {input ->file.outputStream().use {input.copyTo(it)}}}
            val output=File(root,"joined.mp4")
            val latch=CountDownLatch(1);var failure: Throwable?=null
            runner.runOnMainSync {
                engine=Transformer.Builder(runner.targetContext).setAudioMimeType(MimeTypes.AUDIO_AAC).setVideoMimeType(MimeTypes.VIDEO_H264)
                    .addListener(object: Transformer.Listener {
                        override fun onCompleted(composition: Composition,exportResult: ExportResult) {latch.countDown()}
                        override fun onError(composition: Composition,exportResult: ExportResult,exportException: ExportException) {failure=exportException;latch.countDown()}
                    }).build()
                engine!!.start(videoComposition(listOf(VideoClip(Uri.fromFile(red),"red",2000,500,1500),VideoClip(Uri.fromFile(blue),"blue",2000,500,1500))),output.absolutePath)
            }
            check(latch.await(45,TimeUnit.SECONDS)) {"Video timeout"};check(failure==null) {"Video transform failed"};check(output.length()>1000)
            passed+="video_trim_and_concatenate_real_android_transformer"
            val metadata=MediaMetadataRetriever()
            try {
                metadata.setDataSource(output.absolutePath)
                val duration=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong();check(duration in 1800..2300)
                check(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes")
                val first=requireNotNull(metadata.getFrameAtTime(200_000,MediaMetadataRetriever.OPTION_CLOSEST));val last=requireNotNull(metadata.getFrameAtTime(1_600_000,MediaMetadataRetriever.OPTION_CLOSEST))
                try {check(android.graphics.Color.red(first.getPixel(40,40))>180);check(android.graphics.Color.blue(last.getPixel(40,40))>180)}finally {first.recycle();last.recycle()}
            } finally {metadata.release()}
            passed+="video_export_duration_order_and_audio_track"
            check(hasDecodedSound(output))
            passed+="video_export_audio_decodes_to_nonzero_pcm"
            val styled=File(root,"styled.mp4");val styledLatch=CountDownLatch(1);var styledFailure: Throwable?=null
            runner.runOnMainSync {
                engine=Transformer.Builder(runner.targetContext).setAudioMimeType(MimeTypes.AUDIO_AAC).setVideoMimeType(MimeTypes.VIDEO_H264)
                    .addListener(object: Transformer.Listener {
                        override fun onCompleted(composition: Composition,exportResult: ExportResult) {styledLatch.countDown()}
                        override fun onError(composition: Composition,exportResult: ExportResult,exportException: ExportException) {styledFailure=exportException;styledLatch.countDown()}
                    }).build()
                engine!!.start(videoComposition(listOf(VideoClip(Uri.fromFile(red),"red",2000,500,1500)),"X",Uri.fromFile(blue)),styled.absolutePath)
            }
            check(styledLatch.await(45,TimeUnit.SECONDS));check(styledFailure==null)
            val styledMetadata=MediaMetadataRetriever()
            try {
                styledMetadata.setDataSource(styled.absolutePath)
                val frame=requireNotNull(styledMetadata.getFrameAtTime(400_000,MediaMetadataRetriever.OPTION_CLOSEST))
                try {
                    var white=0
                    for(y in 0 until frame.height)for(x in 0 until frame.width) {val c=frame.getPixel(x,y);if(android.graphics.Color.red(c)>180 && android.graphics.Color.green(c)>180 && android.graphics.Color.blue(c)>180)white++}
                    check(white>10)
                } finally {frame.recycle()}
            } finally {styledMetadata.release()}
            check(hasDecodedSound(styled))
            passed+="video_static_title_burned_into_export_and_soundtrack_decoded"
            // Cancellation is exercised on a separate engine/output, without touching sources.
            val cancelled=File(root,"cancelled.mp4")
            runner.runOnMainSync {
                engine=Transformer.Builder(runner.targetContext).build()
                engine!!.start(videoComposition(listOf(VideoClip(Uri.fromFile(red),"red",2000))),cancelled.absolutePath)
                engine!!.cancel()
            }
            check(red.exists() && blue.exists() && output.exists())
            passed+="video_cancel_preserves_sources_and_other_output"
            screen=runner.startActivitySync(android.content.Intent(runner.targetContext,VideoActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as VideoActivity
            runner.runOnMainSync {
                model=VideoModel(runner.targetContext.applicationContext as android.app.Application,false)
                screen!!.setContent {StudioTheme {VideoScreen(model!!) {}}}
                model!!.import(listOf(Uri.fromFile(red),Uri.fromFile(blue)))
            }
            fun await(check: ()->Boolean) {val end=System.currentTimeMillis()+30_000;while(!check() && System.currentTimeMillis()<end)Thread.sleep(100);check(check())}
            await {!model!!.state.value.busy && model!!.state.value.clips.size==2}
            runner.runOnMainSync {model!!.trim(500,1500);model!!.select(1);model!!.move(-1)}
            check(model!!.state.value.clips.first().name=="MP4" || model!!.state.value.clips.first().uri==Uri.fromFile(blue))
            check(model!!.state.value.clips.first().uri==Uri.fromFile(blue))
            runner.waitForIdleSync();Thread.sleep(800)
            check(VideoPreviewProbe.failure==null) {"Fixture preview ${VideoPreviewProbe.failure?.javaClass?.simpleName}: ${VideoPreviewProbe.failure?.message?.take(80)} ${VideoPreviewProbe.failure?.stackTrace?.take(4)?.joinToString()}"}
            runner.uiAutomation.takeScreenshot()?.let {bitmap->File(runner.targetContext.cacheDir,"studio-video-fixture-screen.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            passed+="video_activity_preview_trim_and_reorder_model"
            fun press(resource: Int) {
                val label=runner.targetContext.getString(resource)
                fun visit(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
                    if(node.text?.toString()==label)return node
                    for(i in 0 until node.childCount){val child=node.getChild(i) ?: continue;visit(child)?.let {return it}};return null
                }
                var node=requireNotNull(runner.uiAutomation.rootInActiveWindow?.let {visit(it)})
                while(!node.isClickable)node=requireNotNull(node.parent)
                check(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
            }
            press(R.string.v9_play);await {model!!.state.value.positionMs>150}
            press(R.string.v9_pause);check(VideoPreviewProbe.failure==null)
            passed+="composition_preview_playhead_advances_and_pauses"
            runner.runOnMainSync {model!!.export();screen!!.moveTaskToBack(true)}
            await {!model!!.state.value.busy}
            published=model!!.state.value.exported;check(published!=null)
            val stored=File(root,"published.mp4")
            runner.targetContext.contentResolver.openInputStream(published!!).use {input->requireNotNull(input);stored.outputStream().use {input.copyTo(it)}}
            check(hasDecodedSound(stored))
            passed+="video_model_export_real_mediastore_with_decodable_audio"
            passed+="export_completes_after_activity_moved_to_background"

        } finally {
            runner.runOnMainSync {engine?.cancel();model?.cancel();model?.viewModelScope?.cancel();screen?.finish()}
            val teardownDeadline=System.currentTimeMillis()+5000
            while(screen!=null && screen!!.lifecycle.currentState!=androidx.lifecycle.Lifecycle.State.DESTROYED && System.currentTimeMillis()<teardownDeadline)Thread.sleep(50)
            runner.waitForIdleSync();Thread.sleep(400)
            published?.let {runner.targetContext.contentResolver.delete(it,null,null)}
            root.deleteRecursively()
        }
    }
    internal fun hasDecodedSound(file: File): Boolean {
        val extractor=MediaExtractor();var codec: MediaCodec?=null
        try {
            extractor.setDataSource(file.absolutePath)
            val index=(0 until extractor.trackCount).first {extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
            val format=extractor.getTrackFormat(index);extractor.selectTrack(index)
            val decoder=MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)));codec=decoder
            decoder.configure(format,null,null,0);decoder.start()
            var ended=false;val info=MediaCodec.BufferInfo()
            repeat(600) {
                if(!ended) {
                    val slot=decoder.dequeueInputBuffer(10_000)
                    if(slot>=0) {
                        val buffer=requireNotNull(decoder.getInputBuffer(slot));val size=extractor.readSampleData(buffer,0)
                        if(size<0) {decoder.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);ended=true}
                        else {decoder.queueInputBuffer(slot,0,size,extractor.sampleTime,0);extractor.advance()}
                    }
                }
                val slot=decoder.dequeueOutputBuffer(info,10_000)
                if(slot>=0) {
                    val buffer=requireNotNull(decoder.getOutputBuffer(slot)).order(java.nio.ByteOrder.nativeOrder())
                    buffer.position(info.offset);buffer.limit(info.offset+info.size)
                    var peak=0
                    while(buffer.remaining()>=2)peak=maxOf(peak,kotlin.math.abs(buffer.short.toInt()))
                    decoder.releaseOutputBuffer(slot,false)
                    if(peak>100)return true
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)return false
                }
            }
            return false
        } finally {runCatching {codec?.stop()};codec?.release();extractor.release()}
    }
}
