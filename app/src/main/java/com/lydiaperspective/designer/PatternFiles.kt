package com.lydiaperspective.designer

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

object PatternFiles {
    private const val MAX_SHAPES = 10_000
    private const val MAX_POINTS = 200_000
    const val MAX_FILE_BYTES = 16 * 1024 * 1024

    fun encode(p: Pattern): String = JSONObject().apply {
        put("schema", 1)
        put("name", p.name)
        put("active", p.active.name)
        put("precision", JSONObject().apply {
            put("grid",p.precision.grid); put("showGrid",p.precision.showGrid)
            put("snapGrid",p.precision.snapGrid); put("snapPoints",p.precision.snapPoints)
            put("orthogonal",p.precision.orthogonal); put("dimensions",p.precision.dimensions)
            put("penOnly",p.precision.penOnly); put("alignGrid",p.precision.alignGrid)
            put("allowTurns",p.precision.allowTurns); put("smoothing",p.precision.smoothing)
            put("connectedTotals",p.precision.connectedTotals); put("units",p.precision.units.name)
        })
        put("layers", JSONObject().apply {
            p.layers.keys.forEach { l ->
                val s = p.layers.getValue(l)
                put(l.name, JSONObject().put("visible",s.visible).put("locked",s.locked).apply {
                    if(l.custom) { put("label",l.label);put("color",l.color);put("style",l.style.name) }
                })
            }
        })
        put("objects", JSONArray().apply {
            p.objects.forEach { o ->
                put(JSONObject().put("id",o.id).put("kind",o.kind.name).put("layer",o.layer.name)
                    .apply { o.groupId?.let { put("group",it) } }
                    .put("points", JSONArray().apply { o.points.forEach { put(JSONArray().put(it.x).put(it.y)) } }))
            }
        })
    }.toString(2)

    fun decode(text: String): Pattern {
        val root = JSONObject(text)
        require(root.getInt("schema") == 1) { "Unsupported project format" }
        val name = root.getString("name").take(120)
        val options = root.getJSONObject("precision")
        val grid = options.getDouble("grid")
        require(grid.isFinite() && grid in 0.1..100.0) { "Invalid grid" }
        val align = options.optBoolean("alignGrid")
        val smoothing = options.optInt("smoothing",0)
        require(smoothing in 0..100) { "Invalid pen smoothing" }
        val precision = Precision(grid=grid, showGrid=options.getBoolean("showGrid"),
            snapGrid=options.getBoolean("snapGrid") && !align, snapPoints=options.getBoolean("snapPoints"),
            orthogonal=options.optBoolean("orthogonal"), dimensions=options.optBoolean("dimensions",true),
            penOnly=options.optBoolean("penOnly"), alignGrid=align,
            allowTurns=options.optBoolean("allowTurns"), smoothing=smoothing,
            connectedTotals=options.optBoolean("connectedTotals"), units=LengthUnit.valueOf(options.optString("units","CM")))
        val states = root.getJSONObject("layers")
        require(states.length()<=100) { "Too many layers" }
        val definitions=Layer.entries.toMutableList()
        val names=states.keys()
        while(names.hasNext()) {
            val id=names.next()
            if(definitions.any { it.name==id }) continue
            require(id.startsWith("CUSTOM_") && id.length<=120) { "Invalid layer ID" }
            val spec=states.getJSONObject(id)
            val label=spec.getString("label")
            val color=spec.getLong("color")
            require(label.isNotBlank() && label.length<=60 && color in 0xFF000000L..0xFFFFFFFFL) { "Invalid custom layer" }
            definitions.add(Layer(id,label,color,LineStyle.valueOf(spec.getString("style"))))
        }
        val byName=definitions.associateBy { it.name }
        val layers = definitions.associateWith { layer ->
            states.getJSONObject(layer.name).let { LayerState(it.getBoolean("visible"),it.getBoolean("locked")) }
        }
        val array = root.getJSONArray("objects")
        require(array.length() <= MAX_SHAPES) { "Too many shapes" }
        var total = 0
        val ids = mutableSetOf<String>()
        val shapes = List(array.length()) { i ->
            val o = array.getJSONObject(i)
            val id = o.getString("id")
            require(id.length in 1..120 && ids.add(id)) { "Invalid or duplicate object ID" }
            val kind = Kind.valueOf(o.getString("kind"))
            val layer = requireNotNull(byName[o.getString("layer")]) { "Unknown object layer" }
            val a = o.getJSONArray("points")
            require(a.length() >= 2 && (kind in listOf(Kind.PEN,Kind.POLYLINE) || a.length() == 2)) { "Invalid point count" }
            total += a.length()
            require(total <= MAX_POINTS) { "Too many points" }
            val points = List(a.length()) { j ->
                val q = a.getJSONArray(j)
                Pt(q.getDouble(0),q.getDouble(1)).also {
                    require(it.x.isFinite() && it.y.isFinite() && kotlin.math.abs(it.x)<=1e7 && kotlin.math.abs(it.y)<=1e7) { "Invalid coordinate" }
                }
            }
            val group=if(o.has("group") && !o.isNull("group")) o.getString("group") else null
            require(group==null || group.length in 1..120) { "Invalid group ID" }
            Shape(id,kind,layer,points,group).normalized()
        }
        return Pattern(name,shapes,layers,requireNotNull(byName[root.getString("active")]) { "Unknown active layer" },precision)
    }

