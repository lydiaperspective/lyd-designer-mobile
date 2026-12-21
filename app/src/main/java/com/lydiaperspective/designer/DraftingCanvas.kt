package com.lydiaperspective.designer

import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlin.math.*

private data class DimensionTarget(val ref: DimensionRef, val bounds: Rect)

/** Android MotionEvent preserves stylus vs finger identity (no WebView). */
private class CanvasInput(private val ed: EditorState) {
    private var owner = -1
    private var stylus = false
    private var interaction = ""
    private var start = Pt(0.0,0.0)
    private var startWorld = start
    private var lastScreen = start
    private var original: Shape? = null
    private var originalSelection=emptyList<Shape>()
    private var resizeIndex:Int?=null
    var dimensionTargets: List<DimensionTarget> = emptyList()
    private var pressedDimension: DimensionRef? = null
    private var moved = false
    private var filtered = Pt(0.0,0.0)
    private var stroke = mutableListOf<Pt>()
    private var pinch: Pair<Int,Int>? = null
    private var pinchMid = start
    private var pinchDistance = 1.0

    private fun pos(e: MotionEvent,i: Int) = Pt(e.getX(i).toDouble(),e.getY(i).toDouble())
    private fun isStylus(e: MotionEvent,i: Int) = e.getToolType(i) in listOf(MotionEvent.TOOL_TYPE_STYLUS,MotionEvent.TOOL_TYPE_ERASER)
    private fun begin(e: MotionEvent,i: Int) {
        owner=e.getPointerId(i); stylus=isStylus(e,i); start=pos(e,i); lastScreen=start
        startWorld=ed.world(start); original=null; originalSelection=emptyList(); resizeIndex=null; moved=false; stroke.clear(); pressedDimension=null
        // Selected corner targets take priority over outline dragging.
        if(ed.tool==Tool.SELECT && !ed.multiSelect && (!ed.pattern.precision.penOnly || stylus)) {
            ed.selected?.let { shape ->
                val handles=resizeHandles(shape)
                val index=handles.indices.minByOrNull { ed.screen(handles[it]).distance(start) }
                if(index!=null && ed.screen(handles[index]).distance(start)<=ed.snapRadiusPx) {
                    original=shape;resizeIndex=index;interaction="resize";return
                }
            }
        }
        // Never steal a pending second endpoint or an in-progress polyline.
        if(!ed.multiSelect && ed.lineAnchor==null && ed.polyPoints.isEmpty()) {
            val position=Offset(start.x.toFloat(),start.y.toFloat())
            pressedDimension=dimensionTargets.asReversed().firstOrNull {
                it.bounds.contains(position) && ed.dimension(it.ref)!=null
            }?.ref
            if(pressedDimension!=null) { interaction="dimension"; return }
        }
        if(ed.tool==Tool.PAN || (ed.pattern.precision.penOnly && !stylus)) {
            interaction="pan"; return
        }
        if (ed.tool==Tool.SELECT) {
            original=hitTest(startWorld,ed.pattern,ed.snapRadiusPx/ed.pixelsPerCm)
            if(ed.multiSelect) { interaction="multi"; return }
            ed.selectForMove(original)
            originalSelection=ed.selection
            if(original!=null && !ed.selectionEditable) {
                ed.status="Show and unlock all selected group layers before moving."
                interaction=""; return
            }
            interaction="select"; return
        }
        if (!ed.pattern.editable(ed.pattern.active)) { ed.status="Show and unlock the active layer first."; interaction=""; return }
        val precision=ed.pattern.precision
        val pending=ed.lineAnchor.takeIf { ed.tool==Tool.LINE }
        val s=ed.snap(startWorld)
        startWorld=pending ?: s.point; ed.cursor=s; filtered=startWorld
        interaction="draw"
        if(ed.tool==Tool.POLYLINE) {
            interaction="poly"
            ed.cursor=ed.polyPoints.lastOrNull()?.let { ed.end(ed.world(start),it) } ?: s
            return
        }
        val guided=precision.snapGrid || precision.constrainsAxis
        val kind=when(ed.tool) {
            Tool.LINE -> Kind.LINE
            Tool.PEN -> if(precision.smoothing==100 || (guided && !precision.allowTurns)) Kind.LINE else Kind.PEN
            Tool.RECTANGLE -> Kind.RECTANGLE
            Tool.MEASURE -> Kind.MEASURE; else -> return
        }
        stroke.add(startWorld)
        val end=if(pending!=null) ed.end(ed.world(start),pending).also { ed.cursor=it }.point else startWorld
        ed.preview=Shape(kind=kind,layer=ed.pattern.active,points=listOf(startWorld,end))
    }
    private fun update(pos: Pt, final: Boolean = false) {
        val p=ed.world(pos)
        if (pos.distance(start)>ed.touchSlopPx) moved=true
        when(interaction) {
            "dimension" -> if(moved) {
                // A drag starting on a label pans rather than accidentally drawing a new stroke.
                interaction="pan"; pressedDimension=null; ed.pan(pos-start)
            }
            "pan" -> ed.pan(pos-lastScreen)
            "resize" -> if(moved) {
                val o=original;val index=resizeIndex
                if(o!=null && index!=null) {
                    val handles=resizeHandles(o)
                    val candidate=handles[index]+(p-startWorld)
                    val anchor=if(ed.pattern.precision.constrainsAxis && o.kind in listOf(Kind.LINE,Kind.MEASURE)) handles[1-index] else null
                    val snapped=ed.snap(candidate,excludeIds=ed.selectedIds,axisAnchor=anchor)
                    ed.cursor=snapped
                    ed.movePreview=listOfNotNull(resizeShapeHandle(o,index,snapped.point))
                }
            }
            "multi" -> if(moved) { interaction="pan";ed.pan(pos-start) }
            "select" -> original?.let { o ->
                if(moved || ed.movePreview.isNotEmpty()){
                    val delta=p-startWorld
                    val s=ed.snap(o.a+delta,axisAnchor=o.a.takeIf { ed.pattern.precision.alignGrid },
                        excludeIds=ed.selectedIds)
                    ed.cursor=s; ed.movePreview=originalSelection.map { it.translated(s.point-o.a) }
                }
            }
            "poly" -> ed.cursor=ed.polyPoints.lastOrNull()?.let { ed.end(p,it) } ?: ed.snap(p)
            "draw" -> ed.preview?.let { s ->
                val precision=ed.pattern.precision
                if(s.kind==Kind.PEN) {
                    val guided=precision.snapGrid || precision.constrainsAxis
                    filtered=if(final) p else smoothPen(filtered,p,precision.smoothing)
                    // A guided pen can turn at grid intersections; a free pen only snaps at its endpoints.
                    val next=if(guided) penTurn(filtered,stroke.last(),ed.pattern,ed.snapRadiusPx/ed.pixelsPerCm)
                        else if(final) ed.snap(p) else Snap(filtered)
                    if(stroke.size<30_000 && next.point.distance(stroke.last())>max(0.001,if(guided || final) 0.0001 else 1.2/ed.pixelsPerCm)){
                        if(guided) appendGuidedVertex(stroke,next.point) else stroke.add(next.point)
                        ed.preview=s.copy(points=stroke.toList())
                    }
                    ed.cursor=next.takeIf { it.type!=null }
                } else {
                    val snapped=when {
                        ed.tool==Tool.PEN && precision.snapGrid -> ed.snap(p,axisAnchor=startWorld)
                        s.kind in listOf(Kind.LINE,Kind.MEASURE) -> ed.end(p,startWorld)
                        else -> ed.snap(p)
                    }
                    ed.cursor=snapped
                    ed.preview=s.copy(points=listOf(startWorld,snapped.point))
                }
            }
        }
        lastScreen=pos
    }
    private fun finish(p: Pt) {
        update(p,final=true)
        when(interaction) {
            "dimension" -> if(!moved) pressedDimension?.let { ed.openDimension(it) }
            "multi" -> if(!moved) original?.let { ed.toggleSelection(it) }
            "select", "resize" -> if(ed.movePreview.isNotEmpty()) ed.moveSelection(ed.movePreview)
            "poly" -> if(!moved) {
                val point=ed.cursor?.point ?: ed.snap(ed.world(p)).point
                if(ed.polyPoints.lastOrNull()?.distance(point) != 0.0) ed.polyPoints=ed.polyPoints+point
            }
            "draw" -> ed.preview?.let { s ->
                if(ed.tool==Tool.LINE && ed.lineAnchor==null && !moved) {
                    ed.lineAnchor=startWorld
                    ed.status="First endpoint set. Tap the second endpoint, or Cancel."
                    return@let
                }
                val valid=when(s.kind){
                    Kind.PEN -> s.points.size>1 && s.length()>0.01
                    Kind.RECTANGLE -> abs(s.a.x-s.b.x)>0.001 && abs(s.a.y-s.b.y)>0.001
                    else -> s.a.distance(s.b)>0.001
                }
                if(valid) {
                    val guidedPen=s.kind==Kind.PEN && (ed.pattern.precision.snapGrid || ed.pattern.precision.constrainsAxis)
                    ed.add(if(guidedPen) s.copy(kind=Kind.POLYLINE) else s)
                    if(ed.tool==Tool.LINE) {
                        ed.lineAnchor=null
                        ed.status="Line: ${ed.pattern.precision.units.display(s.a.distance(s.b))}. Tap two endpoints or drag another."
                    }
                }
            }
        }
        reset()
    }
    private fun reset() { owner=-1; interaction=""; stylus=false; original=null; originalSelection=emptyList(); resizeIndex=null; pressedDimension=null; ed.preview=null; ed.movePreview=emptyList(); ed.cursor=null; stroke.clear() }
    private fun beginPinch(e: MotionEvent) {
        reset()
        val a=pos(e,0); val b=pos(e,1)
        pinch=e.getPointerId(0) to e.getPointerId(1)
        pinchMid=(a+b)*0.5; pinchDistance=max(1.0,a.distance(b))
    }
    fun event(e: MotionEvent): Boolean {
        val i=e.actionIndex
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN -> { pinch=null; begin(e,i) }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Ignore a palm/finger while an active stylus is drawing.
                if(stylus) return true
                if(isStylus(e,i)) { pinch=null; reset(); begin(e,i) }
                else if(e.pointerCount==2) beginPinch(e)
            }
            MotionEvent.ACTION_MOVE -> {
                val pair=pinch
                if(pair!=null) {
                    val a=e.findPointerIndex(pair.first); val b=e.findPointerIndex(pair.second)
                    if(a>=0&&b>=0) {
                        val pa=pos(e,a);val pb=pos(e,b);val mid=(pa+pb)*0.5;val d=max(1.0,pa.distance(pb))
                        ed.zoomAt(pinchMid,d/pinchDistance,mid);pinchMid=mid;pinchDistance=d
                    }
                } else {
                    val k=e.findPointerIndex(owner)
                    if(k>=0) {
                        if(interaction=="draw" && ed.preview?.kind==Kind.PEN) {
                            for(h in 0 until e.historySize) update(Pt(e.getHistoricalX(k,h).toDouble(),e.getHistoricalY(k,h).toDouble()))
                        }
                        update(pos(e,k))
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if(pinch!=null) {
                    if(e.getPointerId(i)==pinch?.first || e.getPointerId(i)==pinch?.second) { pinch=null; reset() }
                } else if(e.getPointerId(i)==owner) finish(pos(e,i))
            }
            MotionEvent.ACTION_CANCEL -> { pinch=null; reset() }
        }
        return true
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DraftingCanvas(ed: EditorState, modifier: Modifier=Modifier) {
    val input=remember(ed) { CanvasInput(ed) }
    val totals=remember(ed.pattern.objects,ed.pattern.layers,ed.pattern.precision.connectedTotals) {
        if(ed.pattern.precision.connectedTotals) connectedSpans(ed.pattern) else emptyList()
    }
    val density=LocalDensity.current
    SideEffect {
        ed.touchSlopPx=with(density) { 8.dp.toPx().toDouble() }
        ed.snapRadiusPx=with(density) { 12.dp.toPx().toDouble() }
    }
    Box(modifier.background(Color(0xFFF8F6F0))) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { ed.resize(it.width,it.height) }
            .pointerInteropFilter { input.event(it) }) {
            val scale=ed.pixelsPerCm
            fun screen(p: Pt): Offset = ed.screen(p).let { Offset(it.x.toFloat(),it.y.toFloat()) }
            val min=ed.world(Pt(0.0,0.0)); val max=ed.world(Pt(size.width.toDouble(),size.height.toDouble()))
            val thin=1.dp.toPx()
            if(ed.pattern.precision.showGrid) {
                val step=visibleGridSpacing(ed.pattern.precision.grid,scale,8.dp.toPx().toDouble())
                val major=step*5.0
                var x=floor(min.x/step)*step
                while(x<=max.x) {
                    val px=screen(Pt(x,0.0)).x
                    val strong=abs(x/major-round(x/major))<0.001
                    drawLine(if(strong) Color(0xFFD2D2C7) else Color(0xFFE5E3DB),Offset(px,0f),Offset(px,size.height),thin)
                    x+=step
                }
                var y=floor(min.y/step)*step
                while(y<=max.y) {
                    val py=screen(Pt(0.0,y)).y
                    val strong=abs(y/major-round(y/major))<0.001
                    drawLine(if(strong) Color(0xFFD2D2C7) else Color(0xFFE5E3DB),Offset(0f,py),Offset(size.width,py),thin)
                    y+=step
                }
            }
            val origin=screen(Pt(0.0,0.0))
            drawLine(Color(0xFFB4BAB4),Offset(origin.x,0f),Offset(origin.x,size.height),thin)
            drawLine(Color(0xFFB4BAB4),Offset(0f,origin.y),Offset(size.width,origin.y),thin)

            val targets=mutableListOf<DimensionTarget>()
            val labelPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize=12.dp.toPx(); textAlign=Paint.Align.CENTER
                typeface=Typeface.create(Typeface.DEFAULT,Typeface.BOLD)
                strokeJoin=Paint.Join.ROUND
            }
            fun label(text: String, at: Pt, color: Color, ref: DimensionRef?=null, combined: Boolean=false) {
                val p=screen(at)
                val baseline=p.y-(if(combined)3.dp else 7.dp).toPx()
                val width=labelPaint.measureText(text)
                val metrics=labelPaint.fontMetrics
                val padX=5.dp.toPx(); val padY=2.dp.toPx()
                val box=Rect(p.x-width/2-padX,baseline+metrics.ascent-padY,
                    p.x+width/2+padX,baseline+metrics.descent+padY)
                if(ref!=null || combined) {
                    drawRoundRect(Color(0xFFF8F6F0),box.topLeft,Size(box.width,box.height),CornerRadius(5.dp.toPx()))
                    drawRoundRect(color.copy(alpha=0.6f),box.topLeft,Size(box.width,box.height),CornerRadius(5.dp.toPx()),
                        style=Stroke(thin))
                    // Keep the live hit target tied to the precise text pill actually rendered.
                    if(ref!=null) targets.add(DimensionTarget(ref,Rect(box.left-2.dp.toPx(),box.top-4.dp.toPx(),box.right+2.dp.toPx(),box.bottom)))
                }
                drawIntoCanvas { canvas ->
                    if(ref==null && !combined) {
                        labelPaint.color=android.graphics.Color.rgb(248,246,240)
                        labelPaint.style=Paint.Style.STROKE; labelPaint.strokeWidth=4.dp.toPx()
                        canvas.nativeCanvas.drawText(text,p.x,baseline,labelPaint)
                    }
                    labelPaint.color=color.toArgb(); labelPaint.style=Paint.Style.FILL
                    canvas.nativeCanvas.drawText(text,p.x,baseline,labelPaint)
                }
            }
            fun dimensionLabels(o: Shape, preview: Boolean=false) {
                if(!ed.pattern.precision.dimensions && o.kind!=Kind.MEASURE) return
                val color=if(o.id in ed.selectedIds) Color(0xFFCB8A31) else Color(o.layer.color)
                val editable=!preview && ed.pattern.editable(o.layer)
                dimensionsOf(o).forEach { dim ->
                    label(ed.pattern.precision.units.display(dim.length),dim.anchor,color,dim.ref.takeIf { editable })
                }
            }
            fun shape(o: Shape, selected: Boolean=false, preview: Boolean=false) {
                val color=if(selected) Color(0xFFCB8A31) else Color(o.layer.color)
                val dash=when {
                    o.kind==Kind.MEASURE || o.layer.style==LineStyle.GUIDE -> floatArrayOf(4.dp.toPx(),4.dp.toPx())
                    o.layer.style==LineStyle.FOLD -> floatArrayOf(10.dp.toPx(),5.dp.toPx())
                    o.layer.style==LineStyle.STITCH -> floatArrayOf(5.dp.toPx(),3.dp.toPx())
                    else -> null
                }
                val vertices=o.vertices()
                val path=Path().apply {
                    screen(vertices.first()).let { moveTo(it.x,it.y) }
                    vertices.drop(1).forEach { screen(it).let { q -> lineTo(q.x,q.y) } }
                    if(o.kind==Kind.RECTANGLE) close()
                }
                drawPath(path,color.copy(alpha=if(preview)0.75f else 1f),style=Stroke(width=(if(selected)2.7 else 1.8).dp.toPx(),
                    cap=StrokeCap.Round,join=StrokeJoin.Round,pathEffect=dash?.let{PathEffect.dashPathEffect(it)}))
                if(selected && ed.selectedIds.size==1 && ed.selectionEditable && ed.tool==Tool.SELECT) {
                    resizeHandles(o).forEach { p ->
                        drawCircle(Color(0xFFF8F6F0),6.dp.toPx(),screen(p))
                        drawCircle(color,6.dp.toPx(),screen(p),style=Stroke(1.8.dp.toPx()))
                    }
                }
            }
            val draft=ed.preview
            val moving=ed.movePreview
            val movingIds=moving.map { it.id }.toSet()
            val visible=ed.pattern.visibleObjects().filter { it.id!=draft?.id && it.id !in movingIds }
            visible.forEach { o -> shape(o,o.id in ed.selectedIds) }
            moving.forEach { o -> shape(o,selected=true,preview=true) }
            draft?.let { shape(it,preview=true) }
            if(ed.selectedIds.size>1) {
                val selectedShapes=if(moving.isNotEmpty()) moving else ed.selection.filter { ed.pattern.visible(it.layer) }
                bounds(selectedShapes)?.let { b ->
                    val a=screen(b.min);val z=screen(b.max)
                    drawRect(Color(0xFFCB8A31).copy(alpha=0.7f),a,Size(z.x-a.x,z.y-a.y),
                        style=Stroke(thin,pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))))
                }
            }
            // Totals stay separate from editable individual labels, and are hidden during a move.
            if(moving.isEmpty()) for(span in totals) {
                val a=screen(span.a); val b=screen(span.b)
                val d=b-a; val len=d.getDistance()
                if(len<1f) continue
                var n=Offset(-d.y/len,d.x/len)
                if(n.y>0f || (n.y==0f && n.x<0f)) n=n*(-1f)
                val off=n*26.dp.toPx()
                val aa=a+off; val bb=b+off
                val color=Color(0xFF277F77)
                drawLine(color,aa,bb,thin)
                val tick=n*4.dp.toPx()
                drawLine(color,aa-tick,aa+tick,thin); drawLine(color,bb-tick,bb+tick,thin)
                val center=(aa+bb)*0.5f
                label("Total ${ed.pattern.precision.units.display(span.length)}",ed.world(Pt(center.x.toDouble(),center.y.toDouble())),color,combined=true)
            }
            // Labels sit above all outlines; selected labels are drawn and hit-tested last.
            visible.sortedBy { it.id in ed.selectedIds }.forEach { dimensionLabels(it) }
            moving.forEach { dimensionLabels(it,preview=true) }
            draft?.let { dimensionLabels(it,preview=true) }
            ed.lineAnchor?.let {
                drawCircle(Color(0xFF277F77),5.dp.toPx(),screen(it))
                label("A",it,Color(0xFF277F77))
            }
            if(ed.polyPoints.isNotEmpty()) {
                val pts=ed.polyPoints+listOfNotNull(ed.cursor?.point)
                if(pts.size>=2) {
                    val poly=Shape(kind=Kind.POLYLINE,layer=ed.pattern.active,points=pts)
                    shape(poly,preview=true); dimensionLabels(poly,preview=true)
                }
                ed.polyPoints.forEach { drawCircle(Color(ed.pattern.active.color),3.dp.toPx(),screen(it)) }
            }
            input.dimensionTargets=targets
            ed.cursor?.let {
                val p=screen(it.point); val c=Color(0xFF277F77)
                drawCircle(c,6.dp.toPx(),p,style=Stroke(1.7.dp.toPx()))
                drawLine(c,p-Offset(10.dp.toPx(),0f),p+Offset(10.dp.toPx(),0f),thin)
                drawLine(c,p-Offset(0f,10.dp.toPx()),p+Offset(0f,10.dp.toPx()),thin)
            }
        }
    }
}
fun cm(n: Double): String = java.lang.String.format(java.util.Locale.US,"%.2f",n).trimEnd('0').trimEnd('.').let { if(it=="-0") "0" else it }
