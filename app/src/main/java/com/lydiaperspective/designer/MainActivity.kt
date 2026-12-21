package com.lydiaperspective.designer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlin.math.*

private val Ink=Color(0xFF16212C)
private val Panel=Color(0xFF202E39)
private val Accent=Color(0xFFD9B88B)
private val Muted=Color(0xFFB4C2CE)
private val ThemeColors=darkColorScheme(primary=Accent,onPrimary=Ink,background=Ink,surface=Panel,
    onSurface=Color(0xFFF3F1EC),secondary=Color(0xFF79C4B8),surfaceVariant=Color(0xFF31414C))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store=LocalPatternStore(this)
        var loadError: String?=null
        val initial=try{ store.load() ?: Pattern() }catch(e:Exception){
            loadError="Could not restore the previous project. Import a saved project if available."
            Pattern()
        }
        val editor=EditorState(initial,store::save)
        loadError?.let { editor.status=it }
        setContent { MaterialTheme(colorScheme=ThemeColors) { Designer(editor) } }
    }
}

@Composable
private fun Designer(ed: EditorState) {
    val context=androidx.compose.ui.platform.LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    var editShape by remember { mutableStateOf<Shape?>(null) }
    var editLayer by remember { mutableStateOf<Layer?>(null) }
    var exactKind by remember { mutableStateOf(Kind.RECTANGLE) }
    var panelOpen by rememberSaveable { mutableStateOf(true) }
    var focusMode by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled=focusMode && dialog==null && ed.dimensionEdit==null) { focusMode=false }
    var exportText by remember { mutableStateOf<String?>(null) }
    var pendingPrint by remember { mutableStateOf<Pair<LetterPlan,String>?>(null) }
    var printBusy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val pdfFile=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val request=pendingPrint
        pendingPrint=null
        if(uri!=null && request!=null) {
            printBusy=true
            ed.status="Creating ${request.first.totalPages}-page Letter PDF..."
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri,"wt")?.buffered()?.use {
                            LetterPdf.write(request.first,request.second,it)
                        } ?: error("Unable to open output")
                    }
                    ed.status="Letter PDF saved. Print page 1 at actual size (100%) and verify the 10 cm square."
                } catch(e:Exception) {
                    ed.status="PDF export failed: ${e.localizedMessage}. Discard any incomplete file."
                } finally { printBusy=false }
            }
        } else if(uri!=null) ed.status="Print request was interrupted. Reopen Print pattern and retry."
    }
    val saveFile=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri!=null) try {
            context.contentResolver.openOutputStream(uri)?.use { it.write((exportText?:PatternFiles.encode(ed.pattern)).toByteArray(Charsets.UTF_8)) }
                ?: error("Unable to open output")
            ed.status="Project saved."
        } catch(e:Exception){ ed.status="Save failed: ${e.localizedMessage}" }
        exportText=null
    }
    val svgFile=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml")) { uri ->
        if(uri!=null) try {
            context.contentResolver.openOutputStream(uri)?.use { it.write((exportText?:PatternFiles.svg(ed.pattern)).toByteArray(Charsets.UTF_8)) }
                ?: error("Unable to open output")
            ed.status="SVG exported at physical dimensions. Print at 100%."
        } catch(e:Exception){ ed.status="Export failed: ${e.localizedMessage}" }
        exportText=null
    }
    val loadFile=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) try {
            val data=context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf=ByteArray(8192); val out=java.io.ByteArrayOutputStream()
                while(true){ val n=stream.read(buf); if(n<0) break; require(out.size()+n <= PatternFiles.MAX_FILE_BYTES){"Project is too large"};out.write(buf,0,n) }
                out.toString("UTF-8")
            } ?: error("Unable to read file")
            ed.replace(PatternFiles.decode(data)); ed.status="Project opened."
        }catch(e:Exception){ ed.status="Open failed: ${e.localizedMessage}" }
    }
    fun filename()=ed.pattern.name.replace(Regex("[^a-zA-Z0-9_-]+"),"-").trim('-').ifBlank{"pattern"}
    fun openExact(existing: Shape?=null) {
        editShape=existing
        exactKind=existing?.kind ?: when(ed.tool){Tool.LINE->Kind.LINE;Tool.MEASURE->Kind.MEASURE;else->Kind.RECTANGLE}
        dialog="exact"
    }
    Surface(Modifier.fillMaxSize(),color=Ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            if(!focusMode) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=6.dp),
                verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("LYD",color=Accent,fontWeight=FontWeight.Black,fontSize=21.sp)
                Text("Designer",fontWeight=FontWeight.Medium,fontSize=18.sp)
                TextButton(onClick={focusMode=true}){Text("Focus canvas")}
                FilterChip(selected=ed.pattern.precision.penOnly,onClick={
                    ed.precision(ed.pattern.precision.copy(penOnly=!ed.pattern.precision.penOnly))
                },label={Text("Pen only")})
                Spacer(Modifier.width(4.dp))
                TextButton(onClick={dialog="rename"}){ Text(ed.pattern.name.take(25),maxLines=1) }
                OutlinedButton(onClick={ed.undo()},enabled=ed.canUndo){Text("↶ Undo")}
                OutlinedButton(onClick={ed.redo()},enabled=ed.canRedo){Text("↷ Redo")}
                TextButton(onClick={dialog="new"}){Text("New")}
                TextButton(onClick={dialog="open"}){Text("Open")}
                TextButton(onClick={exportText=PatternFiles.encode(ed.pattern);saveFile.launch(filename()+".json")}){Text("Save")}
                TextButton(onClick={
                    try{exportText=PatternFiles.svg(ed.pattern);svgFile.launch(filename()+".svg")}
                    catch(e:Exception){ed.status=e.localizedMessage?:"Nothing to export"}
                }){Text("SVG")}
                TextButton(onClick={dialog="print"},enabled=!printBusy){Text(if(printBusy)"Exporting..." else "Print pattern")}
            }
            HorizontalDivider(color=Color(0xFF394753))
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide=maxWidth>=850.dp
                val showPanel=wide && panelOpen && !focusMode
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(if(wide)84.dp else 66.dp).fillMaxHeight().background(Panel)
                        .padding(5.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        TextButton(onClick={focusMode=!focusMode},contentPadding=PaddingValues(3.dp)){
                            Text(if(focusMode)"Expand" else "Focus",fontSize=12.sp,maxLines=1)
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Tool.entries.forEach { tool ->
                                val chosen=ed.tool==tool
                                Surface(onClick={ed.choose(tool)},color=if(chosen)Accent else Color.Transparent,
                                    contentColor=if(chosen)Ink else MaterialTheme.colorScheme.onSurface,
                                    shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().height(57.dp)) {
                                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                                        Text(tool.glyph,fontSize=23.sp)
                                        Text(tool.label,fontSize=10.sp,maxLines=1)
                                    }
                                }
                            }
                            HorizontalDivider()
                            TextButton(onClick={openExact()},contentPadding=PaddingValues(3.dp)){Text("Exact",fontSize=12.sp)}
                            TextButton(onClick={ed.fit()},contentPadding=PaddingValues(3.dp)){Text("Fit",fontSize=12.sp)}
                            TextButton(onClick={if(wide && !focusMode)panelOpen=!panelOpen else dialog="panel"},
                                contentPadding=PaddingValues(3.dp)){Text("Panels",fontSize=11.sp)}
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        DraftingCanvas(ed,Modifier.fillMaxSize())
                        if(!focusMode) Row(Modifier.align(Alignment.TopStart).padding(9.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            Surface(color=Ink.copy(alpha=0.92f),shape=RoundedCornerShape(10.dp)) {
                                val p=ed.pattern.precision
                                val mode=when { p.snapGrid -> "Snap"; p.alignGrid -> "Align"; else -> "Free" }
                                val minGridPx=with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx().toDouble() }
                                val visibleStep=visibleGridSpacing(p.grid,ed.pixelsPerCm,minGridPx)
                                val view=if(p.showGrid && visibleStep>p.grid) " · view ${p.units.display(visibleStep)}" else ""
                                Text("$mode · ${p.units.display(p.grid)}$view",Modifier.padding(horizontal=9.dp,vertical=6.dp),fontSize=12.sp)
                            }
                            Surface(color=Ink.copy(alpha=0.92f),shape=RoundedCornerShape(10.dp)) {
                                Text(ed.cursor?.let{"${ed.pattern.precision.units.format(it.point.x)}, ${ed.pattern.precision.units.display(it.point.y)}  ${it.type.orEmpty()}"}?:ed.pattern.active.label,
                                    Modifier.padding(horizontal=9.dp,vertical=6.dp),fontSize=12.sp)
                            }
                        }
                        if(ed.tool==Tool.LINE && ed.lineAnchor!=null) {
                            Row(Modifier.align(Alignment.BottomCenter).padding(12.dp)){
                                OutlinedButton(onClick={ed.cancelDraft();ed.status="Tap two endpoints or drag a straight line."},
                                    colors=ButtonDefaults.outlinedButtonColors(containerColor=Ink)){Text("Cancel line")}
                            }
                        }
                        if(ed.tool==Tool.SELECT) {
                            Surface(color=Ink.copy(alpha=0.95f),shape=RoundedCornerShape(12.dp),
                                modifier=Modifier.align(Alignment.BottomCenter).padding(8.dp)) {
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=2.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    FilterChip(selected=ed.multiSelect,onClick={ed.changeMultiSelect(!ed.multiSelect)},
                                        label={Text("Multi-select")})
                                    Text("${ed.selectedIds.size} selected",fontSize=11.sp,color=Muted)
                                    TextButton(onClick={ed.groupSelected()},enabled=ed.canGroup){Text("Group")}
                                    if(ed.selection.any { it.groupId!=null }) {
                                        TextButton(onClick={ed.ungroupSelected()},enabled=ed.canUngroup){Text("Ungroup")}
                                    }
                                    if(ed.selectedIds.isNotEmpty()) {
                                        TextButton(onClick={ed.clearSelection()}){Text("Clear")}
                                    }
                                }
                            }
                        }
                        if(ed.tool==Tool.POLYLINE) {
                            Row(Modifier.align(Alignment.BottomCenter).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Button(onClick={ed.finishPolyline()},enabled=ed.polyPoints.size>=2){Text("Finish")}
                                OutlinedButton(onClick={ed.cancelDraft()},colors=ButtonDefaults.outlinedButtonColors(containerColor=Ink)){Text("Cancel")}
                            }
                        }
                        Row(Modifier.align(Alignment.TopEnd).padding(top=if(focusMode)8.dp else 48.dp,end=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            FilledTonalButton(onClick={ed.zoomAt(Pt(ed.widthPx/2.0,ed.heightPx/2.0),0.8)},contentPadding=PaddingValues(0.dp),modifier=Modifier.size(40.dp)){Text("−",fontSize=20.sp)}
                            FilledTonalButton(onClick={ed.zoomAt(Pt(ed.widthPx/2.0,ed.heightPx/2.0),1.25)},contentPadding=PaddingValues(0.dp),modifier=Modifier.size(40.dp)){Text("+",fontSize=20.sp)}
                        }
                    }
                    if(showPanel) {
                        Column(Modifier.width(290.dp).fillMaxHeight().background(Panel).verticalScroll(rememberScrollState()).padding(14.dp)) {
                            Inspector(ed,onExact={openExact(it)},onOffset={dialog="offset"},onCurtain={dialog="curtain"},onLayer={editLayer=it;dialog="layer"},onPrint={if(!printBusy) dialog="print" else ed.status="PDF export is already running."})
                        }
                    }
                }
            }
            if(!focusMode) Row(Modifier.fillMaxWidth().background(Ink).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                Text(ed.status,Modifier.weight(1f),color=Muted,fontSize=12.sp,maxLines=2)
                Text("${ed.pattern.objects.size} objects",color=Muted,fontSize=12.sp)
            }
        }
    }
    ed.dimensionEdit?.let { ref ->
        DimensionDialog(ed,ref)
    }
    when(dialog){
        "exact" -> ExactDialog(ed,exactKind,editShape,onDismiss={dialog=null})
        "curtain" -> CurtainDialog(ed,onDismiss={dialog=null})
        "offset" -> OffsetDialog(ed,onDismiss={dialog=null})
        "layer" -> LayerDialog(ed,editLayer,onDismiss={dialog=null})
        "print" -> PrintPatternDialog(ed.pattern,onDismiss={dialog=null},onExport={plan ->
            pendingPrint=plan to ed.pattern.name
            dialog=null
            pdfFile.launch(filename()+"-letter-pattern.pdf")
        })
        "rename" -> {
            var name by remember{mutableStateOf(ed.pattern.name)}
            AlertDialog(onDismissRequest={dialog=null},title={Text("Pattern name")},text={
                OutlinedTextField(name,{name=it.take(120)},label={Text("Name")},singleLine=true)
            },confirmButton={Button(onClick={ed.commit(ed.pattern.copy(name=name.trim().ifBlank{"Untitled pattern"}));dialog=null}){Text("Save")}},
            dismissButton={TextButton(onClick={dialog=null}){Text("Cancel")}})
        }
        "new","open" -> AlertDialog(onDismissRequest={dialog=null},title={Text(if(dialog=="new")"New pattern?" else "Open another pattern?")},
            text={Text("The current drawing will be replaced. Save a project JSON first if you want to keep a separate copy.")},
            confirmButton={Button(onClick={val action=dialog; dialog=null; if(action=="new") { ed.replace(Pattern());ed.status="New pattern." } else loadFile.launch(arrayOf("application/json","text/*","application/octet-stream"))}){Text("Continue")}},
            dismissButton={TextButton(onClick={dialog=null}){Text("Cancel")}})
        "panel" -> AlertDialog(onDismissRequest={dialog=null},title={Text("Drafting tools")},text={
            Column(Modifier.fillMaxWidth().heightIn(max=520.dp).verticalScroll(rememberScrollState())){
                Inspector(ed,onExact={openExact(it)},onOffset={dialog="offset"},onCurtain={dialog="curtain"},onLayer={editLayer=it;dialog="layer"},onPrint={if(!printBusy) dialog="print" else ed.status="PDF export is already running."})
            }
        },confirmButton={Button(onClick={dialog=null}){Text("Done")}})
    }
}

