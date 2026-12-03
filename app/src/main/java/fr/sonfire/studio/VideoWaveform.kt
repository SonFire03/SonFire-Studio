package fr.sonfire.studio

import android.content.Context
import android.media.*
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

internal object VideoWaveform {
    suspend fun read(context: Context,uri: Uri): List<Float> {
        val extractor=MediaExtractor();var codec: MediaCodec?=null
        try {
            extractor.setDataSource(context,uri,null)
            val track=(0 until extractor.trackCount).firstOrNull {extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true} ?: return emptyList()
            val format=extractor.getTrackFormat(track);extractor.selectTrack(track)
            val decoder=MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)));codec=decoder
            decoder.configure(format,null,null,0);decoder.start()
            val peaks=mutableListOf<Float>();val info=MediaCodec.BufferInfo();var ended=false;var current=-1;var peak=0
            val deadline=android.os.SystemClock.elapsedRealtime()+20_000
            while(android.os.SystemClock.elapsedRealtime()<deadline) {
                currentCoroutineContext().ensureActive()
                if(!ended){val slot=decoder.dequeueInputBuffer(5000);if(slot>=0){val buffer=requireNotNull(decoder.getInputBuffer(slot));val n=extractor.readSampleData(buffer,0);if(n<0 || extractor.sampleTime>=60_000_000){decoder.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);ended=true}else{decoder.queueInputBuffer(slot,0,n,extractor.sampleTime,0);extractor.advance()}}}
                val slot=decoder.dequeueOutputBuffer(info,5000)
                if(slot>=0){
                    val bucket=(info.presentationTimeUs/500_000).toInt().coerceIn(0,119)
                    if(current>=0 && bucket!=current){peaks+=peak/32768f;peak=0};current=bucket
                    val buffer=requireNotNull(decoder.getOutputBuffer(slot)).order(java.nio.ByteOrder.nativeOrder());buffer.position(info.offset);buffer.limit(info.offset+info.size)
                    while(buffer.remaining()>=2)peak=maxOf(peak,abs(buffer.short.toInt()))
                    decoder.releaseOutputBuffer(slot,false)
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)break
                }
            }
            if(current>=0)peaks+=peak/32768f
            return peaks
        }finally{runCatching {codec?.stop()};codec?.release();extractor.release()}
    }
}
