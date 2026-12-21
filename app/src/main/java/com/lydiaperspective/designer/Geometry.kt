package com.lydiaperspective.designer

import kotlin.math.*
import java.util.UUID

/** All coordinates, dimensions and allowances are physical centimetres. */
data class Pt(val x: Double, val y: Double) {
    operator fun plus(b: Pt) = Pt(x + b.x, y + b.y)
    operator fun minus(b: Pt) = Pt(x - b.x, y - b.y)
    operator fun times(k: Double) = Pt(x * k, y * k)
    fun distance(b: Pt) = hypot(x - b.x, y - b.y)
}
enum class Kind { LINE, RECTANGLE, PEN, POLYLINE, MEASURE }
enum class Tool(val label: String, val glyph: String) {
    SELECT("Select", "↖"), PEN("Pen", "✎"), LINE("Line", "╱"),
    RECTANGLE("Rectangle", "▭"), POLYLINE("Polyline", "⌁"),
    MEASURE("Measure", "↔"), PAN("Pan", "✥")
}
enum class LineStyle(val label: String) {
    SOLID("Solid"), FOLD("Long dash"), STITCH("Short dash"), GUIDE("Dotted")
}
data class Layer(val name: String,val label: String,val color: Long,val style: LineStyle=LineStyle.SOLID) {
    val custom get()=name.startsWith("CUSTOM_")
    companion object {
        val CUT=Layer("CUT","Cut lines",0xFFB94B39)
        val STITCH=Layer("STITCH","Stitch lines",0xFF227A73,LineStyle.STITCH)
        val FOLD=Layer("FOLD","Fold lines",0xFF7955A7,LineStyle.FOLD)
        val GUIDES=Layer("GUIDES","Guides",0xFF4674AF,LineStyle.GUIDE)
        val NOTES=Layer("NOTES","Notes",0xFF494E56)
        val entries=listOf(CUT,STITCH,FOLD,GUIDES,NOTES)
        fun custom(label: String,color: Long,style: LineStyle)=Layer("CUSTOM_${UUID.randomUUID()}",label,color,style)
    }
}

/** Display units only. Model coordinates and export geometry always stay in cm. */
enum class LengthUnit(val symbol: String,val cmPerUnit: Double,val decimals: Int) {
    CM("cm",1.0,2), MM("mm",0.1,2), INCH("in",2.54,4), FOOT("ft",30.48,4), YARD("yd",91.44,4);
    fun fromCm(cm: Double)=cm/cmPerUnit
    fun toCm(value: Double)=value*cmPerUnit
    fun format(cm: Double): String=java.lang.String.format(java.util.Locale.US,"%.${decimals}f",fromCm(cm))
        .trimEnd('0').trimEnd('.').let { if(it=="-0") "0" else it }
    fun display(cm: Double)="${format(cm)} $symbol"
    fun input(cm: Double)=java.math.BigDecimal.valueOf(fromCm(cm)).stripTrailingZeros().toPlainString()
}
data class Shape(val id: String = UUID.randomUUID().toString(), val kind: Kind, val layer: Layer, val points: List<Pt>, val groupId: String? = null) {
    val a get() = points.first()
    val b get() = points.last()
    fun vertices(): List<Pt> = if (kind == Kind.RECTANGLE) listOf(a, Pt(b.x, a.y), b, Pt(a.x, b.y)) else points
    fun segments(): List<Pair<Pt, Pt>> = vertices().let { p ->
        p.zipWithNext() + if (kind == Kind.RECTANGLE) listOf(p.last() to p.first()) else emptyList()
    }
    fun translated(delta: Pt) = copy(points = points.map { it + delta })
    fun normalized() = if (kind == Kind.RECTANGLE) copy(points = listOf(Pt(min(a.x,b.x),min(a.y,b.y)),Pt(max(a.x,b.x),max(a.y,b.y)))) else this
    fun length() = segments().sumOf { (a,b) -> a.distance(b) }
}
/** Handles for vector shapes; freehand strokes are not deformed by corner editing. */
fun resizeHandles(shape:Shape):List<Pt> = when(shape.kind) {
    Kind.RECTANGLE -> shape.normalized().vertices()
    Kind.LINE,Kind.MEASURE -> listOf(shape.a,shape.b)
    Kind.POLYLINE -> shape.points
    Kind.PEN -> emptyList()
}
fun resizeShapeHandle(shape:Shape,index:Int,target:Pt):Shape? {
    val handles=resizeHandles(shape)
    if(index !in handles.indices || !target.x.isFinite() || !target.y.isFinite() ||
        abs(target.x)>1e7 || abs(target.y)>1e7) return null
    val result=when(shape.kind) {
        Kind.RECTANGLE -> shape.copy(points=listOf(handles[(index+2)%4],target)).normalized()
        Kind.LINE,Kind.MEASURE -> shape.copy(points=shape.points.toMutableList().also { it[index]=target })
        Kind.POLYLINE -> shape.copy(points=shape.points.toMutableList().also {
            val closed=it.first()==it.last()
            it[index]=target
            if(closed && index==0) it[it.lastIndex]=target
            if(closed && index==it.lastIndex) it[0]=target
        })
        Kind.PEN -> return null
    }
    return if(result.kind==Kind.RECTANGLE) result.takeIf { abs(it.b.x-it.a.x)>1e-6 && abs(it.b.y-it.a.y)>1e-6 }
    else result.takeIf { it.segments().all { (a,b)->a.distance(b)>1e-6 } }
}

