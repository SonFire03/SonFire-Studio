package fr.sonfire.studio

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

internal data class VideoState(val document: VideoDocument=VideoDocument(),val selected: Int=0,val busy: Boolean=false,
    val progress: Int?=null,val message: Int?=null,val exported: Uri?=null,val retry: Boolean=false,val saved: Boolean=true,
    val recording: Boolean=false,val canUndo: Boolean=false,val canRedo: Boolean=false,val projects: List<VideoDocument>?=null,val positionMs: Long=0) {
    val clips get()=document.clips
    val title get()=document.title
    val music get()=document.music
}
internal class VideoModel @JvmOverloads constructor(application: Application,private val persistent: Boolean=true): AndroidViewModel(application) {
    private val store=VideoStore(application)
    private val mutable=MutableStateFlow(VideoState(busy=persistent))
    val state=mutable.asStateFlow()
    private val past=ArrayDeque<VideoDocument>();private val future=ArrayDeque<VideoDocument>()
    private var operation: Job?=null
    private var recorder: android.media.MediaRecorder?=null
    private var recordingFile: File?=null
    private var recordingOffset=0L
    private var saveJob: Job?=null
    init {
        if(persistent)VideoExports.recover(application)
        if(persistent)viewModelScope.launch {
            val docs=withContext(Dispatchers.IO) {store.list()}
            mutable.value=mutable.value.copy(document=docs.firstOrNull() ?: VideoDocument(name=application.getString(R.string.v9_project_default)),busy=false)
        }
        viewModelScope.launch {VideoExports.state.collect {job ->
            if(job.projectId==mutable.value.document.id)mutable.value=mutable.value.copy(busy=job.running,progress=job.progress,exported=job.uri,retry=job.retry,message=job.message)
        }}
    }
    private fun save(d: VideoDocument) {
        if(!persistent)return
        val previous=saveJob;mutable.value=mutable.value.copy(saved=false)
        saveJob=viewModelScope.launch {
            previous?.join()
            try {withContext(Dispatchers.IO){store.save(d)};if(mutable.value.document==d)mutable.value=mutable.value.copy(saved=true)}catch(c: CancellationException){throw c}catch(_: Exception){notice(R.string.error_save)}
        }
    }
    fun flush(close: ()->Unit) {viewModelScope.launch {stopRecording();operation?.join();saveJob?.join();if(mutable.value.saved)close()else notice(R.string.error_save)}}
    private fun change(d: VideoDocument,selected: Int=mutable.value.selected,record: Boolean=true) {
        val s=mutable.value;if(s.busy || d==s.document)return
        if(record){past.addLast(s.document);while(past.size>40)past.removeFirst();future.clear()}
        mutable.value=s.copy(document=d,selected=selected.coerceIn(0,(d.clips.size-1).coerceAtLeast(0)),exported=null,canUndo=past.isNotEmpty(),canRedo=future.isNotEmpty())
        save(d)
    }
    fun notice(message: Int){mutable.value=mutable.value.copy(message=message)}
    fun undo(){if(mutable.value.busy || past.isEmpty())return;future.addLast(mutable.value.document);change(past.removeLast(),record=false)}
    fun redo(){if(mutable.value.busy || future.isEmpty())return;past.addLast(mutable.value.document);change(future.removeLast(),record=false)}
    fun rename(name: String){if(name.isNotBlank())change(mutable.value.document.copy(name=name.take(80)))}
    fun title(text: String)=change(mutable.value.document.copy(title=text.take(160)))
    fun options(value: VideoExportOptions)=change(mutable.value.document.copy(options=value))
    fun style(change: (ClipStyle)->ClipStyle) {val s=mutable.value;val c=s.clips.getOrNull(s.selected) ?: return;editClip(c.copy(style=change(c.style)))}
    fun select(index: Int) {if(!mutable.value.busy && index in mutable.value.clips.indices)mutable.value=mutable.value.copy(selected=index)}
    fun seek(position: Long){mutable.value=mutable.value.copy(positionMs=position.coerceIn(0,mutable.value.document.duration))}
    fun trim(start: Long,end: Long){val c=mutable.value.clips.getOrNull(mutable.value.selected) ?: return;if(start>=0 && end<=c.durationMs && end-start>=100)editClip(c.copy(startMs=start,endMs=end))}
    private fun editClip(clip: VideoClip){change(mutable.value.document.copy(clips=mutable.value.clips.map {if(it.id==clip.id)clip else it}))}
    fun imageDuration(seconds: Float){val c=mutable.value.clips.getOrNull(mutable.value.selected) ?: return;if(c.image){val ms=(seconds.coerceIn(.1f,60f)*1000).toLong();editClip(c.copy(durationMs=ms,startMs=0,endMs=ms))}}
    fun move(delta: Int){moveTo(mutable.value.selected+delta)}
    fun moveTo(index: Int) {
        val s=mutable.value;if(index !in s.clips.indices)return
        val list=s.clips.toMutableList();val c=list.removeAt(s.selected);list.add(index,c);change(s.document.copy(clips=list),index)
    }
    fun duplicate(){val s=mutable.value;val c=s.clips.getOrNull(s.selected) ?: return;if(s.clips.size>=40)return;val list=s.clips.toMutableList();list.add(s.selected+1,c.copy(id=UUID.randomUUID().toString()));change(s.document.copy(clips=list),s.selected+1)}
    fun remove(){val s=mutable.value;if(s.clips.isNotEmpty())change(s.document.copy(clips=s.clips.filterIndexed {i,_->i!=s.selected}),(s.selected-1).coerceAtLeast(0))}
    fun overlay(enabled: Boolean){val c=mutable.value.clips.getOrNull(mutable.value.selected) ?: return;editClip(c.copy(track=if(enabled)1 else 0,offsetMs=mutable.value.positionMs.coerceAtMost(86_400_000),style=c.style.copy(x=if(enabled).6f else 0f,y=if(enabled)-.6f else 0f)))}
    fun overlayOffset(ms: Long){val c=mutable.value.clips.getOrNull(mutable.value.selected) ?: return;editClip(c.copy(offsetMs=ms.coerceIn(0,86_400_000)))}
    fun split() {
        val s=mutable.value;val c=s.clips.getOrNull(s.selected) ?: return
        if(c.image || c.track!=0 || s.clips.size>=40)return
        val index=s.document.main.indexOf(c);val at=c.startMs+((s.positionMs-s.document.placements[index].startMs)*c.style.speed).toLong()
        if(VideoTiming.split(c.startMs,c.endMs,at)==null){notice(R.string.v9_split_error);return}
        val list=s.clips.toMutableList();list[s.selected]=c.copy(endMs=at);list.add(s.selected+1,c.copy(id=UUID.randomUUID().toString(),startMs=at,style=c.style.copy(transition=VideoTransition.CUT)))
        change(s.document.copy(clips=list),s.selected+1)
    }
    fun import(uris: List<Uri>) {
        if(mutable.value.busy || uris.isEmpty())return
        val before=mutable.value;mutable.value=before.copy(busy=true,message=null)
        operation=viewModelScope.launch {
            try {
                val clips=withContext(Dispatchers.IO){uris.take(40-before.clips.size).map {original ->
                    val isImage=getApplication<Application>().contentResolver.getType(original)?.startsWith("image/")==true
                    val uri=if(persistent) {if(isImage)store.importImage(original)else store.importUri(original)} else original
                    val name=runCatching {getApplication<Application>().contentResolver.query(original,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {if(it.moveToFirst())it.getString(0)else null}}.getOrNull() ?: getApplication<Application>().getString(R.string.v9_clip_default)
                    val image=isImage
                    val duration=if(image)3000 else MediaMetadataRetriever().let {m ->try {m.setDataSource(getApplication(),uri);require(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes");requireNotNull(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()}finally {m.release()}}
                    VideoClip(uri,name.take(120),duration,image=image)
                }}
                mutable.value=before.copy(busy=false);change(before.document.copy(clips=before.clips+clips),before.clips.size)
            }catch(c: CancellationException){throw c}catch(_: Exception){mutable.value=before.copy(busy=false,message=R.string.video_import_error)}
        }
    }
    fun freeze() {
        val before=mutable.value;val clip=before.clips.getOrNull(before.selected) ?: return
        if(before.busy || clip.image || before.clips.size>=40)return
        mutable.value=before.copy(busy=true)
        operation=viewModelScope.launch {
            try {
                val uri=withContext(Dispatchers.IO){
                    val m=MediaMetadataRetriever();val dir=File(getApplication<Application>().filesDir,"video-assets").apply {mkdirs()};val target=File(dir,UUID.randomUUID().toString()+".png")
                    try {
                        m.setDataSource(getApplication(),clip.uri)
                        val index=before.document.main.indexOf(clip);val offset=if(clip.track==1)clip.offsetMs else before.document.placements.getOrNull(index)?.startMs ?: 0
                        val at=(clip.startMs+((before.positionMs-offset)*clip.style.speed).toLong()).coerceIn(clip.startMs,clip.endMs)
                        val bitmap=requireNotNull(m.getScaledFrameAtTime(at*1000,MediaMetadataRetriever.OPTION_CLOSEST,1920,1920))
                        try {target.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()};Uri.fromFile(target)
                    }catch(t: Throwable){target.delete();throw t}finally{m.release()}
                }
                mutable.value=before.copy(busy=false);val list=before.clips.toMutableList();list.add(before.selected+1,VideoClip(uri,getApplication<Application>().getString(R.string.v9_freeze),3000,image=true));change(before.document.copy(clips=list),before.selected+1)
            }catch(c: CancellationException){throw c}catch(_: Exception){mutable.value=before.copy(busy=false,message=R.string.video_import_error)}
        }
    }
    fun music(uri: Uri?)=audio(uri,false)
    fun voice(uri: Uri?)=audio(uri,true)
    private fun audio(uri: Uri?,voice: Boolean,offset: Long?=null) {
        if(mutable.value.busy)return
        if(uri==null){change(if(voice)mutable.value.document.copy(voice=null)else mutable.value.document.copy(music=null));return}
        val before=mutable.value;mutable.value=before.copy(busy=true)
        operation=viewModelScope.launch {try {
            val saved=withContext(Dispatchers.IO){val m=MediaMetadataRetriever();try{m.setDataSource(getApplication(),uri);require(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes");val length=requireNotNull(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong();(if(persistent)store.importUri(uri)else uri) to length}finally{m.release()}}
            mutable.value=before.copy(busy=false);change(if(voice)before.document.copy(voice=saved.first,voiceDurationMs=saved.second,voiceOffsetMs=offset ?: before.positionMs)else before.document.copy(music=saved.first,musicDurationMs=saved.second))
        }catch(c: CancellationException){throw c}catch(_: Exception){mutable.value=before.copy(busy=false,message=R.string.video_import_error)}}
    }
    fun levels(music: Float=mutable.value.document.musicVolume,voice: Float=mutable.value.document.voiceVolume,offset: Long=mutable.value.document.voiceOffsetMs)=change(mutable.value.document.copy(musicVolume=music,voiceVolume=voice,voiceOffsetMs=offset.coerceIn(0,86_400_000)))
    fun caption(value: VideoCaption){val d=mutable.value.document;if(d.captions.none {it.id==value.id} && d.captions.size>=80)return;change(d.copy(captions=d.captions.filterNot {it.id==value.id}+value))}
    fun removeCaption(id: String)=change(mutable.value.document.copy(captions=mutable.value.document.captions.filterNot {it.id==id}))
    fun sticker(uri: Uri){val before=mutable.value;if(before.busy || before.document.stickers.size>=12)return;mutable.value=before.copy(busy=true);operation=viewModelScope.launch {try{val saved=withContext(Dispatchers.IO){if(persistent)store.importImage(uri)else uri};mutable.value=before.copy(busy=false);change(before.document.copy(stickers=before.document.stickers+VideoSticker(uri=saved.toString(),startMs=before.positionMs,endMs=(before.positionMs+3000).coerceAtMost(before.document.duration).coerceAtLeast(before.positionMs+1))))}catch(c: CancellationException){throw c}catch(_: Exception){mutable.value=before.copy(busy=false,message=R.string.video_import_error)}}}
    fun sticker(value: VideoSticker)=change(mutable.value.document.copy(stickers=mutable.value.document.stickers.map {if(it.id==value.id)value else it}))
    fun removeSticker(id: String)=change(mutable.value.document.copy(stickers=mutable.value.document.stickers.filterNot {it.id==id}))
    fun projects(){if(mutable.value.busy)return;viewModelScope.launch {saveJob?.join();val list=withContext(Dispatchers.IO){store.list()};mutable.value=mutable.value.copy(projects=list)}}
    fun closeProjects(){mutable.value=mutable.value.copy(projects=null)}
    fun open(doc: VideoDocument){if(mutable.value.busy || mutable.value.recording)return;past.clear();future.clear();mutable.value=VideoState(document=doc);if(doc.clips.isNotEmpty() || doc.music!=null || doc.voice!=null)save(doc)}
    fun newProject(){open(VideoDocument(name=getApplication<Application>().getString(R.string.v9_project_default)))}
    fun copyProject(){val d=mutable.value.document;open(d.copy(id=UUID.randomUUID().toString(),name=(d.name+" · "+getApplication<Application>().getString(R.string.v9_copy)).take(80)))}
    fun deleteProject(id: String){if(mutable.value.busy)return;viewModelScope.launch {saveJob?.join();withContext(Dispatchers.IO){store.delete(id)};if(id==mutable.value.document.id)newProject();projects()}}
    @Suppress("DEPRECATION")
    fun record() {
        if(mutable.value.busy || recorder!=null)return
        val dir=File(getApplication<Application>().filesDir,"video-assets").apply {mkdirs()}
        val file=File(dir,UUID.randomUUID().toString()+".m4a")
        val value=if(android.os.Build.VERSION.SDK_INT>=31)android.media.MediaRecorder(getApplication())else android.media.MediaRecorder()
        try {
            value.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);value.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);value.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);value.setAudioSamplingRate(44100);value.setAudioEncodingBitRate(128000);value.setOutputFile(file.absolutePath);value.setMaxDuration(60*60*1000);value.setMaxFileSize(minOf(128_000_000L,(dir.usableSpace-16_000_000).coerceAtLeast(1)));value.setOnInfoListener {_,what,_->if(what==android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED || what==android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)stopRecording()};value.prepare();value.start()
            recordingOffset=mutable.value.positionMs;recorder=value;recordingFile=file;mutable.value=mutable.value.copy(recording=true)
        }catch(_: Exception){value.release();file.delete();notice(R.string.v9_record_error)}
    }
    fun stopRecording() {
        val value=recorder ?: return;recorder=null
        val file=recordingFile;recordingFile=null
        val valid=runCatching {value.stop();true}.getOrDefault(false);value.release();mutable.value=mutable.value.copy(recording=false)
        if(valid && file!=null)audio(Uri.fromFile(file),true,recordingOffset)else {file?.delete();notice(R.string.v9_record_error)}
    }
    override fun onCleared(){runCatching {recorder?.stop()};recorder?.release();recorder=null;super.onCleared()}
    fun export(){if(VideoExports.state.value.running || VideoExports.state.value.retry){notice(R.string.v9_pending_export);return};val s=mutable.value;if(s.busy || s.document.main.isEmpty())return;if(s.document.options.output==VideoOutput.GIF && s.document.duration>10_000){notice(R.string.v9_gif_limit);return};mutable.value=s.copy(busy=true,progress=null,message=null,exported=null);VideoExports.start(getApplication(),s.document)}
    fun cancel()=VideoExports.cancel(getApplication())
    fun publish()=VideoExports.retry(getApplication())
}
