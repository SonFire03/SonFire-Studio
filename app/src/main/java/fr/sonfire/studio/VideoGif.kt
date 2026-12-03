package fr.sonfire.studio

import android.media.MediaMetadataRetriever
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.OutputStream

/** RGB332 GIF89a, bounded frame memory. Literal LZW blocks reset before dictionary growth. */
internal object VideoGif {
    suspend fun write(source: File,target: File) {
        val m=MediaMetadataRetriever()
        try {
            m.setDataSource(source.absolutePath);val duration=requireNotNull(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong();require(duration in 1..10_500)
            val first=requireNotNull(m.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST))
            val width=320;val height=(first.height.toFloat()/first.width*width).toInt().coerceIn(2,640);first.recycle()
            target.outputStream().buffered().use {out ->
                fun word(value: Int){out.write(value and 255);out.write(value shr 8 and 255)}
                out.write("GIF89a".toByteArray());word(width);word(height);out.write(byteArrayOf(0xf7.toByte(),0,0))
                for(i in 0..255){out.write((i shr 5)*255/7);out.write(((i shr 2) and 7)*255/7);out.write((i and 3)*255/3)}
                out.write(byteArrayOf(0x21,0xff.toByte(),11));out.write("NETSCAPE2.0".toByteArray());out.write(byteArrayOf(3,1,0,0,0))
                for(time in 0 until duration step 100) {
                    currentCoroutineContext().ensureActive()
                    val bitmap=requireNotNull(m.getScaledFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST,width,height))
                    val scaled=android.graphics.Bitmap.createScaledBitmap(bitmap,width,height,true)
                    try {
                        val pixels=IntArray(width*height);scaled.getPixels(pixels,0,width,0,0,width,height)
                        out.write(byteArrayOf(0x21,0xf9.toByte(),4,4));word(10);out.write(byteArrayOf(0,0,0x2c));word(0);word(0);word(width);word(height);out.write(0);out.write(8)
                        val encoded=java.io.ByteArrayOutputStream();var bits=0;var value=0
                        fun code(c: Int){value=value or (c shl bits);bits+=9;while(bits>=8){encoded.write(value and 255);value=value ushr 8;bits-=8}}
                        pixels.asSequence().chunked(200).forEach {chunk ->code(256);chunk.forEach {c ->code(((c shr 16 and 255) shr 5 shl 5) or ((c shr 8 and 255) shr 5 shl 2) or ((c and 255) shr 6))}}
                        code(257);if(bits>0)encoded.write(value and 255)
                        val bytes=encoded.toByteArray();var pos=0;while(pos<bytes.size){val count=minOf(255,bytes.size-pos);out.write(count);out.write(bytes,pos,count);pos+=count};out.write(0)
                    }finally {if(scaled!==bitmap)scaled.recycle();bitmap.recycle()}
                }
                out.write(0x3b)
            }
        }finally {m.release()}
    }
}