@Composable
private fun DimensionDialog(ed: EditorState, ref: DimensionRef) {
    val dimension=ed.dimension(ref)
    if(dimension==null) {
        LaunchedEffect(ref) { ed.closeDimension() }
        return
    }
    val unit=ed.pattern.precision.units
    val initial=remember(ref,unit) { unit.input(dimension.length) }
    var value by remember(ref) { mutableStateOf(TextFieldValue(initial,TextRange(0,initial.length))) }
    var error by remember(ref) { mutableStateOf("") }
    val focus=remember { FocusRequester() }
    fun apply() {
        try {
            val length=value.text.trim().replace(',','.').toDoubleOrNull() ?: throw IllegalArgumentException("Enter a valid number in ${unit.symbol}.")
            ed.applyDimension(ref,unit.toCm(length))
        } catch(e:Exception) { error=e.message ?: "Invalid measurement" }
    }
    AlertDialog(
        onDismissRequest={ed.closeDimension()},
        title={Text("Edit ${ref.kind.title.lowercase()}")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                OutlinedTextField(value=value,onValueChange={value=it;error=""},
                    modifier=Modifier.fillMaxWidth().focusRequester(focus),
                    label={Text("${ref.kind.title} (${unit.symbol})")},singleLine=true,isError=error.isNotEmpty(),
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Done),
                    keyboardActions=KeyboardActions(onDone={apply()}))
                LaunchedEffect(ref) { focus.requestFocus() }
                Text(when(ref.kind) {
                    DimensionKind.LENGTH -> "Keeps the start point and angle fixed."
                    DimensionKind.SEGMENT -> "Moves the segment's end point. An adjacent edge may change."
                    else -> "Keeps the top-left corner and the other dimension fixed."
                },color=Muted,fontSize=12.sp)
                Text("Exact measurement; grid snapping is not applied.",fontSize=12.sp,color=Muted)
                if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
            }
        },
        confirmButton={Button(onClick={apply()}){Text("Apply")}},
        dismissButton={TextButton(onClick={ed.closeDimension()}){Text("Cancel")}}
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(title,color=Accent,fontWeight=FontWeight.SemiBold,fontSize=14.sp,modifier=Modifier.padding(top=10.dp,bottom=7.dp))
}
@Composable
private fun ToggleLine(label:String,checked:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),fontSize=13.sp)
        Switch(checked,onChange)
    }
}
@Composable
private fun Inspector(ed: EditorState,onExact:(Shape?)->Unit,onOffset:()->Unit,onCurtain:()->Unit,onLayer:(Layer?)->Unit,onPrint:()->Unit){
    val p=ed.pattern.precision
    SectionTitle("Precision")
    Text("Canvas units",fontSize=13.sp,color=Muted)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        LengthUnit.entries.forEach { unit ->
            FilterChip(p.units==unit,{ed.precision(p.copy(units=unit))},{Text(unit.symbol)})
        }
    }
    var grid by remember(p.grid,p.units){mutableStateOf(p.units.input(p.grid))}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        OutlinedTextField(grid,{grid=it},label={Text("Grid spacing (${p.units.symbol})")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
        TextButton(onClick={grid.replace(',','.').toDoubleOrNull()?.let(p.units::toCm)?.takeIf{it.isFinite()&&it in 0.1..100.0}?.let{ed.precision(p.copy(grid=it))}?:run{ed.status="Grid must be ${p.units.format(0.1)}–${p.units.display(100.0)}."}}){Text("Apply")}
    }
    ToggleLine("Show graph paper",p.showGrid){ed.precision(p.copy(showGrid=it))}
    Text("Grid guide",fontSize=13.sp,color=Muted)
    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
        FilterChip(!p.snapGrid&&!p.alignGrid,{ed.precision(p.copy(snapGrid=false,alignGrid=false))},{Text("Off")})
        FilterChip(p.snapGrid,{ed.precision(p.copy(snapGrid=true,alignGrid=false))},{Text("Snap")})
        FilterChip(p.alignGrid,{ed.precision(p.copy(snapGrid=false,alignGrid=true))},{Text("Align")})
    }
    Text(when {
        p.snapGrid -> "Snap endpoints to grid points; guided pen follows grid lines."
        p.alignGrid -> "Draw horizontal or vertical strokes from any starting point."
        else -> "Draw without grid constraints."
    },fontSize=12.sp,color=Muted)
    ToggleLine("Snap to object points",p.snapPoints){ed.precision(p.copy(snapPoints=it))}
    ToggleLine("Horizontal / vertical lines",p.orthogonal){ed.precision(p.copy(orthogonal=it))}
    ToggleLine("Allow guided pen turns",p.allowTurns){ed.precision(p.copy(allowTurns=it))}
    var smoothing by remember(p.smoothing){mutableFloatStateOf(p.smoothing.toFloat())}
    Text("Pen smoothing: ${smoothing.roundToInt()}%",fontSize=13.sp)
    Slider(value=smoothing,onValueChange={smoothing=it},valueRange=0f..100f,
        onValueChangeFinished={ed.precision(p.copy(smoothing=smoothing.roundToInt()))})
    Text("100% creates straight vector lines. Turn off the grid guide for freehand sketching.",fontSize=12.sp,color=Muted)
    ToggleLine("Show measurements (${p.units.symbol})",p.dimensions){ed.precision(p.copy(dimensions=it))}
    ToggleLine("Combined straight lengths",p.connectedTotals){ed.precision(p.copy(connectedTotals=it))}
    Text("Totals join collinear touching or overlapping vector edges on visible layers.",fontSize=12.sp,color=Muted)
    Text("Tap a measurement label to enter an exact value.",fontSize=12.sp,color=Muted)
    ToggleLine("Pen only (finger pans)",p.penOnly){ed.precision(p.copy(penOnly=it))}
    HorizontalDivider()
    SectionTitle("Layers")
    TextButton(onClick={onLayer(null)}){Text("+ New layer")}
    ed.pattern.layers.keys.forEach { layer ->
        val settings=ed.pattern.layers.getValue(layer)
        Row(Modifier.fillMaxWidth().background(if(layer==ed.pattern.active) Color(0xFF344651) else Color.Transparent,
            RoundedCornerShape(8.dp)).padding(start=6.dp),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.size(10.dp).background(Color(layer.color),RoundedCornerShape(9.dp)))
            Spacer(Modifier.width(6.dp))
            Text(layer.label,modifier=Modifier.weight(1f).clickable{ed.active(layer)}.padding(vertical=14.dp),fontSize=12.sp,
                fontWeight=if(layer==ed.pattern.active)FontWeight.Bold else FontWeight.Normal)
            if(layer.custom) TextButton(onClick={onLayer(layer)},contentPadding=PaddingValues(0.dp),
                modifier=Modifier.size(36.dp)){Text("✎",fontSize=16.sp)}
            TextButton(onClick={ed.layerState(layer,settings.copy(visible=!settings.visible))},contentPadding=PaddingValues(0.dp),
                modifier=Modifier.size(40.dp)){Text(if(settings.visible)"◉" else "○",fontSize=17.sp)}
            TextButton(onClick={ed.layerState(layer,settings.copy(locked=!settings.locked))},contentPadding=PaddingValues(0.dp),
                modifier=Modifier.size(40.dp)){Text(if(settings.locked)"🔒" else "◇",fontSize=15.sp)}
        }
    }
    HorizontalDivider()
    SectionTitle("Selection")
    val selected=ed.selected
    val selection=ed.selection
    FilterChip(selected=ed.multiSelect,onClick={ed.changeMultiSelect(!ed.multiSelect)},label={Text("Multi-select")})
    if(selection.isEmpty()) Text("Turn on Multi-select and tap outlines, then Group.",fontSize=12.sp,color=Muted)
    else {
        if(selected!=null) {
            Text(selected.kind.name.lowercase().replaceFirstChar{it.uppercase()}+" · "+selected.layer.label,fontWeight=FontWeight.Medium)
            Text(if(selected.kind==Kind.RECTANGLE){
                val r=selected.normalized();"${p.units.format(r.b.x-r.a.x)} × ${p.units.display(r.b.y-r.a.y)}"
            }else p.units.display(selected.length()),color=Muted)
            if(selected.kind in listOf(Kind.LINE,Kind.RECTANGLE,Kind.MEASURE)) TextButton(onClick={onExact(selected)}){Text("Edit exact geometry")}
        } else {
            val oneGroup=selection.first().groupId!=null && selection.all { it.groupId==selection.first().groupId }
            Text(if(oneGroup)"Group · ${selection.size} shapes" else "${selection.size} shapes selected",fontWeight=FontWeight.Medium)
            if(!ed.selectionEditable) Text("Show and unlock all selected layers before moving or changing the group.",fontSize=12.sp,color=Muted)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={ed.groupSelected()},enabled=ed.canGroup){Text("Group")}
            TextButton(onClick={ed.ungroupSelected()},enabled=ed.canUngroup){Text("Ungroup")}
        }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={ed.duplicate()},enabled=ed.selectionEditable){Text("Duplicate")}
            TextButton(onClick={ed.delete()},enabled=ed.selectionEditable){Text("Delete")}
            TextButton(onClick={ed.clearSelection()}){Text("Clear")}
        }
    }
    HorizontalDivider()
    SectionTitle("Sewing")
    Button(onClick={onExact(null)},modifier=Modifier.fillMaxWidth()){Text("Exact shape")}
    OutlinedButton(onClick=onOffset,enabled=selected?.kind==Kind.RECTANGLE,modifier=Modifier.fillMaxWidth()){Text("Rectangle seam allowance")}
    OutlinedButton(onClick=onCurtain,modifier=Modifier.fillMaxWidth()){Text("Curtain panel")}
    OutlinedButton(onClick=onPrint,modifier=Modifier.fillMaxWidth()){Text("Print pattern (Letter PDF)")}
    Text("Cut, stitch and fold lines use separate layers. Export SVG or tiled Letter PDF at actual size.",color=Muted,fontSize=12.sp)
}

