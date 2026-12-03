package fr.sonfire.studio

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class VideoJob(val projectId: String="",val running: Boolean=false,val progress: Int?=null,val uri: Uri?=null,val retry: Boolean=false,val message: Int?=null)
internal object VideoExports {
    internal val mutable=MutableStateFlow(VideoJob())
    val state=mutable.asStateFlow()
    fun start(context: Context,doc: VideoDocument) {
        if(mutable.value.running || mutable.value.retry)return
        try {
            val dir=File(context.filesDir,"video-export").apply {mkdirs()}
            check(dir.usableSpace>16_000_000)
            val atomic=AtomicFile(File(dir,"document.json"));val out=atomic.startWrite()
            try {out.write(VideoJson.encode(doc).toByteArray());atomic.finishWrite(out)}catch(t: Throwable){atomic.failWrite(out);throw t}
            mutable.value=VideoJob(doc.id,true)
            ContextCompat.startForegroundService(context,Intent(context,VideoExportService::class.java).setAction("render"))
        }catch(_: Exception){mutable.value=VideoJob(doc.id,message=R.string.video_export_error)}
    }
    fun cancel(context: Context){if(mutable.value.running)context.startService(Intent(context,VideoExportService::class.java).setAction("cancel"))}
    fun retry(context: Context){try{ContextCompat.startForegroundService(context,Intent(context,VideoExportService::class.java).setAction("publish"))}catch(_: Exception){mutable.value=mutable.value.copy(running=false,message=R.string.video_publish_error)}}
    fun recover(context: Context) {
        if(mutable.value.projectId.isNotEmpty())return
        val dir=File(context.filesDir,"video-export")
        runCatching {
            val doc=VideoJson.decode(AtomicFile(File(dir,"document.json")).openRead().use {it.readBytes().toString(Charsets.UTF_8)})
            val ready=File(dir,"ready.json").takeIf {it.exists()}?.readText()?.let {JSONObject(it)}
            val file=ready?.optString("file")?.takeIf {it.matches(Regex("[a-f0-9-]{36}\\.(mp4|m4a|gif)"))}?.let {File(dir,it)}
            mutable.value=VideoJob(doc.id,retry=file?.exists()==true,message=if(file?.exists()==true) R.string.video_publish_error else R.string.v9_interrupted)
        }
    }
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoExportService: Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var engine: Transformer?=null
    private var task: Job?=null
    private var polling: Job?=null
    private lateinit var doc: VideoDocument
    private lateinit var directory: File
    private var output: File?=null
    private var publishing=false
    private var wakeLock: PowerManager.WakeLock?=null
    override fun onBind(intent: Intent?) : IBinder?=null
    override fun onCreate(){super.onCreate();directory=File(filesDir,"video-export").apply {mkdirs()};getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("video_export",getString(R.string.v9_notification_channel),NotificationManager.IMPORTANCE_LOW))}
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action=="cancel") {cancel();return START_NOT_STICKY}
        if(engine!=null || task?.isActive==true)return START_NOT_STICKY
        try {
            doc=VideoJson.decode(AtomicFile(File(directory,"document.json")).openRead().use {it.readBytes().toString(Charsets.UTF_8)})
            val type=if(Build.VERSION.SDK_INT>=35)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            startForeground(91,notification(null),type)
            wakeLock=(getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SonFireStudio:VideoExport").apply {acquire(6*60*60*1000L)}
            VideoExports.mutable.value=VideoJob(doc.id,true)
            if(intent?.action=="publish") {
                val ready=JSONObject(File(directory,"ready.json").readText());val name=ready.getString("file");require(name.matches(Regex("[a-f0-9-]{36}\\.(mp4|m4a|gif)")));output=File(directory,name);check(output!!.isFile);publish()
            } else render()
        }catch(_: Exception){if(::doc.isInitialized)VideoExports.mutable.value=VideoJob(doc.id,message=R.string.video_export_error);stopSelf()}
        return START_NOT_STICKY
    }
    private fun notification(progress: Int?): Notification {
        val open=PendingIntent.getActivity(this,0,Intent(this,VideoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val cancel=PendingIntent.getService(this,1,Intent(this,VideoExportService::class.java).setAction("cancel"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"video_export").setSmallIcon(R.drawable.ic_export).setContentTitle(getString(R.string.v9_export_running)).setContentText(if(::doc.isInitialized)doc.name else getString(R.string.app_name)).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setProgress(100,progress ?: 0,progress==null).addAction(Notification.Action.Builder(null,getString(R.string.video_cancel),cancel).build()).build()
    }
    private fun progress(value: Int?){VideoExports.mutable.value=VideoExports.mutable.value.copy(progress=value);getSystemService(NotificationManager::class.java).notify(91,notification(value))}
    private fun render() {
        File(directory,"ready.json").delete()
        val extension=if(doc.options.output==VideoOutput.AUDIO)"m4a"else"mp4"
        output=File(directory,UUID.randomUUID().toString()+"."+extension)
        val encoder=DefaultEncoderFactory.Builder(this).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(doc.options.bitrate).build()).build()
        val builder=Transformer.Builder(this).setAudioMimeType(MimeTypes.AUDIO_AAC).setEncoderFactory(encoder).setUsePlatformDiagnostics(false)
        if(doc.options.output!=VideoOutput.AUDIO)builder.setVideoMimeType(MimeTypes.VIDEO_H264)
        engine=builder.addListener(object: Transformer.Listener {
            override fun onCompleted(composition: Composition,exportResult: ExportResult){polling?.cancel();engine=null;progress(null)
                task=scope.launch {
                    try {
                        if(doc.options.output==VideoOutput.GIF) {
                            val mp4=requireNotNull(output);val gif=File(directory,UUID.randomUUID().toString()+".gif")
                            withContext(Dispatchers.IO){try {VideoGif.write(mp4,gif)}catch(t: Throwable){gif.delete();throw t}}
                            mp4.delete();output=gif
                        }
                        ready();publish()
                    }catch(c: CancellationException){throw c}catch(_: Exception){fail(false)}
                }
            }
            override fun onError(composition: Composition,exportResult: ExportResult,exportException: ExportException){fail(false)}
        }).build()
        engine!!.start(buildVideoComposition(this,doc,true),output!!.absolutePath)
        polling=scope.launch {val holder=ProgressHolder();while(isActive){val known=engine?.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE;progress(if(known)holder.progress else null);delay(600)}}
    }
    private fun ready(){val file=AtomicFile(File(directory,"ready.json"));val out=file.startWrite();try {out.write(JSONObject().put("file",requireNotNull(output).name).toString().toByteArray());file.finishWrite(out)}catch(t: Throwable){file.failWrite(out);throw t}}
    private fun publish() {
        publishing=true
        task=scope.launch {
            try {
                val target=requireNotNull(output)
                val uri=withContext(Dispatchers.IO) {
                    val ext=target.extension;val audio=ext=="m4a";val gif=ext=="gif"
                    val collection=if(audio)MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else if(gif)MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    val values=ContentValues().apply {put(MediaStore.MediaColumns.DISPLAY_NAME,"SonFire-${UUID.randomUUID()}.$ext");put(MediaStore.MediaColumns.MIME_TYPE,if(audio)"audio/mp4"else if(gif)"image/gif"else"video/mp4");put(MediaStore.MediaColumns.RELATIVE_PATH,(if(audio)"Music"else if(gif)"Pictures"else"Movies")+"/SonFire Studio");put(MediaStore.MediaColumns.IS_PENDING,1)}
                    val entry=requireNotNull(contentResolver.insert(collection,values))
                    try {
                        requireNotNull(contentResolver.openOutputStream(entry,"w")).use {out ->target.inputStream().use {input ->val buffer=ByteArray(65536);var n=input.read(buffer);while(n>=0){currentCoroutineContext().ensureActive();out.write(buffer,0,n);n=input.read(buffer)}}}
                        currentCoroutineContext().ensureActive();check(contentResolver.update(entry,ContentValues().apply {put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)==1);entry
                    }catch(t: Throwable){contentResolver.delete(entry,null,null);throw t}
                }
                target.delete();File(directory,"ready.json").delete();File(directory,"document.json").delete()
                VideoExports.mutable.value=VideoJob(doc.id,uri=uri,message=R.string.video_exported);finish()
            }catch(c: CancellationException){VideoExports.mutable.value=VideoJob(doc.id,retry=true,message=R.string.video_publish_error);throw c}
            catch(_: Exception){fail(true)}
        }
    }
    private fun fail(ready: Boolean){engine?.cancel();engine=null;polling?.cancel();if(!ready)output?.delete();VideoExports.mutable.value=VideoJob(doc.id,retry=ready,message=if(ready)R.string.video_publish_error else R.string.video_export_error);finish()}
    private fun cancel(){engine?.cancel();engine=null;polling?.cancel();task?.cancel();if(!publishing){output?.delete();File(directory,"ready.json").delete();File(directory,"document.json").delete()};VideoExports.mutable.value=VideoJob(if(::doc.isInitialized)doc.id else "",retry=publishing,message=R.string.video_cancelled);finish()}
    private fun finish(){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onTimeout(startId: Int,fgsType: Int){cancel()}
    override fun onDestroy(){engine?.cancel();scope.cancel();wakeLock?.let {if(it.isHeld)it.release()};super.onDestroy()}
}
