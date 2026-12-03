package fr.sonfire.studio

import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

private val Ink=Color(0xFF0B0C14)
private val SurfaceColor=Color(0xFF171824)
private val Purple=Color(0xFFB9A0FF)
private val Cyan=Color(0xFF71E4D1)
private val Muted=Color(0xFFA3A5BB)
private data class BrushOptions(val size: Float=32f,val opacity: Float=1f,val color: Int=AndroidColor.WHITE,val erase: Boolean=false,val restore: Boolean=false)
private enum class Tool(val label: Int,val icon: Int) {
    ADJUST(R.string.tool_adjust,R.drawable.ic_adjust), FILTER(R.string.tool_filters,R.drawable.ic_filter),
    LAYERS(R.string.tool_layers,R.drawable.ic_layers), SELECT(R.string.tool_select,R.drawable.ic_select), PAINT(R.string.tool_paint,R.drawable.ic_brush), MASK(R.string.tool_mask,R.drawable.ic_mask), TEXT(R.string.tool_text,R.drawable.ic_text),
    TRANSFORM(R.string.tool_transform,R.drawable.ic_move), CROP(R.string.tool_crop,R.drawable.ic_crop), VIEW(R.string.tool_view,R.drawable.ic_zoom)
}
@Composable internal fun StudioTheme(content: @Composable ()->Unit) {
    MaterialTheme(colorScheme=darkColorScheme(primary=Purple,secondary=Cyan,background=Ink,surface=SurfaceColor,onSurface=Color(0xFFF1EDF9),surfaceVariant=Color(0xFF252637)),content=content)
}
@Composable private fun Glyph(icon: Int,description: String?=null,modifier: Modifier=Modifier.size(22.dp),tint: Color=LocalContentColor.current) {
    val hover=when(icon){R.drawable.ic_home->"home";R.drawable.ic_undo,R.drawable.ic_redo->"arrow-back-up";R.drawable.ic_duplicate->"copy";R.drawable.ic_eye->"eye";R.drawable.ic_trash->"trash";R.drawable.ic_zoom->"magnifier";else->null}
    if(hover!=null){HoverIcon(hover,description,modifier,tint,mirror=icon==R.drawable.ic_redo);return}
    Icon(painterResource(icon),description,modifier,tint=tint)
}
@Composable private fun IconAction(icon: Int,label: Int,enabled: Boolean=true,action: ()->Unit) {
    IconButton(enabled=enabled,onClick=action) { Glyph(icon,stringResource(label)) }
}
@Composable internal fun StudioApp(model: StudioModel) {
    val state by model.state.collectAsStateWithLifecycle()
    var tool by rememberSaveable { mutableStateOf(Tool.ADJUST) }
    var brushSize by rememberSaveable {mutableFloatStateOf(32f)}
    var brushOpacity by rememberSaveable {mutableFloatStateOf(1f)}
    var brushColor by rememberSaveable {mutableIntStateOf(AndroidColor.WHITE)}
    var erasing by rememberSaveable {mutableStateOf(false)}
    var revealing by rememberSaveable {mutableStateOf(false)}
    val brush=BrushOptions(brushSize,brushOpacity,brushColor,erasing,revealing)
    val changeBrush: (BrushOptions)->Unit = {brushSize=it.size;brushOpacity=it.opacity;brushColor=it.color;erasing=it.erase;revealing=it.restore}
    var viewZoom by rememberSaveable(state.project?.id) {mutableFloatStateOf(1f)}
    var viewX by rememberSaveable(state.project?.id) {mutableFloatStateOf(0f)}
    var viewY by rememberSaveable(state.project?.id) {mutableFloatStateOf(0f)}
    val viewport=Viewport(viewZoom,viewX,viewY)
    val changeView: (Viewport)->Unit={viewZoom=it.zoom;viewX=it.x;viewY=it.y}
    LaunchedEffect(state.project?.id,viewZoom) {model.previewZoom(viewZoom)}
    var selectRectangle by rememberSaveable {mutableStateOf(true)}
    var panelExpanded by rememberSaveable {mutableStateOf(true)}
    LaunchedEffect(tool) {panelExpanded=true}
    var addingLayer by rememberSaveable { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf(false) }
    var editingText by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var removeDialog by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var deletingProject by remember {mutableStateOf<Project?>(null)}
    BackHandler(enabled=state.project!=null && state.projects==null && deletingProject==null) {model.home()}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if(uri!=null) model.import(uri,!addingLayer) }
    val document=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> if(uri!=null) model.export(false,uri) }
    val projectDocument=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {uri->if(uri!=null) model.exportProject(uri)}
    val openProject=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri->if(uri!=null) model.importProject(uri)}
    val context=LocalContext.current
    val snack=remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { message -> snack.showSnackbar(context.getString(message));if(model.state.value.message==message) model.dismiss() } }
    fun pick(layer: Boolean) { addingLayer=layer;picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    fun openExported(share: Boolean) {
        val uri=state.exported ?: return
        try {
            val intent=if(share) Intent(Intent.ACTION_SEND).apply { type=context.contentResolver.getType(uri) ?: "image/png";putExtra(Intent.EXTRA_STREAM,uri) }
                else Intent(Intent.ACTION_VIEW).setDataAndType(uri,context.contentResolver.getType(uri) ?: "image/png")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(if(share) Intent.createChooser(intent,context.getString(R.string.share)) else intent)
        } catch(_: Exception) { model.notice(R.string.error_open) }
    }
    fun shareProject() {
        val uri=state.archiveExported ?: return
        try {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type="application/zip";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },context.getString(R.string.share_project)))
        } catch(_: Exception) {model.notice(R.string.error_open)}
    }
    if(exportDialog) AlertDialog(onDismissRequest={exportDialog=false},title={Text(stringResource(R.string.export_title))},text={
        Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.export_note),color=Muted,style=MaterialTheme.typography.bodySmall)
            val project=state.project
            project?.let { Text(stringResource(R.string.dimensions,(it.width*it.crop.width).roundToInt().coerceAtLeast(1),(it.height*it.crop.height).roundToInt().coerceAtLeast(1)),color=Cyan) }
            ExportChoice(R.drawable.ic_image,R.string.export_png,R.string.ui_png_note,Purple) {exportDialog=false;model.export(false)}
            ExportChoice(R.drawable.ic_image,R.string.export_jpeg,R.string.ui_jpeg_note,Cyan) {exportDialog=false;model.export(true)}
            ExportChoice(R.drawable.ic_layers,R.string.export_project,R.string.ui_project_note,Purple) {exportDialog=false;projectDocument.launch("SonFire_${System.currentTimeMillis()}.sfs.zip")}
            ExportChoice(R.drawable.ic_folder,R.string.export_document,R.string.ui_folder_note,Cyan) {exportDialog=false;document.launch("SonFire_${System.currentTimeMillis()}.png")}
        }
    },confirmButton={},dismissButton={TextButton(onClick={exportDialog=false}) { Text(stringResource(R.string.cancel)) }})
    if(textDialog) AlertDialog(onDismissRequest={textDialog=false},title={Text(stringResource(if(editingText) R.string.edit_text else R.string.add_text))},text={
        OutlinedTextField(text,{text=it.take(2000)},label={Text(stringResource(R.string.text_content))},minLines=3,maxLines=8)
    },confirmButton={TextButton(enabled=text.isNotBlank() && !state.busy,onClick={
        if(editingText) model.edit { it.copy(text=text,label=text.take(40)) } else model.addText(text)
        textDialog=false;tool=Tool.TEXT
    }) { Text(stringResource(R.string.apply)) }},dismissButton={TextButton(onClick={textDialog=false}) { Text(stringResource(R.string.cancel)) }})
    if(removeDialog) AlertDialog(onDismissRequest={removeDialog=false},title={Text(stringResource(R.string.remove_layer))},text={Text(stringResource(R.string.remove_note))},
        confirmButton={TextButton(onClick={model.remove();removeDialog=false}) { Text(stringResource(R.string.remove_layer)) }},dismissButton={TextButton(onClick={removeDialog=false}) { Text(stringResource(R.string.cancel)) }})
    state.projects?.let {projects -> ProjectsDialog(projects,state.busy,model::open,{deletingProject=it},model::closeProjects)}
    deletingProject?.let {project -> ProjectRemovalDialog(project,state.busy,{deletingProject=null;model.deleteProject(project.id)},{deletingProject=null})}
    Scaffold(containerColor=Ink,contentWindowInsets=WindowInsets.safeDrawing,snackbarHost={SnackbarHost(snack)},topBar={
        Surface(color=Ink) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal)).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                if(state.project!=null) IconAction(R.drawable.ic_home,R.string.home,!state.busy,model::home)
                else Box(Modifier.size(44.dp).background(Purple.copy(alpha=.07f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center) {Image(painterResource(R.drawable.ic_studio),null,Modifier.size(30.dp))}
                Column(Modifier.weight(1f).padding(start=10.dp)) {
                    Text(stringResource(R.string.ui_studio),style=MaterialTheme.typography.labelSmall,color=Purple,fontWeight=FontWeight.Bold)
                    Text(state.project?.name ?: stringResource(R.string.studio_label),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                }
                if(state.project!=null) {
                    Row(Modifier.background(Color.White.copy(alpha=.035f),RoundedCornerShape(16.dp))) {
                        IconAction(R.drawable.ic_undo,R.string.undo,state.canUndo && !state.busy,model::undo)
                        IconAction(R.drawable.ic_redo,R.string.redo,state.canRedo && !state.busy,model::redo)
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(enabled=!state.busy,onClick={exportDialog=true},shape=RoundedCornerShape(14.dp),colors=IconButtonDefaults.filledTonalIconButtonColors(containerColor=Cyan.copy(alpha=.13f),contentColor=Cyan)) {Glyph(R.drawable.ic_export,stringResource(R.string.export_title))}
                }
                if(state.project==null) Text(stringResource(R.string.home_local_badge),color=Cyan,style=MaterialTheme.typography.labelSmall,modifier=Modifier.background(Cyan.copy(alpha=.08f),RoundedCornerShape(8.dp)).padding(horizontal=9.dp,vertical=5.dp))
                Box {
                    IconAction(R.drawable.ic_more,R.string.options,!state.busy) { menu=true }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        if(state.project!=null) DropdownMenuItem(text={Text(stringResource(R.string.home))},onClick={menu=false;model.home()})
                        DropdownMenuItem(text={Text(stringResource(R.string.new_photo))},onClick={menu=false;pick(false)})
                        DropdownMenuItem(text={Text(stringResource(R.string.import_project))},onClick={menu=false;openProject.launch(arrayOf("*/*"))})
                        DropdownMenuItem(text={Text(stringResource(R.string.projects))},onClick={menu=false;model.showProjects()})
                        if(state.project!=null) {
                            DropdownMenuItem(text={Text(stringResource(R.string.save))},onClick={menu=false;model.save()})
                            DropdownMenuItem(text={Text(stringResource(R.string.delete_project),color=MaterialTheme.colorScheme.error)},onClick={menu=false;deletingProject=state.project})
                        }
                    }
                }
            }
        }
    },bottomBar={if(state.project!=null) ToolBar(tool,state.busy) { tool=it }}) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if(state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Purple)
            val project=state.project
            if(project==null) Welcome(state.busy,{pick(false)},model::showProjects,{openProject.launch(arrayOf("*/*"))})
            else {
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(6.dp).background(if(state.saved) Cyan else Purple,CircleShape))
                    Text(stringResource(if(state.saved) R.string.saved else R.string.saving),style=MaterialTheme.typography.labelSmall,color=Muted,modifier=Modifier.weight(1f))
                    Text(pluralStringResource(R.plurals.ui_layer_count,project.layers.size,project.layers.size),color=Muted,style=MaterialTheme.typography.labelSmall)
                    Text(stringResource(R.string.dimensions,(project.width*project.crop.width).roundToInt().coerceAtLeast(1),(project.height*project.crop.height).roundToInt().coerceAtLeast(1)),Modifier.background(Color.White.copy(alpha=.04f),RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=4.dp),color=Muted,style=MaterialTheme.typography.labelSmall)
                }
                val tools: @Composable ()->Unit = {
                    EditorTools(tool,state,model,brush,changeBrush,selectRectangle,{selectRectangle=it},viewport,changeView,{pick(true)},{editingText=false;text="";textDialog=true},{editingText=true;text=state.layer?.text.orEmpty();textDialog=true},{removeDialog=true})
                }
                BoxWithConstraints(Modifier.weight(1f)) {
                    if(maxWidth>=650.dp) Row(Modifier.fillMaxSize().padding(end=10.dp,bottom=8.dp)) {
                        Workspace(state,model,tool,brush,selectRectangle,viewport,changeView,{tool=Tool.VIEW},Modifier.weight(1f).fillMaxHeight())
                        Inspector(tool,state.layer,panelExpanded,{panelExpanded=!panelExpanded},true,Modifier.width(if(panelExpanded) 316.dp else 60.dp).fillMaxHeight(),tools)
                    } else Column(Modifier.fillMaxSize()) {
                        Workspace(state,model,tool,brush,selectRectangle,viewport,changeView,{tool=Tool.VIEW},Modifier.weight(1f).fillMaxWidth())
                        Inspector(tool,state.layer,panelExpanded,{panelExpanded=!panelExpanded},false,Modifier.fillMaxWidth().padding(horizontal=10.dp).heightIn(max=264.dp),tools)
                    }
                }
                if(state.archiveExported!=null) TextButton(onClick=::shareProject,modifier=Modifier.align(Alignment.End)) {Text(stringResource(R.string.share_project))}
                if(state.exported!=null) Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.End) {
                    TextButton(onClick={openExported(false)}) { Text(stringResource(R.string.open_result)) }
                    TextButton(onClick={openExported(true)}) { Text(stringResource(R.string.share)) }
                }
            }
        }
    }
}
@Composable private fun ExportChoice(icon: Int,title: Int,note: Int,color: Color,action: ()->Unit) {
    Surface(onClick=action,shape=RoundedCornerShape(18.dp),color=color.copy(alpha=.06f),border=BorderStroke(1.dp,color.copy(alpha=.14f))) {
        Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Glyph(icon,tint=color)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title),style=MaterialTheme.typography.titleSmall)
                Text(stringResource(note),style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            Glyph(R.drawable.ic_chevron,modifier=Modifier.size(17.dp).graphicsLayer {rotationZ=-90f},tint=Muted)
        }
    }
}
@Composable internal fun Welcome(busy: Boolean,import: ()->Unit,projects: ()->Unit,openProject: ()->Unit,video: (() -> Unit)?=null) {
    val context=LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>=700.dp
        val hero: @Composable ()->Unit = {
            Box(Modifier.fillMaxWidth().heightIn(min=196.dp).clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF282039),Color(0xFF171D29),SurfaceColor)))
                .border(1.dp,Color.White.copy(alpha=.07f),RoundedCornerShape(28.dp))) {
                Canvas(Modifier.matchParentSize()) {
                    val w=size.width;val h=size.height
                    drawCircle(Purple.copy(alpha=.08f),h*.7f,Offset(w*.93f,h*.22f))
                    drawCircle(Cyan.copy(alpha=.045f),h*.55f,Offset(w*.85f,h*.9f))
                    val center=Offset(w*.83f,h*.52f)
                    rotate(16f,center) {drawRoundRect(Cyan.copy(alpha=.16f),Offset(w*.69f,h*.2f),Size(w*.3f,h*.67f),androidx.compose.ui.geometry.CornerRadius(14f))}
                    rotate(-12f,center) {
                        drawRoundRect(Color(0xFF46405E),Offset(w*.65f,h*.13f),Size(w*.3f,h*.68f),androidx.compose.ui.geometry.CornerRadius(14f))
                        drawCircle(Purple,h*.085f,Offset(w*.86f,h*.32f))
                        val mountain=androidx.compose.ui.graphics.Path().apply {moveTo(w*.68f,h*.68f);lineTo(w*.76f,h*.41f);lineTo(w*.83f,h*.57f);lineTo(w*.89f,h*.46f);lineTo(w*.93f,h*.68f);close()}
                        drawPath(mountain,Cyan.copy(alpha=.8f))
                        drawLine(Color.White.copy(alpha=.25f),Offset(w*.69f,h*.73f),Offset(w*.8f,h*.73f),2f)
                    }
                }
                Column(Modifier.fillMaxWidth(.68f).padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.home_eyebrow),color=Cyan,style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold)
                    Text(stringResource(R.string.home_headline),style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold,color=Color(0xFFF0EDF8))
                    Text(stringResource(R.string.home_hero_note),color=Color(0xFFC0BDD0),style=MaterialTheme.typography.bodySmall)
                }
            }
        }
        val actions: @Composable ()->Unit = {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal=2.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(stringResource(R.string.home_start),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                    Text(stringResource(R.string.home_photo_video),color=Muted,style=MaterialTheme.typography.labelSmall)
                }
                HomeAction(R.drawable.ic_image,R.string.new_photo,R.string.home_photo_note,Purple,!busy,import)
                HomeAction(R.drawable.ic_video,R.string.video_open,R.string.home_video_note,Cyan,!busy) {if(video!=null) video() else context.startActivity(Intent(context,VideoActivity::class.java))}
                Spacer(Modifier.height(2.dp))
                Surface(shape=RoundedCornerShape(22.dp),color=SurfaceColor.copy(alpha=.75f),border=BorderStroke(1.dp,Color.White.copy(alpha=.065f))) {
                    Column {
                        Row(Modifier.fillMaxWidth().clickable(enabled=!busy,role=Role.Button,onClick=projects).padding(16.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).background(Purple.copy(alpha=.09f),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center) {Glyph(R.drawable.ic_folder,tint=Purple)}
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.projects),fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.home_projects_note),color=Muted,style=MaterialTheme.typography.bodySmall)
                            }
                            Glyph(R.drawable.ic_chevron,modifier=Modifier.size(18.dp).graphicsLayer {rotationZ=-90f},tint=Muted)
                        }
                        HorizontalDivider(Modifier.padding(horizontal=16.dp),color=Color.White.copy(alpha=.06f))
                        TextButton(onClick=openProject,enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(12.dp)) {
                            Glyph(R.drawable.ic_import,modifier=Modifier.size(18.dp));Spacer(Modifier.width(10.dp));Text(stringResource(R.string.import_project),style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                    Box(Modifier.size(5.dp).background(Cyan,CircleShape));Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_local),color=Muted,style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        if(wide) Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),horizontalArrangement=Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f)) {hero()}
            Column(Modifier.weight(1f)) {actions()}
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(24.dp)) {
            hero();actions()
        }
    }
}
@Composable private fun HomeAction(icon: Int,title: Int,note: Int,accent: Color,enabled: Boolean,action: ()->Unit) {
    Surface(onClick=action,enabled=enabled,shape=RoundedCornerShape(22.dp),color=SurfaceColor,
        border=BorderStroke(1.dp,accent.copy(alpha=if(enabled) .22f else .08f))) {
        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(alpha=.09f),Color.Transparent))).padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(50.dp).background(accent.copy(alpha=.13f),RoundedCornerShape(16.dp)).border(1.dp,accent.copy(alpha=.16f),RoundedCornerShape(16.dp)),contentAlignment=Alignment.Center) {
                Glyph(icon,tint=accent.copy(alpha=if(enabled) 1f else .4f),modifier=Modifier.size(25.dp))
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(stringResource(title),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,color=if(enabled) Color(0xFFF0EDF8) else Muted)
                Text(stringResource(note),style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            Glyph(R.drawable.ic_chevron,modifier=Modifier.size(18.dp).graphicsLayer {rotationZ=-90f},tint=accent)
        }
    }
}
@Composable private fun ToolBar(selected: Tool,busy: Boolean,change: (Tool)->Unit) {
    val label=stringResource(R.string.toolbar_label)
    val scroll=rememberScrollState()
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom+WindowInsetsSides.Horizontal)).padding(horizontal=10.dp,vertical=8.dp)) {
        Surface(color=Color(0xFF151622),shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,Color.White.copy(alpha=.07f)),shadowElevation=8.dp) {
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll).semantics {contentDescription=label}.padding(6.dp),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                Tool.entries.forEach { tool ->
                    val active=tool==selected
                    val color by animateColorAsState(if(active) Purple else Muted,label="tool color")
                    Column(Modifier.widthIn(min=66.dp).clip(RoundedCornerShape(18.dp)).background(if(active) Purple.copy(alpha=.13f) else Color.Transparent)
                        .clickable(enabled=!busy,role=Role.Tab) {change(tool)}.padding(horizontal=10.dp,vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Glyph(tool.icon,tint=color,modifier=Modifier.size(21.dp))
                        Text(stringResource(tool.label),style=MaterialTheme.typography.labelSmall,color=color,fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
@Composable private fun Inspector(tool: Tool,layer: Layer?,expanded: Boolean,toggle: ()->Unit,wide: Boolean,modifier: Modifier,content: @Composable ()->Unit) {
    val label=stringResource(R.string.tool_panel_label)
    Surface(modifier,color=SurfaceColor,shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,Color.White.copy(alpha=.065f))) {
        Column {
            if(wide && !expanded) Column(Modifier.fillMaxWidth().padding(top=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                IconAction(R.drawable.ic_chevron,R.string.ui_expand,action=toggle)
                Glyph(tool.icon,tint=Purple)
            } else Row(Modifier.fillMaxWidth().padding(start=14.dp,end=4.dp,top=4.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).background(Purple.copy(alpha=.1f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {Glyph(tool.icon,tint=Purple,modifier=Modifier.size(18.dp))}
                Column(Modifier.weight(1f)) {
                    Text(stringResource(tool.label),fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall)
                    if(tool!=Tool.LAYERS && tool!=Tool.CROP) layer?.let {Text(it.label,color=Muted,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)}
                }
                IconButton(onClick=toggle) {Glyph(R.drawable.ic_chevron,stringResource(if(expanded) R.string.ui_collapse else R.string.ui_expand),Modifier.size(20.dp).graphicsLayer {rotationZ=if(expanded) 180f else 0f},Muted)}
            }
            if(expanded) {
                HorizontalDivider(color=Color.White.copy(alpha=.045f))
                key(tool) {
                    Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()).semantics {contentDescription=label}.padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {content()}
                }
            }
        }
    }
}
@Composable private fun Workspace(state: StudioState,model: StudioModel,tool: Tool,brush: BrushOptions,rectangle: Boolean,viewport: Viewport,changeView: (Viewport)->Unit,navigate: ()->Unit,modifier: Modifier) {
    val project=state.project ?: return
    val contextCompare=stringResource(R.string.compare_open)
    var comparing by rememberSaveable(project.id) {mutableStateOf(false)}
    var split by rememberSaveable(project.id) {mutableFloatStateOf(.5f)}
    val density=LocalDensity.current
    val movable=tool==Tool.TRANSFORM && !comparing
    val layer=state.layer
    val drawing=(!comparing && !state.busy && layer?.visible==true && ((tool==Tool.PAINT && layer.kind==LayerKind.PAINT) || (tool==Tool.MASK && layer.kind==LayerKind.IMAGE && layer.maskEnabled)))
    var trail by remember(project.id,state.selected,tool) {mutableStateOf(emptyList<Offset>())}
    val latestView by rememberUpdatedState(viewport)
    BoxWithConstraints(modifier.clipToBounds().background(Color(0xFF0E0F18)).padding(14.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val step=with(density) {24.dp.toPx()}
            var x=0f;while(x<size.width) {drawLine(Color.White.copy(alpha=.025f),Offset(x,0f),Offset(x,size.height));x+=step}
            var y=0f;while(y<size.height) {drawLine(Color.White.copy(alpha=.025f),Offset(0f,y),Offset(size.width,y));y+=step}
        }
        val ratio=project.width*project.crop.width/(project.height*project.crop.height)
        val width=minOf(maxWidth,maxHeight*ratio)
        val height=width/ratio
        val widthPx=with(density) {width.toPx()};val heightPx=with(density) {height.toPx()}
        val viewWidth=with(density) {maxWidth.toPx()};val viewHeight=with(density) {maxHeight.toPx()}
        val actual=viewport.clamp(widthPx,heightPx,viewWidth,viewHeight)
        if(tool==Tool.VIEW && !state.busy) Box(Modifier.fillMaxSize().pointerInput(project.id,widthPx,heightPx) {
            detectTransformGestures {centroid,pan,zoom,_ ->
                val next=latestView.clamp(widthPx,heightPx,viewWidth,viewHeight).gesture(centroid.x/size.width,centroid.y/size.height,pan.x/size.width,pan.y/size.height,zoom)
                changeView(next.clamp(widthPx,heightPx,viewWidth,viewHeight))
            }
        })
        val canvasLabel=stringResource(R.string.drawing_surface)
        Box(Modifier.width(width).height(height).graphicsLayer {
            scaleX=actual.zoom;scaleY=actual.zoom;translationX=actual.x*viewWidth;translationY=actual.y*viewHeight
        }.clip(RoundedCornerShape(4.dp)).semantics {contentDescription=canvasLabel}.then(
            if(tool==Tool.SELECT && !state.busy && !comparing) Modifier.pointerInput(project.id,rectangle,project.crop) {
                awaitEachGesture {
                    val down=awaitFirstDown();down.consume()
                    val samples=StrokeSamples(128)
                    fun add(position: Offset) {
                        val point=BrushPoint((position.x/size.width.coerceAtLeast(1)).coerceIn(0f,1f),(position.y/size.height.coerceAtLeast(1)).coerceIn(0f,1f))
                        if(rectangle) trail=if(trail.isEmpty()) listOf(Offset(point.x,point.y)) else listOf(trail.first(),Offset(point.x,point.y))
                        else {samples.add(point);trail=samples.points.map {Offset(it.x,it.y)}}
                    }
                    add(down.position)
                    var cancelled=false
                    try {
                        var pressed=true
                        while(pressed) {
                            val event=awaitPointerEvent()
                            val change=event.changes.find {it.id==down.id}
                            if(event.changes.count {it.pressed}>1 || change==null || change.isConsumed) {cancelled=true;break}
                            add(change.position);change.consume();pressed=change.pressed
                        }
                        if(!cancelled) {
                            val screen=if(rectangle) PolygonSelection.rectangle(BrushPoint(trail.first().x,trail.first().y),BrushPoint(trail.last().x,trail.last().y)).points else samples.points
                            val points=screen.map {BrushPoint(project.crop.left+it.x*project.crop.width,project.crop.top+it.y*project.crop.height)}
                            model.selection(PolygonSelection(points))
                        }
                    } finally {trail=emptyList()}
                }
            } else if(drawing) Modifier.pointerInput(project.id,layer.id,tool,brush) {
                awaitEachGesture {
                    val down=awaitFirstDown();down.consume()
                    val samples=StrokeSamples()
                    fun add(position: Offset) {
                        val u=(position.x/size.width.coerceAtLeast(1)).coerceIn(0f,1f)
                        val v=(position.y/size.height.coerceAtLeast(1)).coerceIn(0f,1f)
                        samples.add(BrushGeometry.local(project,layer,u,v))
                        trail=(trail+Offset(u,v)).let {if(it.size>512) it.filterIndexed {index,_ ->index%2==0} else it}
                    }
                    add(down.position)
                    var cancelled=false
                    try {
                        var pressed=true
                        while(pressed) {
                            val event=awaitPointerEvent()
                            if(event.changes.count {it.pressed}>1) {cancelled=true;break}
                            val change=event.changes.find {it.id==down.id}
                            // Compose synthesizes ACTION_CANCEL as an already-consumed up event.
                            if(change==null || change.isConsumed) {cancelled=true;break}
                            add(change.position);change.consume();pressed=change.pressed
                        }
                        if(!cancelled) model.stroke(layer.id,BrushStroke(samples.points,BrushGeometry.width(project,layer,brush.size),brush.color,brush.opacity,
                            if(tool==Tool.MASK) !brush.restore else brush.erase),tool==Tool.MASK)
                    } finally {trail=emptyList()}
                }
            } else if(movable && !state.busy) Modifier.pointerInput(project.id,state.selected) {
                detectDragGestures(onDragStart={model.beginMove()},onDragCancel={model.endMove(true)},onDragEnd={model.endMove()}) {change,amount ->
                    change.consume();model.move(amount.x/size.width.coerceAtLeast(1),amount.y/size.height.coerceAtLeast(1))
                }
            } else Modifier)) {
            Canvas(Modifier.fillMaxSize()) {
                val cell=with(density) {12.dp.toPx()}
                drawRect(Color(0xFF2A2B36))
                var y=0;while(y*cell<size.height) { var x=0;while(x*cell<size.width) {
                    if((x+y)%2==0) drawRect(Color(0xFF353642),Offset(x*cell,y*cell),Size(cell,cell));x++ };y++ }
            }
            state.preview?.let { Image(it.asImageBitmap(),stringResource(R.string.canvas_preview),Modifier.fillMaxSize()) }
            if(comparing) state.original?.let { original -> Canvas(Modifier.fillMaxSize()) {
                drawContext.canvas.save()
                drawContext.canvas.clipRect(0f,0f,size.width*split,size.height)
                drawImage(original.asImageBitmap(),dstSize=androidx.compose.ui.unit.IntSize(size.width.roundToInt(),size.height.roundToInt()))
                drawContext.canvas.restore()
                drawLine(Cyan,Offset(size.width*split,0f),Offset(size.width*split,size.height),2f)
            } }
            if(project.selection!=null && !comparing) Canvas(Modifier.fillMaxSize()) {
                val selection=project.selection
                val path=androidx.compose.ui.graphics.Path().apply {
                    val first=selection.points.first();moveTo((first.x-project.crop.left)/project.crop.width*size.width,(first.y-project.crop.top)/project.crop.height*size.height)
                    selection.points.drop(1).forEach {lineTo((it.x-project.crop.left)/project.crop.width*size.width,(it.y-project.crop.top)/project.crop.height*size.height)};close()
                }
                drawPath(path,Purple,style=androidx.compose.ui.graphics.drawscope.Stroke(width=2f/actual.zoom,pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f/actual.zoom,5f/actual.zoom))))
                if(selection.inverted) drawRect(Purple,style=androidx.compose.ui.graphics.drawscope.Stroke(width=2f/actual.zoom,pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f/actual.zoom,5f/actual.zoom))))
            }
            if(trail.isNotEmpty() && tool==Tool.SELECT) Canvas(Modifier.fillMaxSize()) {
                val points=if(rectangle) PolygonSelection.rectangle(BrushPoint(trail.first().x,trail.first().y),BrushPoint(trail.last().x,trail.last().y)).points else trail.map {BrushPoint(it.x,it.y)}
                val path=androidx.compose.ui.graphics.Path().apply {moveTo(points.first().x*size.width,points.first().y*size.height);points.drop(1).forEach {lineTo(it.x*size.width,it.y*size.height)};close()}
                drawPath(path,Cyan.copy(alpha=.12f));drawPath(path,Cyan,style=androidx.compose.ui.graphics.drawscope.Stroke(2f/actual.zoom))
            }
            if(trail.isNotEmpty() && tool!=Tool.SELECT) Canvas(Modifier.fillMaxSize()) {
                val color=if(tool==Tool.MASK) {if(brush.restore) Cyan else Color(0xFFFF6F91)} else if(brush.erase) Color(0xFFFF6F91) else Color(brush.color)
                val strokeWidth=brush.size/project.width/project.crop.width*size.width
                val points=trail.map {Offset(it.x*size.width,it.y*size.height)}
                if(points.size==1) drawCircle(color.copy(alpha=brush.opacity*.6f),strokeWidth/2,points.first())
                else points.zipWithNext().forEach {(a,b)->drawLine(color.copy(alpha=brush.opacity*.6f),a,b,strokeWidth,androidx.compose.ui.graphics.StrokeCap.Round)}
            }
        }
        Surface(Modifier.align(Alignment.TopCenter),color=Ink.copy(alpha=.90f),shape=RoundedCornerShape(18.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                IconAction(R.drawable.ic_hand,R.string.view_navigation,!state.busy,navigate)
                IconAction(R.drawable.ic_minus,R.string.zoom_out,!state.busy && viewport.zoom>1f) {changeView(actual.zoomTo(actual.zoom/1.25f).clamp(widthPx,heightPx,viewWidth,viewHeight))}
                Text(stringResource(R.string.zoom_value,(viewport.zoom*100).roundToInt()),style=MaterialTheme.typography.labelMedium,color=Purple)
                IconAction(R.drawable.ic_add,R.string.zoom_in,!state.busy && viewport.zoom<8f) {changeView(actual.zoomTo(actual.zoom*1.25f).clamp(widthPx,heightPx,viewWidth,viewHeight))}
                IconAction(R.drawable.ic_fit,R.string.fit_view,!state.busy) {changeView(Viewport())}
            }
        }
        Column(Modifier.align(Alignment.BottomStart).widthIn(max=280.dp).background(Ink.copy(alpha=.9f),RoundedCornerShape(14.dp)).padding(horizontal=8.dp)) {
            TextButton(onClick={comparing=!comparing},enabled=state.original!=null && !state.rendering) {Text(stringResource(if(comparing) R.string.compare_close else R.string.compare_open))}
            if(comparing) {Text(stringResource(R.string.compare_note),color=Muted,style=MaterialTheme.typography.labelSmall);Slider(value=split,onValueChange={split=it},modifier=Modifier.semantics {contentDescription=contextCompare})}
        }
        if(state.rendering) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(18.dp),strokeWidth=2.dp,color=Purple)
        if(drawing) Text(stringResource(R.string.paint_hint),Modifier.align(Alignment.BottomCenter).background(Ink.copy(alpha=.8f),RoundedCornerShape(10.dp)).padding(8.dp),color=Muted,style=MaterialTheme.typography.labelSmall)
        if(movable) Text(stringResource(R.string.drag_hint),Modifier.align(Alignment.BottomCenter).background(Ink.copy(alpha=.8f),RoundedCornerShape(10.dp)).padding(8.dp),color=Muted,style=MaterialTheme.typography.labelSmall)
    }
}

