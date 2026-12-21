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
enum class Layer(val label: String, val color: Long) {
    CUT("Cut lines", 0xFFB94B39), STITCH("Stitch lines", 0xFF227A73),
    FOLD("Fold lines", 0xFF7955A7), GUIDES("Guides", 0xFF4674AF),
    NOTES("Notes", 0xFF494E56)
}
data class Shape(val id: String = UUID.randomUUID().toString(), val kind: Kind, val layer: Layer, val points: List<Pt>) {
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
data class LayerState(val visible: Boolean = true, val locked: Boolean = false)
data class Precision(val grid: Double = 1.0, val showGrid: Boolean = true, val snapGrid: Boolean = true,
                     val snapPoints: Boolean = true, val orthogonal: Boolean = false, val dimensions: Boolean = true,
                     val penOnly: Boolean = false)
data class Pattern(val name: String = "Untitled pattern", val objects: List<Shape> = emptyList(),
                   val layers: Map<Layer, LayerState> = Layer.entries.associateWith { LayerState() },
                   val active: Layer = Layer.CUT, val precision: Precision = Precision()) {
    fun visible(layer: Layer) = layers[layer]?.visible == true
    fun editable(layer: Layer) = visible(layer) && layers[layer]?.locked == false
    fun visibleObjects() = objects.filter { visible(it.layer) }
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
fun segmentDistance(p: Pt, a: Pt, b: Pt): Double {
    val d = b - a
    val len2 = d.x*d.x + d.y*d.y
    if (len2 == 0.0) return p.distance(a)
    val t = (((p.x-a.x)*d.x + (p.y-a.y)*d.y)/len2).coerceIn(0.0,1.0)
    return p.distance(a + d*t)
}
data class Snap(val point: Pt, val type: String? = null)
fun snapPoint(p: Pt, pattern: Pattern, radiusCm: Double, excludeId: String? = null): Snap {
    val s = pattern.precision
    if (s.snapPoints) {
        var nearest: Pt? = null
        var best = radiusCm
        var type = "Point"
        fun consider(q: Pt, label: String) {
            val d = p.distance(q)
            if (d < best) { best = d; nearest = q; type = label }
        }
        for (shape in pattern.visibleObjects()) {
            if (shape.id == excludeId) continue
            val vertices = if (shape.kind == Kind.PEN) listOf(shape.a,shape.b) else shape.vertices()
            vertices.forEach { consider(it, "Endpoint") }
            if (shape.kind != Kind.PEN) shape.segments().forEach { (a,b) -> consider((a+b)*0.5,"Midpoint") }
        }
        nearest?.let { return Snap(it,type) }
    }
    return if (s.snapGrid) Snap(gridSnap(p,s.grid),"Grid") else Snap(p)
}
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
