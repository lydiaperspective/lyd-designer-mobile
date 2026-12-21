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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlin.math.*

/** Android MotionEvent preserves stylus vs finger identity (no WebView). */
private class CanvasInput(private val ed: EditorState) {
    private var owner = -1
    private var stylus = false
    private var interaction = ""
    private var start = Pt(0.0,0.0)
    private var startWorld = start
    private var lastScreen = start
    private var original: Shape? = null
    private var stroke = mutableListOf<Pt>()
    private var pinch: Pair<Int,Int>? = null
    private var pinchMid = start
    private var pinchDistance = 1.0

    private fun pos(e: MotionEvent,i: Int) = Pt(e.getX(i).toDouble(),e.getY(i).toDouble())
    private fun isStylus(e: MotionEvent,i: Int) = e.getToolType(i) in listOf(MotionEvent.TOOL_TYPE_STYLUS,MotionEvent.TOOL_TYPE_ERASER)
    private fun begin(e: MotionEvent,i: Int) {
        owner=e.getPointerId(i); stylus=isStylus(e,i); start=pos(e,i); lastScreen=start
        startWorld=ed.world(start); original=null; stroke.clear()
        if(ed.tool==Tool.PAN || (ed.pattern.precision.penOnly && !stylus && e.getToolType(i)==MotionEvent.TOOL_TYPE_FINGER)) {
            interaction="pan"; return
        }
        if (ed.tool==Tool.SELECT) {
            original=hitTest(startWorld,ed.pattern,14.0/ed.pixelsPerCm)
            ed.selectedId=original?.id; interaction="select"; return
        }
        if (!ed.pattern.editable(ed.pattern.active)) { ed.status="Show and unlock the active layer first."; interaction=""; return }
        val s=if(ed.tool==Tool.PEN) Snap(startWorld) else ed.snap(startWorld)
        startWorld=s.point; ed.cursor=s
        interaction="draw"
        if(ed.tool==Tool.POLYLINE) { interaction="poly"; return }
        val kind=when(ed.tool) {
            Tool.LINE -> Kind.LINE; Tool.PEN -> Kind.PEN; Tool.RECTANGLE -> Kind.RECTANGLE
            Tool.MEASURE -> Kind.MEASURE; else -> return
        }
        stroke.add(startWorld)
        ed.preview=Shape(kind=kind,layer=ed.pattern.active,points=listOf(startWorld,startWorld))
    }
    private fun update(pos: Pt) {
        val p=ed.world(pos)
        when(interaction) {
            "pan" -> ed.pan(pos-lastScreen)
            "select" -> original?.let { o ->
                if(pos.distance(start)>3 || ed.preview!=null){
                    val delta=p-startWorld
                    val s=ed.snap(o.a+delta,o.id)
                    ed.cursor=s; ed.preview=o.translated(s.point-o.a)
                }
            }
            "poly" -> ed.cursor=ed.snap(p)
            "draw" -> ed.preview?.let { s ->
                if(s.kind==Kind.PEN) {
                    if(stroke.size<30_000 && p.distance(stroke.last())>max(0.01,1.2/ed.pixelsPerCm)){
                        stroke.add(p); ed.preview=s.copy(points=stroke.toList())
                    }
                } else {
                    val snapped=ed.snap(p)
                    val constrained=if(ed.pattern.precision.orthogonal && s.kind in listOf(Kind.LINE,Kind.MEASURE)) orthogonalEnd(startWorld,snapped.point) else snapped.point
                    ed.cursor=if(constrained==snapped.point) snapped else Snap(constrained,"Axis")
                    ed.preview=s.copy(points=listOf(startWorld,constrained))
                }
            }
        }
        lastScreen=pos
    }
    private fun finish(p: Pt) {
        update(p)
        when(interaction) {
            "select" -> ed.preview?.let { ed.update(it) }
            "poly" -> if(p.distance(start)<18) {
                val point=ed.snap(ed.world(p)).point
                if(ed.polyPoints.lastOrNull()?.distance(point) != 0.0) ed.polyPoints=ed.polyPoints+point
            }
            "draw" -> ed.preview?.let { s ->
                val valid=when(s.kind){
                    Kind.PEN -> s.points.size>1 && s.length()>0.01
                    Kind.RECTANGLE -> abs(s.a.x-s.b.x)>0.001 && abs(s.a.y-s.b.y)>0.001
                    else -> s.a.distance(s.b)>0.001
                }
                if(valid) ed.add(s)
            }
        }
        reset()
    }
    private fun reset() { owner=-1; interaction=""; stylus=false; original=null; ed.preview=null; ed.cursor=null; stroke.clear() }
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
                        if(interaction=="draw" && ed.tool==Tool.PEN) {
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
    Box(modifier.background(Color(0xFFF8F6F0))) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { ed.resize(it.width,it.height) }
            .pointerInteropFilter { input.event(it) }) {
            val scale=ed.pixelsPerCm
            fun screen(p: Pt): Offset = ed.screen(p).let { Offset(it.x.toFloat(),it.y.toFloat()) }
            val min=ed.world(Pt(0.0,0.0)); val max=ed.world(Pt(size.width.toDouble(),size.height.toDouble()))
            val thin=1.dp.toPx()
            if(ed.pattern.precision.showGrid) {
                var step=ed.pattern.precision.grid
                while(step*scale<8.dp.toPx()) step*=10.0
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

            fun label(text: String, at: Pt, color: Color) {
                val p=screen(at)
                drawIntoCanvas { canvas ->
                    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize=12.dp.toPx(); textAlign=Paint.Align.CENTER
                        typeface=Typeface.create(Typeface.DEFAULT,Typeface.BOLD)
                        this.color=android.graphics.Color.rgb(248,246,240); style=Paint.Style.STROKE;strokeWidth=4.dp.toPx()
                        strokeJoin=Paint.Join.ROUND
                    }
                    canvas.nativeCanvas.drawText(text,p.x,p.y-7.dp.toPx(),paint)
                    paint.color=color.toArgb(); paint.style=Paint.Style.FILL
                    canvas.nativeCanvas.drawText(text,p.x,p.y-7.dp.toPx(),paint)
                }
            }
            fun shape(o: Shape, selected: Boolean=false, preview: Boolean=false) {
                val color=if(selected) Color(0xFFCB8A31) else Color(o.layer.color)
                val dash=when {
                    o.kind==Kind.MEASURE || o.layer==Layer.GUIDES -> floatArrayOf(4.dp.toPx(),4.dp.toPx())
                    o.layer==Layer.FOLD -> floatArrayOf(10.dp.toPx(),5.dp.toPx())
                    o.layer==Layer.STITCH -> floatArrayOf(5.dp.toPx(),3.dp.toPx())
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
                if(ed.pattern.precision.dimensions || o.kind==Kind.MEASURE) {
                    if(o.kind==Kind.RECTANGLE) {
                        val r=o.normalized()
                        label("${cm(r.b.x-r.a.x)} cm",Pt((r.a.x+r.b.x)/2,r.a.y),color)
                        label("${cm(r.b.y-r.a.y)} cm",Pt(r.b.x,(r.a.y+r.b.y)/2),color)
                    } else if(o.kind==Kind.LINE || o.kind==Kind.MEASURE) label("${cm(o.a.distance(o.b))} cm",(o.a+o.b)*0.5,color)
                }
                if(selected) {
                    val handles=if(o.kind==Kind.PEN) listOf(o.a,o.b) else vertices
                    handles.forEach { p -> drawCircle(color,4.dp.toPx(),screen(p));drawCircle(Color.White,4.dp.toPx(),screen(p),style=Stroke(thin)) }
                }
            }
            val draft=ed.preview
            ed.pattern.visibleObjects().forEach { o -> if(o.id!=draft?.id) shape(o,ed.selectedId==o.id) }
            draft?.let { shape(it,preview=true) }
            if(ed.polyPoints.isNotEmpty()) {
                val pts=ed.polyPoints+listOfNotNull(ed.cursor?.point)
                if(pts.size>=2) shape(Shape(kind=Kind.POLYLINE,layer=ed.pattern.active,points=pts),preview=true)
                ed.polyPoints.forEach { drawCircle(Color(ed.pattern.active.color),3.dp.toPx(),screen(it)) }
            }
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