enum class DimensionKind(val title: String) {
    LENGTH("Length"), WIDTH("Width"), HEIGHT("Height"), SEGMENT("Segment length")
}
data class DimensionRef(val shapeId: String, val kind: DimensionKind, val segment: Int = 0)
data class DimensionLabel(val ref: DimensionRef, val anchor: Pt, val length: Double)

/** Label geometry is shared by the renderer, hit targets and editor. */
fun dimensionsOf(shape: Shape): List<DimensionLabel> {
    fun label(kind: DimensionKind, a: Pt, b: Pt, segment: Int = 0) =
        DimensionLabel(DimensionRef(shape.id,kind,segment),(a+b)*0.5,a.distance(b))
    return when (shape.kind) {
        Kind.LINE, Kind.MEASURE -> listOf(label(DimensionKind.LENGTH,shape.a,shape.b))
        Kind.RECTANGLE -> {
            val r=shape.normalized()
            val topRight=Pt(r.b.x,r.a.y)
            listOf(label(DimensionKind.WIDTH,r.a,topRight),label(DimensionKind.HEIGHT,topRight,r.b))
        }
        Kind.POLYLINE -> if (shape.points.size<=50)
            shape.points.zipWithNext().mapIndexed { i,(a,b) -> label(DimensionKind.SEGMENT,a,b,i) }
            else emptyList()
        Kind.PEN -> emptyList()
    }
}

/** Apply a numeric dimension without snapping or changing the selected segment's angle. */
fun resizeDimension(shape: Shape, ref: DimensionRef, length: Double): Shape {
    require(length.isFinite() && length in 0.000001..1_000_000.0) { "Enter a positive measurement (up to 1,000,000 cm)." }
    val dimension=dimensionsOf(shape).firstOrNull { it.ref==ref }
    requireNotNull(dimension) { "Measurement no longer exists." }
    if(length==dimension.length) return shape
    fun endpoint(a: Pt,b: Pt): Pt {
        val previous=a.distance(b)
        require(previous>0.0) { "A zero-length line has no direction." }
        return a+(b-a)*(length/previous)
    }
    val resized=when(ref.kind) {
        DimensionKind.LENGTH -> shape.copy(points=listOf(shape.a,endpoint(shape.a,shape.b)))
        DimensionKind.WIDTH -> shape.normalized().let { r -> r.copy(points=listOf(r.a,Pt(r.a.x+length,r.b.y))) }
        DimensionKind.HEIGHT -> shape.normalized().let { r -> r.copy(points=listOf(r.a,Pt(r.b.x,r.a.y+length))) }
        DimensionKind.SEGMENT -> {
            val points=shape.points.toMutableList()
            val i=ref.segment
            val closed=points.first()==points.last()
            points[i+1]=endpoint(points[i],points[i+1])
            // A closed polyline keeps its shared closing vertex. Adjacent edges may change.
            if(closed && i+1==points.lastIndex) points[0]=points.last()
            shape.copy(points=points)
        }
    }
    require(resized.points.all { it.x.isFinite() && it.y.isFinite() && abs(it.x)<=1e7 && abs(it.y)<=1e7 }) {
        "Measurement would place a point outside the supported drawing area."
    }
    return resized
}