    private fun escape(s: String) = s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
        .replace("\"","&quot;").replace("'","&apos;")
    private fun number(n: Double): String = String.format(Locale.US, "%.6f",n).trimEnd('0').trimEnd('.').let { if(it=="-0") "0" else it }
    fun svg(p: Pattern): String {
        val objects=p.visibleObjects()
        val labels=exportLabels(p,objects,p.precision.dimensions,p.precision.connectedTotals)
        val b=exportBounds(objects,labels)
        val margin=2.0
        val w=b.width+2*margin;val h=b.height+2*margin
        fun color(value:Long)="#%06x".format(Locale.US,value and 0xFFFFFF)
        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="${number(w*10)}mm" height="${number(h*10)}mm" viewBox="${number(b.min.x-margin)} ${number(b.min.y-margin)} ${number(w)} ${number(h)}">""")
            appendLine("<title>${escape(p.name)}</title>")
            for(o in objects) {
                val style=if(o.kind==Kind.MEASURE) LineStyle.GUIDE else o.layer.style
                val dash=when(style) {
                    LineStyle.FOLD -> " stroke-dasharray=\"0.8 0.4\""
                    LineStyle.STITCH -> " stroke-dasharray=\"0.35 0.25\""
                    LineStyle.GUIDE -> " stroke-dasharray=\"0.2 0.4\""
                    LineStyle.SOLID -> ""
                }
                val attr="""fill="none" stroke="${color(o.layer.color)}" stroke-width="0.045" stroke-linecap="round" stroke-linejoin="round"$dash"""
                if(o.kind==Kind.RECTANGLE) {
                    val r=o.normalized()
                    appendLine("""<rect x="${number(r.a.x)}" y="${number(r.a.y)}" width="${number(r.b.x-r.a.x)}" height="${number(r.b.y-r.a.y)}" $attr/>""")
                } else {
                    appendLine("""<polyline points="${o.points.joinToString(" "){"${number(it.x)},${number(it.y)}"}}" $attr/>""")
                }
            }
            for(label in labels) {
                label.guide?.let { (a,z) ->
                    appendLine("""<line x1="${number(a.x)}" y1="${number(a.y)}" x2="${number(z.x)}" y2="${number(z.y)}" stroke="${color(label.color)}" stroke-width="0.025"/>""")
                }
                appendLine("""<text x="${number(label.position.x)}" y="${number(label.position.y)}" font-size="${number(EXPORT_TEXT_CM)}" font-family="sans-serif" text-anchor="middle" fill="${color(label.color)}">${escape(label.text)}</text>""")
            }
            appendLine("</svg>")
        }
    }
}

class LocalPatternStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir,"current-pattern.json"))
    fun load(): Pattern? = if (file.baseFile.exists()) PatternFiles.decode(file.readFully().toString(Charsets.UTF_8)) else null
    fun save(pattern: Pattern) {
        val output = file.startWrite()
        try {
            output.write(PatternFiles.encode(pattern).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
}