private data class Field(val label:String,val initial:Double)
private fun unitField(label:String,cm:Double,unit:LengthUnit)=Field("$label (${unit.symbol})",unit.fromCm(cm))
@Composable
private fun NumericFields(fields:List<Field>,values:List<String>,change:(Int,String)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        fields.forEachIndexed { i, f ->
            OutlinedTextField(values[i],{change(i,it)},label={Text(f.label)},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
        }
    }
}
private fun parse(values:List<String>):List<Double> = values.map {
    it.replace(',','.').toDoubleOrNull()?.takeIf { n->n.isFinite()&&abs(n)<=1_000_000 } ?: error("Enter valid numbers.")
}

@Composable
private fun ExactDialog(ed: EditorState,initial:Kind,existing:Shape?,onDismiss:()->Unit){
    val unit=ed.pattern.precision.units
    var kind by remember{mutableStateOf(initial)}
    var polar by remember{mutableStateOf(false)}
    val r=existing?.normalized()
    val a=r?.a?:Pt(0.0,0.0);val b=r?.b?:if(kind==Kind.RECTANGLE) Pt(100.0,100.0) else Pt(100.0,0.0)
    fun field(label:String,cm:Double)=unitField(label,cm,unit)
    val fields=when{
        kind==Kind.RECTANGLE -> listOf(field("X",a.x),field("Y",a.y),field("Width",abs(b.x-a.x)),field("Height",abs(b.y-a.y)))
        polar -> listOf(field("Start X",a.x),field("Start Y",a.y),field("Length",a.distance(b)),Field("Angle (° clockwise)",atan2(b.y-a.y,b.x-a.x)*180/Math.PI))
        else -> listOf(field("Start X",a.x),field("Start Y",a.y),field("End X",b.x),field("End Y",if(existing==null)0.0 else b.y))
    }
    var values by remember(kind,polar){mutableStateOf(fields.map{it.initial.toString()})}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(existing==null)"Exact shape" else "Edit geometry")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(existing==null) Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                FilterChip(kind==Kind.RECTANGLE,{kind=Kind.RECTANGLE},{Text("Rectangle")})
                FilterChip(kind==Kind.LINE,{kind=Kind.LINE},{Text("Line")})
                FilterChip(kind==Kind.MEASURE,{kind=Kind.MEASURE},{Text("Measure")})
            }
            if(kind!=Kind.RECTANGLE) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                FilterChip(!polar,{polar=false},{Text("Endpoints")})
                FilterChip(polar,{polar=true},{Text("Length + angle")})
            }
            NumericFields(fields,values){index,value->values=values.toMutableList().also{it[index]=value}}
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={Button(onClick={
        try{
            val n=parse(values).mapIndexed { i,v -> if(polar&&kind!=Kind.RECTANGLE&&i==3) v else unit.toCm(v) }
            require(n.all { it.isFinite() && abs(it)<=1_000_000 }) { "Numbers exceed the supported drawing range." }
            val start=Pt(n[0],n[1])
            val end=when{
                kind==Kind.RECTANGLE->{require(n[2]>0&&n[3]>0){"Width and height must be positive."};start+Pt(n[2],n[3])}
                polar->{require(n[2]>0){"Length must be positive."};val angle=n[3]*Math.PI/180;start+Pt(cos(angle)*n[2],sin(angle)*n[2])}
                else->Pt(n[2],n[3])
            }
            require(start.distance(end)>0.000001){"Endpoints must differ."}
            val layer=existing?.layer?:ed.pattern.active
            require(ed.pattern.editable(layer)){"Show and unlock the layer."}
            val shape=Shape(existing?.id?:UUID.randomUUID().toString(),kind,layer,listOf(start,end),existing?.groupId)
            if(existing==null){ed.add(shape);ed.fit()}else ed.update(shape)
            onDismiss()
        }catch(e:Exception){error=e.message?:"Invalid dimensions"}
    }){Text(if(existing==null)"Add shape" else "Apply")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable
private fun CurtainDialog(ed:EditorState,onDismiss:()->Unit){
    val unit=ed.pattern.precision.units
    fun field(label:String,cm:Double)=unitField(label,cm,unit)
    val fields=listOf(field("Finished width",140.0),field("Finished height",210.0),field("Side allowance, each",3.0),
        field("Top allowance",12.0),field("Bottom hem allowance",10.0))
    var values by remember{mutableStateOf(fields.map{it.initial.toString()})}
    var error by remember{mutableStateOf("")}
    val n=runCatching{parse(values).map(unit::toCm)}.getOrNull()
    AlertDialog(onDismissRequest=onDismiss,title={Text("Curtain panel")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            NumericFields(fields,values){i,v->values=values.toMutableList().also{it[i]=v}}
            if(n!=null&&n.all{it>=0}) Text("Cut size: ${unit.format(n[0]+2*n[2])} × ${unit.display(n[1]+n[3]+n[4])}",color=Accent,fontWeight=FontWeight.Bold)
            Text("Allowances are the total extra fabric for each edge. Fold lines mark the finished panel boundary.",fontSize=12.sp,color=Muted)
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={Button(onClick={
        try{
            val v=parse(values).map(unit::toCm);require(v.all { abs(it)<=1_000_000 }){"Numbers exceed the drawing range."}
            require(ed.pattern.editable(Layer.CUT)&&ed.pattern.editable(Layer.FOLD)){"Show and unlock Cut and Fold layers."}
            val b=bounds(ed.pattern.objects);val origin=b?.let{Pt(it.max.x+5,it.min.y)}?:Pt(0.0,0.0)
            val shapes=curtainPanel(origin,v[0],v[1],v[2],v[3],v[4])
            ed.commit(ed.pattern.copy(objects=ed.pattern.objects+shapes));ed.selectedId=shapes.first().id
            ed.fit();ed.status="Curtain panel added.";onDismiss()
        }catch(e:Exception){error=e.message?:"Invalid dimensions"}
    }){Text("Add panel")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable
private fun OffsetDialog(ed:EditorState,onDismiss:()->Unit){
    val unit=ed.pattern.precision.units
    var allowance by remember{mutableStateOf(unit.input(1.5))}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text("Rectangle seam allowance")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(allowance,{allowance=it},label={Text("Outward allowance (${unit.symbol})")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            Text("Creates an additional cut rectangle outside the selected shape.",fontSize=12.sp,color=Muted)
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={Button(onClick={
        try{
            val selected=requireNotNull(ed.selected){"Select a rectangle first."}
            require(ed.pattern.editable(Layer.CUT)){"Show and unlock Cut layer."}
            val v=unit.toCm(parse(listOf(allowance)).single());require(v>0&&v<=1_000_000){"Allowance must be positive."}
            ed.add(offsetRectangle(selected,v));onDismiss()
        }catch(e:Exception){error=e.message?:"Invalid allowance"}
    }){Text("Add offset")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable
private fun LayerDialog(ed:EditorState,existing:Layer?,onDismiss:()->Unit) {
    var name by remember(existing){mutableStateOf(existing?.label.orEmpty())}
    var color by remember(existing){mutableLongStateOf(existing?.color ?: 0xFF4674AFL)}
    var style by remember(existing){mutableStateOf(existing?.style ?: LineStyle.SOLID)}
    var error by remember{mutableStateOf("")}
    val palette=listOf(0xFFB94B39L,0xFF227A73L,0xFF7955A7L,0xFF4674AFL,0xFF494E56L,0xFFD18628L,0xFFB65081L,0xFF000000L)
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(existing==null)"New layer" else "Edit layer")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(name,{name=it.take(60)},label={Text("Layer name")},singleLine=true,modifier=Modifier.fillMaxWidth())
            Text("Line colour")
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                palette.forEach { choice ->
                    FilterChip(color==choice,{color=choice},{Box(Modifier.size(18.dp).background(Color(choice),RoundedCornerShape(4.dp)))})
                }
            }
            Text("Line style")
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                LineStyle.entries.forEach { choice -> FilterChip(style==choice,{style=choice},{Text(choice.label)}) }
            }
            if(existing!=null && ed.pattern.objects.none { it.layer==existing }) {
                TextButton(onClick={ed.deleteLayer(existing);onDismiss()}){Text("Remove empty layer")}
            }
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={Button(onClick={
        try { if(existing==null)ed.addLayer(name,color,style)else ed.editLayer(existing,name,color,style);onDismiss() }
        catch(e:Exception){error=e.message?:"Unable to save layer"}
    }){Text("Save")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable
private fun PrintPatternDialog(pattern:Pattern,onDismiss:()->Unit,onExport:(LetterPlan)->Unit) {
    var options by remember { mutableStateOf(LetterPrintOptions()) }
    val result=remember(pattern,options){ runCatching { letterPlan(pattern,options) } }
    val plan=result.getOrNull()
    AlertDialog(onDismissRequest=onDismiss,title={Text("Print pattern - US Letter")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("8.5 × 11 in · 100% scale",color=Muted)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                LetterOrientation.entries.forEach { orientation ->
                    FilterChip(options.orientation==orientation,{options=options.copy(orientation=orientation)},{Text(orientation.label)})
                }
            }
            Text("Overlap for taping")
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                listOf(0.5,1.0,1.5,2.0).forEach { value ->
                    FilterChip(options.overlapCm==value,{options=options.copy(overlapCm=value)},{Text("${cm(value)} cm")})
                }
            }
            ToggleLine("Include measurements",options.measurements){options=options.copy(measurements=it)}
            ToggleLine("Print layer colours",options.color){options=options.copy(color=it)}
            if(plan!=null) {
                Text("${plan.tileCount} pattern sheets + 1 calibration page",fontWeight=FontWeight.Bold,color=Accent)
                Text("${plan.columns} columns × ${plan.rows} rows · ${plan.totalPages} PDF pages",fontSize=12.sp,color=Muted)
                LetterPreview(plan)
            } else Text(result.exceptionOrNull()?.message ?: "No pattern to print.",color=MaterialTheme.colorScheme.error)
            Text("Print page 1 on Letter at Actual size / 100%, single-sided. Check both dimensions of the 10 cm calibration square before printing the rest. Disable Fit, Shrink and borderless expansion.",fontSize=12.sp,color=Muted)
            Text("Trim the marked left/top margins, align crosses and tape the sheets together.",fontSize=12.sp,color=Muted)
        }
    },confirmButton={Button(onClick={plan?.let(onExport)},enabled=plan!=null){Text("Save PDF")}},
        dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable
private fun LetterPreview(plan:LetterPlan) {
    Canvas(Modifier.fillMaxWidth().height(150.dp).background(Ink,RoundedCornerShape(8.dp)).padding(10.dp)) {
        val last=plan.tile(plan.rows-1,plan.columns-1).bounds.max
        val width=last.x-plan.origin.x;val height=last.y-plan.origin.y
        val scale=min(size.width.toDouble()/width,size.height.toDouble()/height)
        val offset=Offset(((size.width-width*scale)/2).toFloat(),((size.height-height*scale)/2).toFloat())
        fun point(p:Pt)=offset+Offset(((p.x-plan.origin.x)*scale).toFloat(),((p.y-plan.origin.y)*scale).toFloat())
        for(tile in plan.tiles()){
            val a=point(tile.bounds.min);val b=point(tile.bounds.max)
            drawRect(Color(0x3386BDB7),a,Size(b.x-a.x,b.y-a.y))
            drawRect(Color(0xFF86BDB7),a,Size(b.x-a.x,b.y-a.y),style=Stroke(1.dp.toPx()))
        }
        // Limit preview complexity but always export the complete vectors.
        var remaining=3000
        for(shape in plan.objects) {
            if(remaining<=0)break
            for((a,b) in shape.segments().take(remaining)) drawLine(Accent,point(a),point(b),1.4.dp.toPx())
            remaining-=shape.segments().size
        }
    }
}