data class LayerState(val visible: Boolean = true, val locked: Boolean = false)
data class Precision(val grid: Double = 1.0, val showGrid: Boolean = true, val snapGrid: Boolean = true,
                     val snapPoints: Boolean = true, val orthogonal: Boolean = false, val dimensions: Boolean = true,
                     val penOnly: Boolean = false, val alignGrid: Boolean = false,
                     val allowTurns: Boolean = false, val smoothing: Int = 0, val connectedTotals: Boolean = false, val units: LengthUnit = LengthUnit.CM) {
    val constrainsAxis get() = orthogonal || alignGrid
}
data class Pattern(val name: String = "Untitled pattern", val objects: List<Shape> = emptyList(),
                   val layers: Map<Layer, LayerState> = Layer.entries.associateWith { LayerState() },
                   val active: Layer = Layer.CUT, val precision: Precision = Precision()) {
    fun visible(layer: Layer) = layers[layer]?.visible == true
    fun editable(layer: Layer) = visible(layer) && layers[layer]?.locked == false
    fun visibleObjects() = objects.filter { visible(it.layer) }
    fun groupSelection(id: String): Set<String> {
        val shape=objects.firstOrNull { it.id==id } ?: return emptySet()
        return shape.groupId?.let { group -> objects.filter { it.groupId==group }.map { it.id }.toSet() }
            ?: setOf(id)
    }
}
/** A combined measurement is the union of connected collinear vector segments. */
data class ConnectedSpan(val a: Pt, val b: Pt) {
    val length get() = a.distance(b)
}
private const val CONNECT_EPS=0.00001 // centimetres: joins only numerical coincidence, not visible gaps
private const val ANGLE_BUCKET=0.0000001
private data class AxisBucket(val angle: Long,val offset: Long)
private data class Interval(val start: Double,val end: Double)
private class AxisRun(val origin: Pt,val unit: Pt) {
    val normal=Pt(-unit.y,unit.x)
    val intervals=mutableListOf<Interval>()
}
private fun dot(a: Pt,b: Pt)=a.x*b.x+a.y*b.y

fun connectedSpans(pattern: Pattern): List<ConnectedSpan> {
    val buckets=mutableMapOf<AxisBucket,MutableList<AxisRun>>()
    val runs=mutableListOf<AxisRun>()
    for(shape in pattern.visibleObjects()) {
        if(shape.kind !in listOf(Kind.LINE,Kind.RECTANGLE,Kind.POLYLINE)) continue
        for((a,b) in shape.segments()) {
            val d=b-a; val length=a.distance(b)
            if(length<=CONNECT_EPS) continue
            val unit=when {
                abs(d.x)<=CONNECT_EPS -> Pt(0.0,1.0)
                abs(d.y)<=CONNECT_EPS -> Pt(1.0,0.0)
                d.x<0 -> d*(-1.0/length)
                else -> d*(1.0/length)
            }
            val key=AxisBucket((atan2(unit.y,unit.x)/ANGLE_BUCKET).roundToLong(),
                (dot(a,Pt(-unit.y,unit.x))/CONNECT_EPS).roundToLong())
            var matched: AxisRun?=null
            search@ for(da in -1L..1L) for(db in -1L..1L) {
                for(run in buckets[AxisBucket(key.angle+da,key.offset+db)].orEmpty()) {
                    if(abs(dot(a-run.origin,run.normal))<=CONNECT_EPS &&
                        abs(dot(b-run.origin,run.normal))<=CONNECT_EPS) {
                        matched=run;break@search
                    }
                }
            }
            val run=matched ?: AxisRun(a,unit).also {
                buckets.getOrPut(key){mutableListOf()}.add(it);runs.add(it)
            }
            val x=dot(a-run.origin,run.unit);val y=dot(b-run.origin,run.unit)
            run.intervals.add(Interval(min(x,y),max(x,y)))
        }
    }
    return buildList {
        for(run in runs) {
            val intervals=run.intervals.sortedBy { it.start }
            if(intervals.size<2) continue
            var start=intervals[0].start;var end=intervals[0].end
            var longest=end-start
            fun emit() {
                // Duplicate or entirely contained spans do not produce redundant totals.
                if(end-start>longest+CONNECT_EPS) add(ConnectedSpan(run.origin+run.unit*start,run.origin+run.unit*end))
            }
            for(i in 1 until intervals.size) {
                val next=intervals[i]
                if(next.start<=end+CONNECT_EPS) {
                    end=max(end,next.end);longest=max(longest,next.end-next.start)
                } else {
                    emit();start=next.start;end=next.end;longest=end-start
                }
            }
            emit()
        }
    }
}