@Composable private fun EditorTools(tool: Tool,state: StudioState,model: StudioModel,brush: BrushOptions,changeBrush: (BrushOptions)->Unit,rectangle: Boolean,chooseRectangle: (Boolean)->Unit,viewport: Viewport,changeView: (Viewport)->Unit,addImage: ()->Unit,addText: ()->Unit,editText: ()->Unit,remove: ()->Unit) {
    val project=state.project ?: return
    val layer=state.layer
    val enabled=!state.busy
    when(tool) {
        Tool.SELECT -> SelectionPanel(state,model,rectangle,chooseRectangle)
        Tool.VIEW -> {
            Text(stringResource(R.string.view_hint),color=Muted,style=MaterialTheme.typography.bodySmall)
            ValueSlider(R.string.tool_view,viewport.zoom,1f..8f,enabled,stringResource(R.string.zoom_value,(viewport.zoom*100).roundToInt())) {changeView(viewport.zoomTo(it))}
            OutlinedButton(enabled=enabled,onClick={changeView(Viewport())},modifier=Modifier.fillMaxWidth()) {Text(stringResource(R.string.fit_view))}
        }
        Tool.PAINT, Tool.MASK -> BrushPanel(tool,layer,project.layers.size,enabled,brush,changeBrush,model)
        Tool.LAYERS -> {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled=enabled && project.layers.size<12,onClick=addImage,modifier=Modifier.weight(1f)) { Glyph(R.drawable.ic_image);Spacer(Modifier.width(6.dp));Text(stringResource(R.string.add_image)) }
                OutlinedButton(enabled=enabled && project.layers.size<12,onClick=addText,modifier=Modifier.weight(1f)) { Glyph(R.drawable.ic_text);Spacer(Modifier.width(6.dp));Text(stringResource(R.string.add_text)) }
            }
            project.layers.reversed().forEach { entry ->
                Surface(onClick={model.select(entry.id)},enabled=enabled,shape=RoundedCornerShape(14.dp),color=if(entry.id==state.selected) Purple.copy(alpha=.13f) else Ink.copy(alpha=.4f),border=BorderStroke(1.dp,if(entry.id==state.selected) Purple.copy(alpha=.5f) else Color.Transparent)) {
                    Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(36.dp).background(if(entry.id==state.selected) Purple.copy(alpha=.15f) else Color.White.copy(alpha=.035f),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                            Glyph(when(entry.kind) {LayerKind.TEXT->R.drawable.ic_text;LayerKind.PAINT->R.drawable.ic_brush;else->R.drawable.ic_image},tint=if(entry.id==state.selected) Purple else Muted,modifier=Modifier.size(19.dp))
                        }
                        Column(Modifier.weight(1f).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Text(entry.label,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
                            Text(stringResource(when(entry.kind) {LayerKind.TEXT->R.string.text_layer;LayerKind.PAINT->R.string.paint_layer;else->R.string.add_image}),color=Muted,style=MaterialTheme.typography.labelSmall)
                        }
                        IconAction(if(entry.visible) R.drawable.ic_eye else R.drawable.ic_hidden,if(entry.visible) R.string.hide_layer else R.string.show_layer,enabled) {
                            model.select(entry.id);model.edit { it.copy(visible=!it.visible) }
                        }
                    }
                }
            }
            if(layer!=null) {
                val index=project.layers.indexOfFirst { it.id==layer.id }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    IconAction(R.drawable.ic_up,R.string.layer_up,enabled && index<project.layers.lastIndex) { model.reorder(1) }
                    IconAction(R.drawable.ic_down,R.string.layer_down,enabled && index>0) { model.reorder(-1) }
                    IconAction(R.drawable.ic_duplicate,R.string.duplicate,enabled && project.layers.size<12,model::duplicate)
                    IconAction(R.drawable.ic_trash,R.string.remove_layer,enabled,remove)
                }
                ValueSlider(R.string.opacity,layer.opacity,0f..1f,enabled,"${(layer.opacity*100).roundToInt()} %") { value -> model.edit { it.copy(opacity=value) } }
                Text(stringResource(R.string.blend_mode),style=MaterialTheme.typography.labelMedium,color=Muted)
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(Mix.NORMAL to R.string.mix_normal,Mix.MULTIPLY to R.string.mix_multiply,Mix.SCREEN to R.string.mix_screen).forEach { (mix,label) ->
                        FilterChip(selected=layer.mix==mix,enabled=enabled,onClick={model.edit { it.copy(mix=mix) }},label={Text(stringResource(label))})
                    }
                }
            }
        }
        Tool.TEXT -> {
            FilledTonalButton(enabled=enabled && project.layers.size<12,onClick=addText,modifier=Modifier.fillMaxWidth()) { Glyph(R.drawable.ic_add);Spacer(Modifier.width(8.dp));Text(stringResource(R.string.add_text)) }
            if(layer?.kind==LayerKind.TEXT) {
                OutlinedButton(enabled=enabled,onClick=editText,modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.edit_text)) }
                ValueSlider(R.string.text_size,layer.textSize,.02f..0.4f,enabled,"${(layer.textSize*project.width).roundToInt()} px") { value -> model.edit { it.copy(textSize=value) } }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    listOf(AndroidColor.WHITE,AndroidColor.BLACK,0xFFB9A0FF.toInt(),0xFF71E4D1.toInt(),0xFFFFC56E.toInt(),0xFFFF6F91.toInt()).forEachIndexed { index,color ->
                        val name=stringResource(listOf(R.string.color_white,R.string.color_black,R.string.color_purple,R.string.color_cyan,R.string.color_gold,R.string.color_pink)[index])
                        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(color)).border(if(layer.color==color) 3.dp else 1.dp,if(layer.color==color) Purple else Muted,CircleShape)
                            .clickable(enabled=enabled,role=Role.Button) { model.edit { it.copy(color=color) } }.semantics { contentDescription=name })
                    }
                }
            } else Text(stringResource(R.string.choose_text),color=Muted,style=MaterialTheme.typography.bodySmall)
        }
        Tool.CROP -> {
            Text(stringResource(R.string.crop_note),color=Muted,style=MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(R.string.crop_original to null,R.string.crop_square to 1f,R.string.crop_portrait to .8f,R.string.crop_wide to (16f/9f)).forEach { (label,ratio) ->
                    val crop=ratio?.let {Crop.aspect(project.width,project.height,it)} ?: Crop()
                    FilterChip(selected=project.crop==crop,enabled=enabled,onClick={model.crop(ratio)},label={Text(stringResource(label))})
                }
            }
        }
        Tool.TRANSFORM -> {
            if(layer==null) Text(stringResource(R.string.choose_layer),color=Muted)
            else {
                Text(stringResource(R.string.drag_hint),color=Muted,style=MaterialTheme.typography.bodySmall)
                ValueSlider(R.string.scale,layer.scale,.05f..4f,enabled,"${(layer.scale*100).roundToInt()} %") { value -> model.edit { it.copy(scale=value) } }
                ValueSlider(R.string.rotation,layer.angle,-180f..180f,enabled,"${layer.angle.roundToInt()}°") { value -> model.edit { it.copy(angle=value) } }
                ValueSlider(R.string.position_x,layer.x,0f..1f,enabled,"${(layer.x*100).roundToInt()} %") { value -> model.edit { it.copy(x=value) } }
                ValueSlider(R.string.position_y,layer.y,0f..1f,enabled,"${(layer.y*100).roundToInt()} %") { value -> model.edit { it.copy(y=value) } }
                OutlinedButton(enabled=enabled,onClick={model.edit { it.copy(x=.5f,y=.5f,scale=1f,angle=0f) }},modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.reset_transform)) }
            }
        }
        Tool.ADJUST -> {
            if(layer?.kind!=LayerKind.IMAGE) Text(stringResource(R.string.choose_image),color=Muted)
            else {
                var local by rememberSaveable(project.id,layer.id) {mutableStateOf(false)}
                var e by rememberSaveable(project.id,layer.id) {mutableFloatStateOf(0f)}
                var c by rememberSaveable(project.id,layer.id) {mutableFloatStateOf(1f)}
                var sat by rememberSaveable(project.id,layer.id) {mutableFloatStateOf(1f)}
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(stringResource(R.string.local_mode),Modifier.weight(1f))
                    Switch(checked=local && project.selection!=null,onCheckedChange={local=it},enabled=enabled && project.selection!=null)
                }
                if(local && project.selection!=null) {
                    Text(stringResource(R.string.local_note),color=Muted,style=MaterialTheme.typography.bodySmall)
                    ValueSlider(R.string.exposure,e,-1f..1f,enabled,"${(e*100).roundToInt()}") {e=it}
                    ValueSlider(R.string.contrast,c,0f..2f,enabled,"${(c*100).roundToInt()} %") {c=it}
                    ValueSlider(R.string.saturation,sat,0f..2f,enabled,"${(sat*100).roundToInt()} %") {sat=it}
                    Button(enabled=enabled && layer.localAdjustments.size<32 && (e!=0f || c!=1f || sat!=1f),onClick={model.adjustSelection(e,c,sat);e=0f;c=1f;sat=1f}) {Text(stringResource(R.string.local_apply))}
                } else {
                ValueSlider(R.string.exposure,layer.exposure,-1f..1f,enabled,"${(layer.exposure*100).roundToInt()}") { value -> model.edit { it.copy(exposure=value) } }
                ValueSlider(R.string.contrast,layer.contrast,0f..2f,enabled,"${(layer.contrast*100).roundToInt()} %") { value -> model.edit { it.copy(contrast=value) } }
                ValueSlider(R.string.saturation,layer.saturation,0f..2f,enabled,"${(layer.saturation*100).roundToInt()} %") { value -> model.edit { it.copy(saturation=value) } }
                TextButton(enabled=enabled,onClick={model.edit { it.copy(exposure=0f,contrast=1f,saturation=1f) }}) { Text(stringResource(R.string.reset_adjustments)) }
                }
                if(layer.localAdjustments.isNotEmpty()) TextButton(enabled=enabled,onClick={model.edit {it.copy(localAdjustments=emptyList())}}) {Text(stringResource(R.string.local_clear))}
            }
        }
        Tool.FILTER -> {
            if(layer?.kind!=LayerKind.IMAGE) Text(stringResource(R.string.choose_image),color=Muted)
            else {
                Text(stringResource(R.string.filters_note),color=Muted,style=MaterialTheme.typography.bodySmall)
                val presets=listOf(R.string.preset_natural to Triple(0f,1f,1f),R.string.preset_mono to Triple(0f,1.15f,0f),
                    R.string.preset_soft to Triple(.08f,.85f,.75f),R.string.preset_pop to Triple(0f,1.2f,1.5f),R.string.preset_cinema to Triple(-.05f,1.35f,.65f),R.string.preset_fade to Triple(.1f,.7f,.8f))
                presets.chunked(3).forEach { row ->
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label,values) ->
                            val selected=layer.exposure==values.first && layer.contrast==values.second && layer.saturation==values.third
                            OutlinedButton(enabled=enabled,onClick={model.edit { it.copy(exposure=values.first,contrast=values.second,saturation=values.third) }},modifier=Modifier.weight(1f),shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,if(selected) Purple else Muted.copy(alpha=.3f)),contentPadding=PaddingValues(6.dp)) {
                                Text(stringResource(label),maxLines=2,style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun ValueSlider(label: Int,value: Float,range: ClosedFloatingPointRange<Float>,enabled: Boolean,display: String,commit: (Float)->Unit) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableFloatStateOf(value.coerceIn(range)) }
    LaunchedEffect(value,editing) { if(!editing) draft=value.coerceIn(range) }
    val name=stringResource(label)
    Column {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(name,style=MaterialTheme.typography.bodySmall,color=Muted)
            Text(if(editing) if(range.endInclusive==1f && range.start==0f) "${(draft*100).roundToInt()} %" else String.format(java.util.Locale.FRANCE,"%.2f",draft) else display,modifier=Modifier.background(Purple.copy(alpha=.09f),RoundedCornerShape(7.dp)).padding(horizontal=7.dp,vertical=3.dp),style=MaterialTheme.typography.labelMedium,color=Purple)
        }
        Slider(value=draft,onValueChange={editing=true;draft=it},onValueChangeFinished={editing=false;commit(draft)},enabled=enabled,valueRange=range,
            modifier=Modifier.fillMaxWidth().semantics { contentDescription=name })
    }
}

