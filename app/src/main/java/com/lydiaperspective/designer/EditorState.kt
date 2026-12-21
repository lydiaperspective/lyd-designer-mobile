package com.lydiaperspective.designer

import androidx.compose.runtime.*
import kotlin.math.*

class EditorState(initial: Pattern, val persist: (Pattern) -> Unit) {
    var pattern by mutableStateOf(initial)
        private set
    var dimensionEdit by mutableStateOf<DimensionRef?>(null)
        private set
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectedId: String?
        get()=selectedIds.singleOrNull()
        set(value) { selectedIds=value?.let { pattern.groupSelection(it) } ?: emptySet() }
    val selection get()=pattern.objects.filter { it.id in selectedIds }
    val selectionEditable get()=selection.let { it.isNotEmpty() && it.all { shape -> pattern.editable(shape.layer) } }
    val selected get()=selection.singleOrNull()?.takeIf { pattern.editable(it.layer) }
    val canGroup get()=selection.let { it.size>=2 && selectionEditable &&
        (it.first().groupId==null || it.any { shape -> shape.groupId!=it.first().groupId }) }
    val canUngroup get()=selectionEditable && selection.any { it.groupId!=null }
    var multiSelect by mutableStateOf(false)
        private set
    var movePreview by mutableStateOf<List<Shape>>(emptyList())
    var tool by mutableStateOf(Tool.RECTANGLE)
        private set
    var preview by mutableStateOf<Shape?>(null)
    var lineAnchor by mutableStateOf<Pt?>(null)
    var polyPoints by mutableStateOf<List<Pt>>(emptyList())
    var cursor by mutableStateOf<Snap?>(null)
    var status by mutableStateOf("Draw a rectangle, or enter exact dimensions.")
    var viewOrigin by mutableStateOf(Pt(0.0,0.0))
    var pixelsPerCm by mutableDoubleStateOf(5.0)
    var widthPx by mutableIntStateOf(0)
    var heightPx by mutableIntStateOf(0)
    private val past = mutableStateListOf<Pattern>()
    private val future = mutableStateListOf<Pattern>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun world(screen: Pt) = (screen-viewOrigin)*(1.0/pixelsPerCm)
    fun screen(world: Pt) = world*pixelsPerCm+viewOrigin
    var touchSlopPx = 8.0
    var snapRadiusPx = 12.0
    fun snap(p: Pt, exclude: String? = null, axisAnchor: Pt? = null, excludeIds: Set<String> = emptySet()) =
        snapPoint(p,pattern,snapRadiusPx/pixelsPerCm,exclude,axisAnchor,excludeIds)
    fun end(p: Pt, anchor: Pt) = draftEnd(p,anchor,pattern,snapRadiusPx/pixelsPerCm)
    fun choose(t: Tool) { cancelDraft(); tool = t; if(t!=Tool.SELECT) multiSelect=false; status = when(t) {
        Tool.POLYLINE -> "Tap vertices, then Finish."
        Tool.LINE -> "Tap two endpoints or drag a straight line."
        Tool.PEN -> "Draw with the pen. Adjust smoothing and snapping in Precision."
        Tool.SELECT -> if(multiSelect) "Tap shapes to add or remove them from the selection." else "Tap an outline or group to select it. Drag to move."
        Tool.PAN -> "Drag or pinch to move around the pattern."
        else -> "Draw with your pen, or use Exact shape."
    }}
    fun cancelDraft() { preview=null; movePreview=emptyList(); lineAnchor=null; polyPoints=emptyList(); cursor=null }
    fun changeMultiSelect(enabled: Boolean) {
        multiSelect=enabled;choose(Tool.SELECT)
    }
    fun selectForMove(shape: Shape?) {
        if(shape==null) selectedIds=emptySet()
        else if(shape.id !in selectedIds) selectedIds=pattern.groupSelection(shape.id)
    }
    fun toggleSelection(shape: Shape) {
        val ids=pattern.groupSelection(shape.id)
        selectedIds=if(selectedIds.containsAll(ids)) selectedIds-ids else selectedIds+ids
        status="${selectedIds.size} shapes selected."
    }
    fun clearSelection() { selectedIds=emptySet();movePreview=emptyList() }
    fun groupSelected() {
        if(!canGroup) return
        val group=java.util.UUID.randomUUID().toString()
        status="${selectedIds.size} shapes grouped. Tap or drag the group to move it."
        multiSelect=false
        commit(pattern.copy(objects=groupedShapes(pattern.objects,selectedIds,group)))
    }
    fun ungroupSelected() {
        if(!canUngroup) return
        status="Shapes ungrouped."
        commit(pattern.copy(objects=groupedShapes(pattern.objects,selectedIds,null)))
        clearSelection();multiSelect=false
    }
    fun moveSelection(shapes: List<Shape>) {
        if(!selectionEditable || shapes.map { it.id }.toSet()!=selectedIds) return
        val changed=shapes.associateBy { it.id }
        commit(pattern.copy(objects=pattern.objects.map { changed[it.id]?.normalized() ?: it }))
    }
    fun resize(w: Int,h: Int) {
        if(w<=0 || h<=0) return
        if(widthPx==0) {
            widthPx=w; heightPx=h
            if(pattern.objects.isNotEmpty()) fit() else {
                pixelsPerCm = (min(w,h).toDouble()/120).coerceIn(1.0,20.0)
                viewOrigin=Pt(w*0.13,h*0.12)
            }
        } else {
            viewOrigin += Pt((w-widthPx)/2.0,(h-heightPx)/2.0)
            widthPx=w; heightPx=h
        }
    }
    fun pan(delta: Pt) { viewOrigin += delta }
    fun zoomAt(anchorScreen: Pt, factor: Double, newAnchor: Pt = anchorScreen) {
        val anchor=world(anchorScreen)
        pixelsPerCm=(pixelsPerCm*factor).coerceIn(0.15,150.0)
        viewOrigin=newAnchor-anchor*pixelsPerCm
    }
    fun fit() {
        if(widthPx<=0 || heightPx<=0) return
        val b=bounds(pattern.visibleObjects())
        if(b==null) { viewOrigin=Pt(widthPx*0.13,heightPx*0.12); pixelsPerCm=(min(widthPx,heightPx).toDouble()/120).coerceIn(1.0,20.0); return }
        pixelsPerCm=min((widthPx*0.82)/max(10.0,b.width),(heightPx*0.82)/max(10.0,b.height)).coerceIn(0.15,150.0)
        viewOrigin=Pt(widthPx/2.0,heightPx/2.0)-(b.min+b.max)*(pixelsPerCm/2)
    }
    private fun save() { try { persist(pattern) } catch(e: Exception) { status="Autosave failed: ${e.localizedMessage}. Export your project." } }
    fun commit(next: Pattern) {
        if(next==pattern) return
        past.add(pattern); if(past.size>40) past.removeAt(0)
        future.clear(); pattern=next
        selectedIds=selectedIds.intersect(pattern.objects.map { it.id }.toSet())
        if(selection.none { pattern.visible(it.layer) }) clearSelection()
        save()
    }
    fun undo() {
        if(!canUndo) return
        cancelDraft(); future.add(pattern); pattern=past.removeAt(past.lastIndex); selectedId=null; save()
    }
    fun redo() {
        if(!canRedo) return
        cancelDraft(); past.add(pattern); pattern=future.removeAt(future.lastIndex); selectedId=null; save()
    }
    fun replace(value: Pattern) { cancelDraft(); commit(value); selectedId=null; fit() }
    fun add(shape: Shape) {
        if(!pattern.editable(shape.layer)) { status="Show and unlock the target layer first."; return }
        val normalized=shape.normalized()
        commit(pattern.copy(objects=pattern.objects+normalized)); selectedId=normalized.id
    }
    fun update(shape: Shape) {
        if(!pattern.editable(shape.layer)) return
        commit(pattern.copy(objects=pattern.objects.map { if(it.id==shape.id) shape.normalized() else it }))
    }
    fun dimension(ref: DimensionRef): DimensionLabel? =
        pattern.objects.firstOrNull { it.id==ref.shapeId && pattern.editable(it.layer) &&
            (pattern.precision.dimensions || it.kind==Kind.MEASURE) }
            ?.let { dimensionsOf(it).firstOrNull { label -> label.ref==ref } }
    fun openDimension(ref: DimensionRef) {
        if (dimension(ref)==null) return
        cancelDraft()
        selectedId=ref.shapeId
        dimensionEdit=ref
    }
    fun closeDimension() { dimensionEdit=null }
    fun applyDimension(ref: DimensionRef, length: Double) {
        val shape=requireNotNull(pattern.objects.firstOrNull { it.id==ref.shapeId && pattern.editable(it.layer) }) {
            "Show and unlock the layer first."
        }
        val resized=resizeDimension(shape,ref,length)
        status="${ref.kind.title} set to ${pattern.precision.units.display(length)}."
        selectedId=shape.id
        update(resized)
        closeDimension()
    }
    fun delete() {
        if(!selectionEditable) return
        commit(pattern.copy(objects=pattern.objects.filterNot { it.id in selectedIds }))
        clearSelection()
    }
    fun duplicate() {
        if(!selectionEditable) return
        val copies=duplicateShapes(selection,Pt(2.0,2.0))
        commit(pattern.copy(objects=pattern.objects+copies))
        selectedIds=copies.map { it.id }.toSet()
    }
    fun finishPolyline() {
        if(polyPoints.size>=2) add(Shape(kind=Kind.POLYLINE,layer=pattern.active,points=polyPoints))
        cancelDraft()
    }
    fun precision(value: Precision) {
        if (value==pattern.precision) return
        choose(tool)
        commit(pattern.copy(precision=value))
    }
    fun active(layer: Layer) { cancelDraft(); commit(pattern.copy(active=layer)) }
    fun addLayer(label: String,color: Long,style: LineStyle) {
        require(label.isNotBlank() && label.length<=60) { "Enter a layer name (1–60 characters)." }
        require(pattern.layers.size<100) { "Maximum 100 layers." }
        val layer=Layer.custom(label.trim(),color,style)
        cancelDraft();commit(pattern.copy(layers=pattern.layers+(layer to LayerState()),active=layer))
    }
    fun editLayer(old: Layer,label: String,color: Long,style: LineStyle) {
        require(old.custom && old in pattern.layers && label.isNotBlank() && label.length<=60) { "Enter a valid custom layer name." }
        val layer=old.copy(label=label.trim(),color=color,style=style)
        cancelDraft()
        commit(pattern.copy(layers=pattern.layers.entries.associate { (k,v) -> (if(k==old) layer else k) to v },
            objects=pattern.objects.map { if(it.layer==old) it.copy(layer=layer) else it },
            active=if(pattern.active==old) layer else pattern.active))
    }
    fun deleteLayer(layer: Layer) {
        require(layer.custom && pattern.objects.none { it.layer==layer }) { "Only empty custom layers can be removed." }
        cancelDraft();commit(pattern.copy(layers=pattern.layers-layer,active=if(pattern.active==layer) Layer.CUT else pattern.active))
    }
    fun layerState(layer: Layer, value: LayerState) {
        cancelDraft(); commit(pattern.copy(layers=pattern.layers+(layer to value)))
    }
}