/** Atomic group operations preserve coordinates and layer assignments. */
fun groupedShapes(shapes: List<Shape>, ids: Set<String>, groupId: String?): List<Shape> =
    shapes.map { if(it.id in ids) it.copy(groupId=groupId) else it }

fun duplicateShapes(shapes: List<Shape>, delta: Pt): List<Shape> {
    val newGroups=mutableMapOf<String,String>()
    return shapes.map { shape ->
        shape.translated(delta).copy(id=UUID.randomUUID().toString(),
            groupId=shape.groupId?.let { newGroups.getOrPut(it){UUID.randomUUID().toString()} })
    }
}

data class Bounds(val min: Pt, val max: Pt) {
    val width get() = max.x - min.x
    val height get() = max.y - min.y
}
fun bounds(shapes: List<Shape>): Bounds? {
    val pts = shapes.flatMap { it.vertices() }
    if (pts.isEmpty()) return null
    return Bounds(Pt(pts.minOf { it.x }, pts.minOf { it.y }), Pt(pts.maxOf { it.x }, pts.maxOf { it.y }))
}
fun gridSnap(p: Pt, spacing: Double): Pt {
    require(spacing.isFinite() && spacing > 0)
    return Pt(round(p.x / spacing) * spacing, round(p.y / spacing) * spacing)
}
/** Display an integer multiple of the real snap spacing at low zoom. */
fun visibleGridSpacing(spacing: Double, pixelsPerCm: Double, minPixels: Double): Double {
    val required = minPixels/(spacing*pixelsPerCm)
    return spacing * when {
        required <= 1.0 -> 1.0
        required <= 2.0 -> 2.0
        required <= 5.0 -> 5.0
        else -> ceil(required/5.0)*5.0
    }
}

fun segmentDistance(p: Pt, a: Pt, b: Pt): Double {
    val d = b - a
    val len2 = d.x*d.x + d.y*d.y
    if (len2 == 0.0) return p.distance(a)
    val t = (((p.x-a.x)*d.x + (p.y-a.y)*d.y)/len2).coerceIn(0.0,1.0)
    return p.distance(a + d*t)
}
data class Snap(val point: Pt, val type: String? = null)
/** Intersection of two finite segments; collinear overlaps have no unique intersection. */
fun segmentIntersection(a: Pt, b: Pt, c: Pt, d: Pt): Pt? {
    fun cross(u: Pt, v: Pt) = u.x*v.y-u.y*v.x
    val r = b-a; val s = d-c
    val determinant = cross(r,s)
    if (abs(determinant) <= 1e-10*r.distance(Pt(0.0,0.0))*s.distance(Pt(0.0,0.0))) return null
    val t = cross(c-a,s)/determinant
    val u = cross(c-a,r)/determinant
    return if (t in 0.0..1.0 && u in 0.0..1.0) a+r*t else null
}

/** Object points take priority over grid points; an axis constraint never moves a snapped point off its axis. */
fun snapPoint(p: Pt, pattern: Pattern, radiusCm: Double, excludeId: String? = null, axisAnchor: Pt? = null, excludeIds: Set<String> = emptySet()): Snap {
    val s = pattern.precision
    val horizontal = axisAnchor != null && abs(p.x-axisAnchor.x) >= abs(p.y-axisAnchor.y)
    fun project(q: Pt): Pt = axisAnchor?.let {
        if (horizontal) Pt(q.x,it.y) else Pt(it.x,q.y)
    } ?: q
    if (s.snapPoints) {
        var nearest: Pt? = null
        var best = radiusCm
        var type = "Point"
        val nearby = mutableListOf<Pair<Pt,Pt>>()
        fun consider(q: Pt, label: String) {
            if (q.distance(project(q)) > 1e-8) return
            val d = p.distance(q)
            if (d < best) { best = d; nearest = q; type = label }
        }
        for (shape in pattern.visibleObjects()) {
            if (shape.id == excludeId || shape.id in excludeIds) continue
            val vertices = if (shape.kind == Kind.PEN) listOf(shape.a,shape.b) else shape.vertices()
            vertices.forEach { consider(it, "Endpoint") }
            if (shape.kind != Kind.PEN) shape.segments().forEach { (a,b) ->
                consider((a+b)*0.5,"Midpoint")
                if (segmentDistance(p,a,b) < radiusCm) nearby.add(a to b)
            }
        }
        // Bound pairwise work to the closest local segments even in dense drawings.
        val local = nearby.sortedBy { (a,b) -> segmentDistance(p,a,b) }.take(128)
        for (i in local.indices) for (j in i+1 until local.size) {
            val (a,b) = local[i]; val (c,d) = local[j]
            segmentIntersection(a,b,c,d)?.let { consider(it,"Intersection") }
        }
        nearest?.let { return Snap(it,type) }
    }
    val point = project(if (s.snapGrid) gridSnap(p,s.grid) else p)
    val label = when {
        s.snapGrid && axisAnchor != null -> "Grid / axis"
        s.snapGrid -> "Grid"
        axisAnchor != null -> "Axis"
        else -> null
    }
    return Snap(point,label)
}