@Composable private fun BrushPanel(tool: Tool,layer: Layer?,layerCount: Int,enabled: Boolean,brush: BrushOptions,change: (BrushOptions)->Unit,model: StudioModel) {
    var clear by remember {mutableStateOf(false)}
    val mask=tool==Tool.MASK
    if(clear) AlertDialog(onDismissRequest={clear=false},title={Text(stringResource(R.string.reset_mask))},text={Text(stringResource(R.string.reset_mask_note))},
        confirmButton={TextButton(enabled=enabled,onClick={clear=false;model.clearMask()}) {Text(stringResource(R.string.apply))}},dismissButton={TextButton(onClick={clear=false}) {Text(stringResource(R.string.cancel))}})
    if(!mask) FilledTonalButton(enabled=enabled && layerCount<12,onClick=model::addPaintLayer,modifier=Modifier.fillMaxWidth()) {
        Glyph(R.drawable.ic_add);Spacer(Modifier.width(8.dp));Text(stringResource(R.string.add_paint_layer))
    }
    val compatible=if(mask) layer?.kind==LayerKind.IMAGE else layer?.kind==LayerKind.PAINT
    if(!compatible || layer==null) {
        Text(stringResource(if(mask) R.string.choose_mask_image else R.string.choose_paint_layer),color=Muted,style=MaterialTheme.typography.bodySmall)
        return
    }
    if(layer?.visible!=true) Text(stringResource(R.string.paint_hidden),color=Color(0xFFFFC56E),style=MaterialTheme.typography.bodySmall)
    if(mask) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.mask_enabled),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            Switch(checked=layer.maskEnabled,enabled=enabled,onCheckedChange={value->model.edit {it.copy(maskEnabled=value)}})
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(selected=!brush.restore,enabled=enabled,onClick={change(brush.copy(restore=false))},label={Text(stringResource(R.string.mask_hide))})
            FilterChip(selected=brush.restore,enabled=enabled,onClick={change(brush.copy(restore=true))},label={Text(stringResource(R.string.mask_reveal))})
        }
    } else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=!brush.erase,enabled=enabled,onClick={change(brush.copy(erase=false))},label={Text(stringResource(R.string.tool_paint))})
        FilterChip(selected=brush.erase,enabled=enabled,onClick={change(brush.copy(erase=true))},label={Text(stringResource(R.string.eraser))})
    }
    ValueSlider(R.string.brush_size,brush.size,2f..160f,enabled,"${brush.size.roundToInt()} px") {change(brush.copy(size=it))}
    ValueSlider(R.string.brush_opacity,brush.opacity,.05f..1f,enabled,"${(brush.opacity*100).roundToInt()} %") {change(brush.copy(opacity=it))}
    if(!mask && !brush.erase) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(AndroidColor.WHITE,AndroidColor.BLACK,0xFFB9A0FF.toInt(),0xFF71E4D1.toInt(),0xFFFFC56E.toInt(),0xFFFF6F91.toInt()).forEachIndexed {index,color ->
            val label=stringResource(listOf(R.string.color_white,R.string.color_black,R.string.color_purple,R.string.color_cyan,R.string.color_gold,R.string.color_pink)[index])
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(color)).border(if(brush.color==color) 3.dp else 1.dp,Purple,CircleShape)
                .clickable(enabled=enabled,role=Role.Button) {change(brush.copy(color=color))}.semantics {contentDescription=label})
        }
    }
    Text(stringResource(if(mask) R.string.mask_hint else R.string.brush_note),color=Muted,style=MaterialTheme.typography.bodySmall)
    if(mask && (layer.mask.isNotEmpty() || layer.selectionMask!=null)) TextButton(enabled=enabled,onClick={clear=true}) {Text(stringResource(R.string.reset_mask))}
}

