package fr.sonfire.studio

import java.io.InputStream
import java.io.OutputStream

internal object ArchivePolicy {
    const val JSON_LIMIT=2_000_000L
    const val ASSET_LIMIT=24L*1024*1024
    const val TOTAL_LIMIT=224L*1024*1024
    const val ARCHIVE_LIMIT=256L*1024*1024
    fun entry(name: String): Boolean = name=="project.json" || name.matches(Regex("assets/[a-f0-9-]{36}\\.png"))
    fun copy(input: InputStream,output: OutputStream,limit: Long): Long {
        require(limit>=0)
        val buffer=ByteArray(32768);var total=0L
        while(true) {
            val count=input.read(buffer)
            if(count<0) return total
            if(count==0) continue
            total+=count;require(total<=limit) {"Archive entry too large"}
            output.write(buffer,0,count)
        }
    }
}
internal class LimitedInput(private val source: InputStream,private val max: Long): InputStream() {
    private var count=0L
    private fun add(n: Int) {if(n>0) {count+=n;require(count<=max) {"Archive too large"}}}
    override fun read(): Int {val value=source.read();if(value>=0) add(1);return value}
    override fun read(bytes: ByteArray,offset: Int,length: Int): Int {val n=source.read(bytes,offset,length);add(n);return n}
    override fun close()=source.close()
}