/** Snap or align a straight segment from an existing anchor. */
fun draftEnd(p: Pt, anchor: Pt, pattern: Pattern, radiusCm: Double): Snap =
    snapPoint(p,pattern,radiusCm,axisAnchor=anchor.takeIf { pattern.precision.constrainsAxis })

/** A constrained pen follows the grid or its axes. Turns are separate orthogonal segments. */
fun penTurn(p: Pt, anchor: Pt, pattern: Pattern, radiusCm: Double): Snap =
    snapPoint(p,pattern,radiusCm,axisAnchor=anchor)

/** Keep guided strokes as concise, editable polylines instead of duplicating collinear samples. */
fun appendGuidedVertex(points: MutableList<Pt>, next: Pt) {
    if (points.lastOrNull()==next) return
    if (points.size>=2) {
        val a=points[points.lastIndex-1]; val b=points.last()
        val u=b-a; val v=next-b
        if (abs(u.x*v.y-u.y*v.x)<1e-8 && u.x*v.x+u.y*v.y>0) {
            points[points.lastIndex]=next
            return
        }
    }
    points.add(next)
}

/** Interpolate freehand samples; 100% is handled as a two-point vector, not a curved stroke. */
fun smoothPen(previous: Pt, sample: Pt, smoothing: Int): Pt =
    previous + (sample-previous)*(1.0-0.9*smoothing.coerceIn(0,99)/99.0)

fun orthogonalEnd(a: Pt, b: Pt): Pt = if (abs(b.x-a.x) >= abs(b.y-a.y)) Pt(b.x,a.y) else Pt(a.x,b.y)
fun hitTest(p: Pt, pattern: Pattern, radiusCm: Double): Shape? {
    var best = radiusCm
    var found: Shape? = null
    for (shape in pattern.objects.asReversed().filter { pattern.editable(it.layer) }) {
        val d = shape.segments().minOfOrNull { (a,b) -> segmentDistance(p,a,b) } ?: Double.POSITIVE_INFINITY
        if (d < best) { best = d; found = shape }
    }
    if (found == null) found = pattern.objects.asReversed().firstOrNull {
        if (it.kind != Kind.RECTANGLE || !pattern.editable(it.layer)) false else {
            val r = it.normalized(); p.x in r.a.x..r.b.x && p.y in r.a.y..r.b.y
        }
    }
    return found
}
fun offsetRectangle(rect: Shape, allowance: Double): Shape {
    require(rect.kind == Kind.RECTANGLE && allowance.isFinite() && allowance > 0)
    val r = rect.normalized()
    return Shape(kind=Kind.RECTANGLE, layer=Layer.CUT, points=listOf(r.a-Pt(allowance,allowance),r.b+Pt(allowance,allowance)))
}
fun curtainPanel(origin: Pt, width: Double, height: Double, side: Double, top: Double, bottom: Double): List<Shape> {
    require(listOf(width,height,side,top,bottom).all { it.isFinite() && it >= 0 } && width > 0 && height > 0)
    val w = width + 2*side; val h = height + top + bottom
    fun shape(kind: Kind, layer: Layer, a: Pt, b: Pt) = Shape(kind=kind,layer=layer,points=listOf(origin+a,origin+b))
    return buildList {
        add(shape(Kind.RECTANGLE,Layer.CUT,Pt(0.0,0.0),Pt(w,h)))
        if (side > 0) {
            add(shape(Kind.LINE,Layer.FOLD,Pt(side,0.0),Pt(side,h)))
            add(shape(Kind.LINE,Layer.FOLD,Pt(w-side,0.0),Pt(w-side,h)))
        }
        if (top > 0) add(shape(Kind.LINE,Layer.FOLD,Pt(0.0,top),Pt(w,top)))
        if (bottom > 0) add(shape(Kind.LINE,Layer.FOLD,Pt(0.0,h-bottom),Pt(w,h-bottom)))
    }
}
