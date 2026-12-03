package fr.sonfire.studio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.*
import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.effect.MultipleInputVideoGraph
import androidx.media3.transformer.CompositionPlayer
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

internal object VideoPreviewProbe {var failure: Throwable?=null}

private val VInk=Color(0xFF0B0C14)
private val VSurface=Color(0xFF171824)
private val VPurple=Color(0xFFB9A0FF)
private val VCyan=Color(0xFF71E4D1)
private val VMuted=Color(0xFFA3A5BB)
internal fun videoTime(ms: Long): String = "%02d:%02d.%01d".format(java.util.Locale.ROOT,ms/60000,ms/1000%60,ms/100%10)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class)
@Composable internal fun VideoScreen(model: VideoModel,close: ()->Unit) {
    val s by model.state.collectAsStateWithLifecycle();val doc=s.document
    val job by VideoExports.state.collectAsStateWithLifecycle()
    val context=LocalContext.current
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {model.import(it)}
    val music=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {if(it!=null)model.music(it)}
    val voice=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {if(it!=null)model.voice(it)}
    val sticker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {if(it!=null)model.sticker(it)}
    val notifications=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {model.export()}
    val owner=LocalLifecycleOwner.current
    val lifecycleState by owner.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(owner){val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP)model.stopRecording()};owner.lifecycle.addObserver(observer);onDispose{owner.lifecycle.removeObserver(observer)}}
    var tool by rememberSaveable {mutableIntStateOf(0)}
    var full by rememberSaveable {mutableStateOf(false)}
    var menu by remember {mutableStateOf(false)}
    var rename by remember {mutableStateOf(false)}
    var name by remember(doc.id) {mutableStateOf(doc.name)}
    var deleting by remember {mutableStateOf<VideoDocument?>(null)}
    var player by remember {mutableStateOf<CompositionPlayer?>(null)}
    var playing by remember {mutableStateOf(false)}
    var previewError by remember {mutableStateOf(false)}
    var zoom by rememberSaveable {mutableFloatStateOf(1f)}
    var previewDoc by remember {mutableStateOf(doc)}
    LaunchedEffect(doc){delay(250);previewDoc=doc}
    BackHandler {if(full)full=false else close()}
    if(rename)AlertDialog(onDismissRequest={rename=false},title={Text(stringResource(R.string.v9_rename))},text={OutlinedTextField(name,{name=it.take(80)},label={Text(stringResource(R.string.v9_name))})},confirmButton={TextButton(enabled=name.isNotBlank(),onClick={model.rename(name);rename=false}) {Text(stringResource(R.string.save))}},dismissButton={TextButton(onClick={rename=false}) {Text(stringResource(R.string.cancel))}})
    s.projects?.let {projects ->AlertDialog(onDismissRequest=model::closeProjects,title={Text(stringResource(R.string.v9_projects))},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if(projects.isEmpty())Text(stringResource(R.string.no_projects))
        projects.forEach {p ->Surface(shape=RoundedCornerShape(16.dp),color=VSurface) {Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={model.open(p)},modifier=Modifier.weight(1f)) {Column(horizontalAlignment=Alignment.Start) {Text(p.name);Text(videoTime(p.duration),color=VMuted)}}
            IconButton(onClick={deleting=p}) {Icon(painterResource(R.drawable.ic_trash),stringResource(R.string.delete_project),tint=MaterialTheme.colorScheme.error)}
        }}}
    }},confirmButton={TextButton(onClick=model::closeProjects) {Text(stringResource(R.string.close))}})}
    deleting?.let {p ->AlertDialog(onDismissRequest={deleting=null},title={Text(stringResource(R.string.project_delete_title,p.name))},text={Text(stringResource(R.string.v9_delete_note))},confirmButton={TextButton(onClick={model.deleteProject(p.id);deleting=null}) {Text(stringResource(R.string.delete_project))}},dismissButton={TextButton(onClick={deleting=null}) {Text(stringResource(R.string.cancel))}})}
    val preview: @Composable (Modifier)->Unit = {modifier ->
        Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth().clipVideo().background(Color.Black),contentAlignment=Alignment.Center) {
                if(job.running) Text(stringResource(R.string.v9_export_preview_paused),Modifier.padding(18.dp),color=VMuted)
                else if(previewDoc.main.isNotEmpty() && lifecycleState.isAtLeast(Lifecycle.State.STARTED))key(previewDoc) {
                    CompositionPreview(previewDoc,{player=it;it?.seekTo(s.positionMs.coerceAtMost(doc.duration))},{playing=it},{previewError=it})
                } else Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Icon(painterResource(R.drawable.ic_video),null,Modifier.size(42.dp),tint=VPurple)
                    Text(stringResource(R.string.v9_empty),color=VMuted)
                }
                if(previewError)Text(stringResource(R.string.v9_preview_error),Modifier.background(VInk.copy(alpha=.9f)).padding(12.dp),color=MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={player?.seekTo((s.positionMs-1000/doc.options.fps).coerceAtLeast(0))}) {Text(stringResource(R.string.v9_previous_frame))}
                FilledTonalButton(enabled=player!=null && !job.running,onClick={player?.let {if(it.isPlaying)it.pause()else {if(it.playbackState==Player.STATE_ENDED)it.seekTo(0);it.play()}}}) {Text(stringResource(if(playing)R.string.v9_pause else R.string.v9_play))}
                TextButton(onClick={player?.seekTo((s.positionMs+1000/doc.options.fps).coerceAtMost(doc.duration))}) {Text(stringResource(R.string.v9_next_frame))}
                IconButton(onClick={full=!full}) {Icon(painterResource(R.drawable.ic_fit),stringResource(R.string.v9_fullscreen))}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {Text(videoTime(s.positionMs),color=VCyan,style=MaterialTheme.typography.labelMedium);Text(videoTime(doc.duration),color=VMuted,style=MaterialTheme.typography.labelMedium)}
            Slider(value=s.positionMs.toFloat().coerceIn(0f,doc.duration.toFloat().coerceAtLeast(1f)),onValueChange={player?.seekTo(it.toLong());model.seek(it.toLong())},valueRange=0f..doc.duration.toFloat().coerceAtLeast(1f),enabled=player!=null)
        }
    }
    LaunchedEffect(player){while(isActive){player?.let {model.seek(it.currentPosition.coerceAtLeast(0))};delay(100)}}
    Surface(color=VInk,contentColor=Color(0xFFE9E5F3)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!full)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close){Icon(painterResource(R.drawable.ic_home),stringResource(R.string.home),tint=VPurple)}
                Column(Modifier.weight(1f)) {Text(doc.name,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold);Text(stringResource(if(s.saved)R.string.saved else R.string.saving),style=MaterialTheme.typography.labelSmall,color=VCyan)}
                IconButton(enabled=s.canUndo && !s.busy,onClick=model::undo){Icon(painterResource(R.drawable.ic_undo),stringResource(R.string.undo))}
                IconButton(enabled=s.canRedo && !s.busy,onClick=model::redo){Icon(painterResource(R.drawable.ic_redo),stringResource(R.string.redo))}
                Box {IconButton(onClick={menu=true}) {Icon(painterResource(R.drawable.ic_more),stringResource(R.string.options))}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={Text(stringResource(R.string.v9_new))},enabled=!s.busy && !s.recording,onClick={menu=false;model.newProject()})
                        DropdownMenuItem(text={Text(stringResource(R.string.v9_projects))},enabled=!s.busy && !s.recording,onClick={menu=false;model.projects()})
                        DropdownMenuItem(text={Text(stringResource(R.string.v9_rename))},enabled=!s.busy && !s.recording,onClick={menu=false;name=doc.name;rename=true})
                        DropdownMenuItem(text={Text(stringResource(R.string.v9_duplicate_project))},enabled=!s.busy && !s.recording,onClick={menu=false;model.copyProject()})
                    }
                }
            }
            if(job.running || job.retry)Surface(shape=RoundedCornerShape(14.dp),color=VPurple.copy(alpha=.08f)) {Column(Modifier.padding(10.dp)) {
                Text(stringResource(if(job.retry)R.string.video_publish_error else R.string.v9_export_running),style=MaterialTheme.typography.bodySmall)
                if(job.running) {if(job.progress==null)LinearProgressIndicator(Modifier.fillMaxWidth())else LinearProgressIndicator(progress={(job.progress ?: 0)/100f},modifier=Modifier.fillMaxWidth())}
                TextButton(onClick={if(job.retry)model.publish()else model.cancel()}) {Text(stringResource(if(job.retry)R.string.video_retry else R.string.video_cancel))}
            }}
            BoxWithConstraints(Modifier.weight(1f)) {
                if(full)preview(Modifier.fillMaxSize()) else {
                    val wide=maxWidth>=700.dp
                    val editor: @Composable (Modifier)->Unit={modifier ->Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        VideoTimeline(s,model,zoom,{zoom=it}) {i ->model.select(i);val clip=doc.clips[i];val at=if(clip.track==1)clip.offsetMs else doc.placements.getOrNull(doc.main.indexOf(clip))?.startMs ?: 0;player?.seekTo(at);model.seek(at)}
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf(R.string.v9_edit,R.string.v9_image,R.string.v9_audio,R.string.v9_titles,R.string.v9_graphics,R.string.export_title).forEachIndexed {i,label ->FilterChip(selected=tool==i,onClick={tool=i},label={Text(stringResource(label))})}
                        }
                        Surface(Modifier.weight(1f),shape=RoundedCornerShape(20.dp),color=VSurface) {
                            key(tool) {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                when(tool) {
                                    0->EditingPanel(s,model) {picker.launch(arrayOf("video/*","image/*"))}
                                    1->ImagePanel(s,model)
                                    2->AudioPanel(s,model,{music.launch(arrayOf("audio/*"))},{voice.launch(arrayOf("audio/*"))})
                                    3->CaptionsPanel(s,model)
                                    4->GraphicsPanel(s,model) {sticker.launch(arrayOf("image/*"))}
                                    else->ExportPanel(s,model) {player?.pause();if(android.os.Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)notifications.launch(Manifest.permission.POST_NOTIFICATIONS)else model.export()}
                                }
                                s.message?.let {Text(stringResource(it),color=VCyan,style=MaterialTheme.typography.bodySmall)}
                            }}
                        }
                    }}
                    if(wide)Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {preview(Modifier.weight(1f).fillMaxHeight());editor(Modifier.width(350.dp).fillMaxHeight())}
                    else Column(Modifier.fillMaxSize()) {preview(Modifier.fillMaxWidth().height(260.dp));editor(Modifier.weight(1f))}
                }
            }
        }
    }
}
private fun Modifier.clipVideo()=this.then(Modifier.background(Color.Black,RoundedCornerShape(16.dp)))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class)
@Composable private fun CompositionPreview(doc: VideoDocument,ready: (CompositionPlayer?)->Unit,playing: (Boolean)->Unit,error: (Boolean)->Unit) {
    val context=LocalContext.current;val owner=LocalLifecycleOwner.current
    val audio=context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    val player=remember {CompositionPlayer.Builder(context).setVideoGraphFactory(MultipleInputVideoGraph.Factory()).build()}
    val focus=remember {AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()).setOnAudioFocusChangeListener {if(it<=0)player.pause()}.build()}
    DisposableEffect(player,owner) {
        val listener=object: Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean){if(isPlaying && audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)player.pause();if(!isPlaying)audio.abandonAudioFocusRequest(focus);playing(isPlaying)}
            override fun onPlayerError(failure: PlaybackException){VideoPreviewProbe.failure=failure;error(true)}
        }
        player.addListener(listener)
        runCatching {VideoPreviewProbe.failure=null;player.setComposition(buildVideoComposition(context,doc));player.prepare();ready(player);error(false)}.onFailure {VideoPreviewProbe.failure=it;error(true)}
        val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP)player.pause()}
        owner.lifecycle.addObserver(observer)
        onDispose {owner.lifecycle.removeObserver(observer);ready(null);playing(false);player.removeListener(listener);player.release();audio.abandonAudioFocusRequest(focus)}
    }
    AndroidView(factory={SurfaceView(it).also {surface->player.setVideoSurfaceView(surface)}},modifier=Modifier.fillMaxSize())
}
@Composable private fun VideoTimeline(s: VideoState,model: VideoModel,zoom: Float,changeZoom: (Float)->Unit,select: (Int)->Unit) {
    val density=LocalDensity.current
    Column {
        Row(verticalAlignment=Alignment.CenterVertically) {Text(stringResource(R.string.v9_timeline),style=MaterialTheme.typography.labelSmall,color=VMuted);Slider(value=zoom,onValueChange=changeZoom,valueRange=.5f..4f,modifier=Modifier.weight(1f));Text("${s.clips.size}/40",style=MaterialTheme.typography.labelSmall,color=VMuted)}
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            s.clips.forEachIndexed {i,c ->
                val width=(c.length/1000f*28*zoom).coerceIn(100f,1000f).dp
                var drag by remember(c.id) {mutableFloatStateOf(0f)}
                Column(Modifier.width(width).border(1.dp,if(i==s.selected)VCyan else VPurple.copy(alpha=.3f),RoundedCornerShape(12.dp)).background(if(c.track==1)Color(0xFF18312F)else VSurface,RoundedCornerShape(12.dp)).clickable {select(i)}
                    .pointerInput(c.id,width){detectDragGesturesAfterLongPress(onDragStart={drag=0f;model.select(i)},onDragCancel={drag=0f},onDragEnd={val delta=(drag/with(density){width.toPx()}).roundToInt();if(delta!=0)model.moveTo((i+delta).coerceIn(0,s.clips.lastIndex));drag=0f}) {change,amount ->change.consume();drag+=amount.x}}
                    .padding(6.dp)) {
                    VideoThumbnail(c)
                    Text(c.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall)
                    Text((if(c.track==1)"↳ "else"")+videoTime(c.length),color=VCyan,style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
@Composable private fun VideoThumbnail(clip: VideoClip) {
    val context=LocalContext.current
    var bitmap by remember(clip.uri,clip.startMs) {mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(clip.uri,clip.startMs) {
        bitmap=withContext(Dispatchers.IO){runCatching {
            if(clip.image)android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver,clip.uri)){d,info,_->val (w,h)=Project.fit(info.size.width,info.size.height,160);d.setTargetSize(w,h);d.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE}
            else MediaMetadataRetriever().let {m ->try {m.setDataSource(context,clip.uri);m.getScaledFrameAtTime(clip.startMs*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,160,90)}finally{m.release()}}
        }.getOrNull()}
    }
    Box(Modifier.fillMaxWidth().height(42.dp).background(Color.Black),contentAlignment=Alignment.Center) {bitmap?.let {Image(it.asImageBitmap(),null,Modifier.fillMaxSize())}}
}
@Composable private fun VideoSlider(label: Int,value: Float,range: ClosedFloatingPointRange<Float>,enabled: Boolean=true,commit: (Float)->Unit) {
    var draft by remember(value){mutableFloatStateOf(value)}
    Row(Modifier.fillMaxWidth()) {Text(stringResource(label),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall);Text(String.format(java.util.Locale.getDefault(),"%.2f",draft),style=MaterialTheme.typography.labelSmall,color=VCyan)}
    val description=stringResource(label)
    Slider(value=draft.coerceIn(range),onValueChange={draft=it},onValueChangeFinished={commit(draft)},valueRange=range,enabled=enabled,modifier=Modifier.semantics {contentDescription=description})
}
@Composable private fun EditingPanel(s: VideoState,model: VideoModel,add: ()->Unit) {
    Button(onClick=add,enabled=!s.busy && s.clips.size<40,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.v9_add_media))}
    val c=s.clips.getOrNull(s.selected) ?: return
    Text(c.name,fontWeight=FontWeight.SemiBold)
    var range by remember(c.id,c.startMs,c.endMs){mutableStateOf(c.startMs.toFloat()..c.endMs.toFloat())}
    Text(stringResource(R.string.video_range,range.start/1000,range.endInclusive/1000),style=MaterialTheme.typography.bodySmall)
    RangeSlider(value=range,onValueChange={range=it},onValueChangeFinished={val start=range.start.toLong().coerceAtMost(c.durationMs-100);model.trim(start,range.endInclusive.toLong().coerceAtLeast(start+100))},valueRange=0f..c.durationMs.toFloat(),enabled=!s.busy)
    Row {TextButton(onClick=model::split,enabled=!s.busy && !c.image && c.track==0){Text(stringResource(R.string.v9_split))};TextButton(onClick=model::duplicate,enabled=!s.busy){Text(stringResource(R.string.v9_duplicate))};TextButton(onClick=model::remove,enabled=!s.busy){Text(stringResource(R.string.video_remove))}}
    Row {TextButton(onClick={model.move(-1)},enabled=!s.busy && s.selected>0){Text(stringResource(R.string.video_up))};TextButton(onClick={model.move(1)},enabled=!s.busy && s.selected<s.clips.lastIndex){Text(stringResource(R.string.video_down))}}
    if(c.image)VideoSlider(R.string.v9_still_duration,c.durationMs/1000f,.1f..60f,!s.busy,model::imageDuration)
    TextButton(onClick=model::freeze,enabled=!s.busy && !c.image){Text(stringResource(R.string.v9_freeze))}
    VideoSlider(R.string.v9_speed,c.style.speed,.25f..4f,!s.busy){v->model.style {it.copy(speed=v)}}
    Text(stringResource(R.string.v9_transition),style=MaterialTheme.typography.titleSmall)
    VideoTransition.entries.forEach {t ->FilterChip(selected=c.style.transition==t,onClick={model.style {it.copy(transition=t)}},enabled=!s.busy,label={Text(stringResource(when(t){VideoTransition.CUT->R.string.v9_cut;VideoTransition.BLACK->R.string.v9_black;VideoTransition.DISSOLVE->R.string.v9_dissolve;VideoTransition.SLIDE->R.string.v9_slide}))})}
    Row(verticalAlignment=Alignment.CenterVertically) {Text(stringResource(R.string.v9_pip),Modifier.weight(1f));Switch(c.track==1,{model.overlay(it)},enabled=!s.busy)}
    if(c.track==1)VideoSlider(R.string.v9_offset,c.offsetMs/1000f,0f..s.document.duration.coerceAtLeast(1000)/1000f,!s.busy){model.overlayOffset((it*1000).toLong())}
}
@Composable private fun ImagePanel(s: VideoState,model: VideoModel) {
    val c=s.clips.getOrNull(s.selected) ?: return
    Text(stringResource(R.string.v9_image),style=MaterialTheme.typography.titleMedium)
    VideoSlider(R.string.exposure,c.style.brightness,-1f..1f,!s.busy){v->model.style {it.copy(brightness=v)}}
    VideoSlider(R.string.contrast,c.style.contrast,-0.9f..0.9f,!s.busy){v->model.style {it.copy(contrast=v)}}
    VideoSlider(R.string.saturation,c.style.saturation,-100f..100f,!s.busy){v->model.style {it.copy(saturation=v)}}
    Row {TextButton(onClick={model.style {it.copy(saturation=-100f)}},enabled=!s.busy){Text(stringResource(R.string.preset_mono))};TextButton(onClick={model.style {it.copy(brightness=0f,contrast=0f,saturation=0f)}},enabled=!s.busy){Text(stringResource(R.string.reset_adjustments))}}
    VideoSlider(R.string.rotation,c.style.rotation,-180f..180f,!s.busy){v->model.style {it.copy(rotation=v)}}
    Row(verticalAlignment=Alignment.CenterVertically) {Text(stringResource(R.string.v9_mirror),Modifier.weight(1f));Switch(c.style.mirror,{v->model.style {it.copy(mirror=v)}},enabled=!s.busy)}
    VideoSlider(R.string.v9_zoom_start,c.style.zoom,.2f..4f,!s.busy){v->model.style {it.copy(zoom=v)}}
    VideoSlider(R.string.position_x,c.style.x,-1f..1f,!s.busy){v->model.style {it.copy(x=v)}}
    VideoSlider(R.string.position_y,c.style.y,-1f..1f,!s.busy){v->model.style {it.copy(y=v)}}
    Row(verticalAlignment=Alignment.CenterVertically) {Text(stringResource(R.string.v9_keyframes),Modifier.weight(1f));Switch(c.style.animate,{v->model.style {it.copy(animate=v)}},enabled=!s.busy)}
    if(c.style.animate) {
        VideoSlider(R.string.v9_zoom_end,c.style.endZoom,.2f..4f,!s.busy){v->model.style {it.copy(endZoom=v)}}
        VideoSlider(R.string.v9_end_x,c.style.endX,-1f..1f,!s.busy){v->model.style {it.copy(endX=v)}}
        VideoSlider(R.string.v9_end_y,c.style.endY,-1f..1f,!s.busy){v->model.style {it.copy(endY=v)}}
    }
    Text(stringResource(R.string.v9_free_crop),style=MaterialTheme.typography.titleSmall)
    VideoSlider(R.string.v9_left,c.style.cropLeft,0f..(c.style.cropRight-.05f),!s.busy){v->model.style {it.copy(cropLeft=v)}}
    VideoSlider(R.string.v9_right,c.style.cropRight,(c.style.cropLeft+.05f)..1f,!s.busy){v->model.style {it.copy(cropRight=v)}}
    VideoSlider(R.string.v9_top,c.style.cropTop,0f..(c.style.cropBottom-.05f),!s.busy){v->model.style {it.copy(cropTop=v)}}
    VideoSlider(R.string.v9_bottom,c.style.cropBottom,(c.style.cropTop+.05f)..1f,!s.busy){v->model.style {it.copy(cropBottom=v)}}
}
@Composable private fun AudioPanel(s: VideoState,model: VideoModel,music: ()->Unit,voice: ()->Unit) {
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)model.record()else model.notice(R.string.v9_microphone_denied)}
    val context=LocalContext.current
    val c=s.clips.getOrNull(s.selected)
    if(c!=null) {
        Row(verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.v9_mute),Modifier.weight(1f));Switch(c.style.mute,{v->model.style {it.copy(mute=v)}},enabled=!s.busy)}
        VideoSlider(R.string.v9_clip_volume,c.style.volume,0f..2f,!s.busy){v->model.style {it.copy(volume=v)}}
        VideoSlider(R.string.v9_audio_fade,c.style.fadeAudioMs/1000f,0f..5f,!s.busy){v->model.style {it.copy(fadeAudioMs=(v*1000).toLong())}}
    }
    OutlinedButton(onClick=music,enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text(stringResource(if(s.music==null)R.string.video_music else R.string.video_music_active))}
    Text(stringResource(R.string.v9_mix_note),style=MaterialTheme.typography.bodySmall,color=VMuted)
    if(s.music!=null) {VideoSlider(R.string.v9_music_volume,s.document.musicVolume,0f..2f,!s.busy){model.levels(music=it)};TextButton(onClick={model.music(null)},enabled=!s.busy){Text(stringResource(R.string.v9_remove_music))}}
    OutlinedButton(onClick=voice,enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.v9_voice_import))}
    Button(onClick={if(s.recording)model.stopRecording()else if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)model.record()else permission.launch(Manifest.permission.RECORD_AUDIO)},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Text(stringResource(if(s.recording)R.string.v9_stop_record else R.string.v9_record))}
    if(s.document.voice!=null) {
        VideoSlider(R.string.v9_voice_volume,s.document.voiceVolume,0f..2f,!s.busy){model.levels(voice=it)}
        VideoSlider(R.string.v9_offset,s.document.voiceOffsetMs/1000f,0f..s.document.duration.coerceAtLeast(1000)/1000f,!s.busy){model.levels(offset=(it*1000).toLong())}
        TextButton(onClick={model.voice(null)},enabled=!s.busy){Text(stringResource(R.string.v9_remove_voice))}
    }
    val source=s.document.music ?: s.document.voice ?: c?.uri
    var peaks by remember(source) {mutableStateOf(emptyList<Float>())}
    LaunchedEffect(source) {peaks=withContext(Dispatchers.IO){if(source==null)emptyList()else runCatching {VideoWaveform.read(context,source)}.getOrElse {emptyList()}}}
    Text(stringResource(R.string.v9_waveform),style=MaterialTheme.typography.labelSmall,color=VMuted)
    if(peaks.isEmpty())Text(stringResource(R.string.v9_no_waveform),style=MaterialTheme.typography.bodySmall,color=VMuted)
    else Canvas(Modifier.fillMaxWidth().height(52.dp).background(VInk,RoundedCornerShape(10.dp))) {val step=size.width/peaks.size;peaks.forEachIndexed {i,p->val h=p*size.height*.46f;drawLine(VCyan,Offset(i*step,size.height/2-h),Offset(i*step,size.height/2+h),step*.65f)}}
}
@Composable private fun CaptionsPanel(s: VideoState,model: VideoModel) {
    val d=s.document;val max=d.duration.coerceIn(1,86_400_000)
    Button(onClick={model.caption(VideoCaption(text="",startMs=s.positionMs.coerceAtMost(max-1),endMs=(s.positionMs+3000).coerceAtMost(max)))},enabled=!s.busy && d.main.isNotEmpty() && d.captions.size<80){Text(stringResource(R.string.v9_add_caption))}
    OutlinedTextField(value=d.title,onValueChange=model::title,label={Text(stringResource(R.string.video_text))},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),maxLines=3)
    d.captions.forEach {c ->
        HorizontalDivider()
        OutlinedTextField(value=c.text,onValueChange={model.caption(c.copy(text=it.take(500)))},label={Text(stringResource(R.string.v9_caption))},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),maxLines=4)
        var range by remember(c.startMs,c.endMs){mutableStateOf(c.startMs.toFloat()..c.endMs.toFloat())}
        Text(videoTime(c.startMs)+" → "+videoTime(c.endMs),color=VCyan,style=MaterialTheme.typography.labelSmall)
        RangeSlider(value=range.start.coerceIn(0f,max.toFloat())..range.endInclusive.coerceIn(0f,max.toFloat()),onValueChange={range=it},onValueChangeFinished={val start=range.start.toLong().coerceAtMost(max-1);model.caption(c.copy(startMs=start,endMs=range.endInclusive.toLong().coerceAtLeast(start+1)))},valueRange=0f..max.toFloat(),enabled=!s.busy)
        VideoSlider(R.string.position_x,c.x,-1f..1f,!s.busy){model.caption(c.copy(x=it))}
        VideoSlider(R.string.position_y,c.y,-1f..1f,!s.busy){model.caption(c.copy(y=it))}
        VideoSlider(R.string.v9_text_size,c.size,.1f..2f,!s.busy){model.caption(c.copy(size=it))}
        Row(Modifier.horizontalScroll(rememberScrollState())) {listOf("sans" to R.string.v9_sans,"serif" to R.string.v9_serif,"mono" to R.string.v9_mono).forEach {(font,label)->FilterChip(selected=c.font==font,onClick={model.caption(c.copy(font=font))},enabled=!s.busy,label={Text(stringResource(label))})}}
        Row {listOf(-1,0xFFB9A0FF.toInt(),0xFF71E4D1.toInt(),0xFFFFD580.toInt()).forEachIndexed {index,color ->val colorLabel=stringResource(R.string.v9_color,index+1);IconButton(onClick={model.caption(c.copy(color=color))},enabled=!s.busy,modifier=Modifier.semantics {contentDescription=colorLabel}) {Canvas(Modifier.size(22.dp)){drawCircle(Color(color))}}}}
        Row(verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.v9_text_background),Modifier.weight(1f));Switch(c.background,{model.caption(c.copy(background=it))},enabled=!s.busy)}
        Row(verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.v9_text_outline),Modifier.weight(1f));Switch(c.outline,{model.caption(c.copy(outline=it))},enabled=!s.busy)}
        Row(verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.v9_text_bold),Modifier.weight(1f));Switch(c.bold,{model.caption(c.copy(bold=it))},enabled=!s.busy)}
        Row(verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.v9_text_animation),Modifier.weight(1f));Switch(c.animation,{model.caption(c.copy(animation=it))},enabled=!s.busy)}
        TextButton(onClick={model.removeCaption(c.id)},enabled=!s.busy){Text(stringResource(R.string.v9_remove_caption))}
    }
}
@Composable private fun GraphicsPanel(s: VideoState,model: VideoModel,add: ()->Unit) {
    OutlinedButton(onClick=add,enabled=!s.busy && s.document.stickers.size<12 && s.document.main.isNotEmpty()){Text(stringResource(R.string.v9_add_sticker))}
    s.document.stickers.forEach {c ->
        HorizontalDivider();Text(stringResource(R.string.v9_graphic),style=MaterialTheme.typography.titleSmall)
        val max=s.document.duration.coerceIn(1,86_400_000)
        var range by remember(c){mutableStateOf(c.startMs.toFloat().coerceIn(0f,max.toFloat())..c.endMs.toFloat().coerceIn(0f,max.toFloat()))}
        Text(videoTime(c.startMs)+" → "+videoTime(c.endMs),color=VCyan)
        RangeSlider(value=range,onValueChange={range=it},onValueChangeFinished={val start=range.start.toLong().coerceAtMost(max-1);model.sticker(c.copy(startMs=start,endMs=range.endInclusive.toLong().coerceAtLeast(start+1)))},valueRange=0f..max.toFloat(),enabled=!s.busy)
        VideoSlider(R.string.position_x,c.x,-1f..1f,!s.busy){model.sticker(c.copy(x=it))}
        VideoSlider(R.string.position_y,c.y,-1f..1f,!s.busy){model.sticker(c.copy(y=it))}
        VideoSlider(R.string.scale,c.scale,.05f..1f,!s.busy){model.sticker(c.copy(scale=it))}
        TextButton(onClick={model.removeSticker(c.id)},enabled=!s.busy){Text(stringResource(R.string.v9_remove_sticker))}
    }
}
@Composable private fun ExportPanel(s: VideoState,model: VideoModel,start: ()->Unit) {
    val o=s.document.options;val context=LocalContext.current
    Text(stringResource(R.string.v9_export_settings),style=MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){VideoOutput.entries.forEach {output->FilterChip(selected=o.output==output,onClick={model.options(o.copy(output=output))},enabled=!s.busy,label={Text(stringResource(when(output){VideoOutput.MP4->R.string.v9_mp4;VideoOutput.AUDIO->R.string.v9_audio_only;VideoOutput.GIF->R.string.v9_gif}))})}}
    if(o.output==VideoOutput.MP4) {
        Text(stringResource(R.string.v9_height),style=MaterialTheme.typography.bodySmall,color=VMuted)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(480,720,1080,2160).forEach {h->FilterChip(selected=o.height==h,onClick={model.options(o.copy(height=h))},enabled=!s.busy,label={Text("${h}p")})}}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(24,30,60).forEach {fps->FilterChip(selected=o.fps==fps,onClick={model.options(o.copy(fps=fps))},enabled=!s.busy,label={Text(stringResource(R.string.v9_fps,fps))})}}
        VideoSlider(R.string.v9_bitrate,o.bitrate/1_000_000f,1f..40f,!s.busy){model.options(o.copy(bitrate=(it*1_000_000).toInt()))}
        Text(stringResource(R.string.v9_estimate,android.text.format.Formatter.formatFileSize(context,VideoTiming.estimateBytes(s.document.duration,o.bitrate).toLong())),style=MaterialTheme.typography.bodySmall,color=VMuted)
    }
    if(o.output!=VideoOutput.AUDIO) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf(0f to R.string.v9_original,16f/9 to R.string.v9_landscape,9f/16 to R.string.v9_portrait,1f to R.string.v9_square).forEach {(ratio,label)->FilterChip(selected=o.aspect==ratio,onClick={model.options(o.copy(aspect=ratio))},enabled=!s.busy,label={Text(stringResource(label))})}}
    if(o.output==VideoOutput.GIF)Text(stringResource(R.string.v9_gif_limit),color=VMuted,style=MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.v9_codec_note),color=VMuted,style=MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.v9_background_note),color=VMuted,style=MaterialTheme.typography.bodySmall)
    Button(onClick=start,enabled=!s.busy && s.document.main.isNotEmpty() && !s.recording,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.video_export))}
    s.exported?.let {uri->
        fun intent(action: String)=Intent(action).setDataAndType(uri,when(o.output){VideoOutput.MP4->"video/mp4";VideoOutput.AUDIO->"audio/mp4";VideoOutput.GIF->"image/gif"}).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Row {TextButton(onClick={runCatching {context.startActivity(intent(Intent.ACTION_VIEW))}.onFailure {model.notice(R.string.error_open)}}){Text(stringResource(R.string.open_result))};TextButton(onClick={runCatching {val send=Intent(Intent.ACTION_SEND).setType(when(o.output){VideoOutput.MP4->"video/mp4";VideoOutput.AUDIO->"audio/mp4";VideoOutput.GIF->"image/gif"}).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);context.startActivity(Intent.createChooser(send,context.getString(R.string.share)))}.onFailure {model.notice(R.string.error_open)}}){Text(stringResource(R.string.share))}}
    }
}