@Composable private fun SelectionPanel(state: StudioState,model: StudioModel,rectangle: Boolean,choose: (Boolean)->Unit) {
    val enabled=!state.busy
    val selection=state.project?.selection
    var replace by remember {mutableStateOf(false)}
    if(replace) AlertDialog(onDismissRequest={replace=false},title={Text(stringResource(R.string.replace_mask))},text={Text(stringResource(R.string.replace_mask_note))},
        confirmButton={TextButton(enabled=enabled,onClick={replace=false;model.maskFromSelection()}) {Text(stringResource(R.string.apply))}},dismissButton={TextButton(onClick={replace=false}) {Text(stringResource(R.string.cancel))}})
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=rectangle,enabled=enabled,onClick={choose(true)},label={Text(stringResource(R.string.selection_rectangle))})
        FilterChip(selected=!rectangle,enabled=enabled,onClick={choose(false)},label={Text(stringResource(R.string.selection_lasso))})
    }
    Text(stringResource(R.string.selection_hint),color=Muted,style=MaterialTheme.typography.bodySmall)
    if(selection!=null) {
        Text(stringResource(if(selection.inverted) R.string.selection_outside else R.string.selection_inside),color=Cyan,style=MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled=enabled,onClick=model::invertSelection,modifier=Modifier.weight(1f)) {Text(stringResource(R.string.selection_invert))}
            OutlinedButton(enabled=enabled,onClick={model.selection(null)},modifier=Modifier.weight(1f)) {Text(stringResource(R.string.selection_clear))}
        }
        Button(enabled=enabled && state.layer?.kind==LayerKind.IMAGE,onClick={
            val layer=state.layer ?: return@Button
            if(layer.mask.isNotEmpty() || layer.selectionMask!=null) replace=true else model.maskFromSelection()
        },modifier=Modifier.fillMaxWidth()) {Text(stringResource(R.string.selection_mask))}
        if(state.layer?.kind!=LayerKind.IMAGE) Text(stringResource(R.string.choose_mask_image),color=Muted,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun ProjectsDialog(projects: List<Project>,busy: Boolean,open: (Project)->Unit,remove: (Project)->Unit,close: ()->Unit) {
    AlertDialog(onDismissRequest=close,icon={Glyph(R.drawable.ic_folder,tint=Purple)},title={Text(stringResource(R.string.projects))},text={
        Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(projects.isEmpty()) Column(Modifier.fillMaxWidth().background(Purple.copy(alpha=.05f),RoundedCornerShape(18.dp)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Glyph(R.drawable.ic_layers,tint=Purple,modifier=Modifier.size(32.dp))
                Text(stringResource(R.string.no_projects),color=Muted,style=MaterialTheme.typography.bodyMedium)
            }
            projects.forEach {project ->
                OutlinedCard(onClick={open(project)},enabled=!busy,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,Purple.copy(alpha=.14f))) {
                    Row(Modifier.fillMaxWidth().padding(start=14.dp,top=8.dp,bottom=8.dp,end=2.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(project.name,fontWeight=FontWeight.SemiBold)
                            Text(stringResource(R.string.project_details,project.width,project.height,project.layers.size),color=Muted,style=MaterialTheme.typography.bodySmall)
                        }
                        IconButton(enabled=!busy,onClick={remove(project)}) {Glyph(R.drawable.ic_trash,stringResource(R.string.delete_project_named,project.name),tint=MaterialTheme.colorScheme.error)}
                    }
                }
            }
        }
    },confirmButton={TextButton(onClick=close,enabled=!busy) {Text(stringResource(R.string.close))}})
}
@Composable internal fun ProjectRemovalDialog(project: Project,busy: Boolean,confirm: ()->Unit,dismiss: ()->Unit) {
    AlertDialog(onDismissRequest=dismiss,icon={Glyph(R.drawable.ic_trash,tint=MaterialTheme.colorScheme.error)},
        title={Text(stringResource(R.string.project_delete_title,project.name))},text={Text(stringResource(R.string.project_delete_note))},
        confirmButton={TextButton(enabled=!busy,onClick=confirm) {Text(stringResource(R.string.delete_project),color=MaterialTheme.colorScheme.error)}},
        dismissButton={TextButton(onClick=dismiss) {Text(stringResource(R.string.cancel))}})
}
