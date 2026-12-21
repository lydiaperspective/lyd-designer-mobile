package com.lydiaperspective.designer

import kotlin.math.*

const val PDF_POINTS_PER_CM=72.0/2.54
const val EXPORT_TEXT_CM=0.38
data class ExportLabel(val text:String,val position:Pt,val color:Long,val guide:Pair<Pt,Pt>?=null)

fun exportLabels(pattern:Pattern,objects:List<Shape>,individual:Boolean,totals:Boolean):List<ExportLabel> = buildList {
    val unit=pattern.precision.units
    for(shape in objects) if(individual || shape.kind==Kind.MEASURE) {
        dimensionsOf(shape).forEach { d ->
            add(ExportLabel(unit.display(d.length),d.anchor-Pt(0.0,0.25),shape.layer.color))
        }
    }
    if(totals) for(span in connectedSpans(pattern.copy(objects=objects))) {
        val d=span.b-span.a;val length=span.length
        if(length<=0.0) continue
        var normal=Pt(-d.y/length,d.x/length)
        if(normal.y>0.0 || (normal.y==0.0 && normal.x<0.0)) normal=normal*(-1.0)
        val a=span.a+normal*0.9;val b=span.b+normal*0.9
        add(ExportLabel("Total ${unit.display(length)}",(a+b)*0.5-Pt(0.0,0.2),0xFF277F77,a to b))
    }
}

fun exportBounds(objects:List<Shape>,labels:List<ExportLabel>):Bounds {
    val b=requireNotNull(bounds(objects)) { "No visible shapes to export." }
    var left=b.min.x;var top=b.min.y;var right=b.max.x;var bottom=b.max.y
    fun include(p:Pt) { left=min(left,p.x);top=min(top,p.y);right=max(right,p.x);bottom=max(bottom,p.y) }
    for(label in labels) {
        // Conservative font width envelope; never change the geometry's physical scale.
        val half=label.text.length*EXPORT_TEXT_CM*0.4
        include(label.position-Pt(half,EXPORT_TEXT_CM))
        include(label.position+Pt(half,EXPORT_TEXT_CM*0.3))
        label.guide?.let { (a,b) -> include(a);include(b) }
    }
    return Bounds(Pt(left,top),Pt(right,bottom))
}

enum class LetterOrientation(val label:String,val width:Int,val height:Int) {
    PORTRAIT("Portrait",612,792), LANDSCAPE("Landscape",792,612)
}
data class LetterPrintOptions(val orientation:LetterOrientation=LetterOrientation.PORTRAIT,
    val overlapCm:Double=1.0,val measurements:Boolean=false,val color:Boolean=false)

const val PRINT_MARGIN_X=36.0
const val PRINT_MARGIN_Y=54.0
const val MAX_PRINT_TILES=400

data class LetterTile(val row:Int,val column:Int,val page:Int,val bounds:Bounds)
data class LetterPlan(val options:LetterPrintOptions,val drawing:Bounds,val columns:Int,val rows:Int,
    val origin:Pt,val objects:List<Shape>,val labels:List<ExportLabel>) {
    val pageWidth get()=options.orientation.width
    val pageHeight get()=options.orientation.height
    val contentWidthPt get()=pageWidth-2*PRINT_MARGIN_X
    val contentHeightPt get()=pageHeight-2*PRINT_MARGIN_Y
    val widthCm get()=contentWidthPt/PDF_POINTS_PER_CM
    val heightCm get()=contentHeightPt/PDF_POINTS_PER_CM
    val stepX get()=widthCm-options.overlapCm
    val stepY get()=heightCm-options.overlapCm
    val tileCount get()=columns*rows
    val totalPages get()=tileCount+1
    fun tile(row:Int,col:Int):LetterTile {
        require(row in 0 until rows && col in 0 until columns)
        val a=origin+Pt(col*stepX,row*stepY)
        return LetterTile(row,col,2+row*columns+col,Bounds(a,a+Pt(widthCm,heightCm)))
    }
    fun tiles()=List(tileCount){tile(it/columns,it%columns)}
    /** Page coordinates in points, with a top-left origin for drawing convenience. */
    fun point(tile:LetterTile,p:Pt)=Pt(PRINT_MARGIN_X+(p.x-tile.bounds.min.x)*PDF_POINTS_PER_CM,
        PRINT_MARGIN_Y+(p.y-tile.bounds.min.y)*PDF_POINTS_PER_CM)
    /** Identical physical marks on both sheets in every shared overlap. */
    fun registration(tile:LetterTile):List<Pt> = buildList {
        val o=options.overlapCm/2
        fun addVertical(x:Double) { add(tile.bounds.min+Pt(x,1.5));add(tile.bounds.min+Pt(x,heightCm-1.5)) }
        fun addHorizontal(y:Double) { add(tile.bounds.min+Pt(1.5,y));add(tile.bounds.min+Pt(widthCm-1.5,y)) }
        if(tile.column>0) addVertical(o)
        if(tile.column<columns-1) addVertical(widthCm-o)
        if(tile.row>0) addHorizontal(o)
        if(tile.row<rows-1) addHorizontal(heightCm-o)
    }
}
fun letterPlan(pattern:Pattern,options:LetterPrintOptions):LetterPlan {
    require(options.overlapCm.isFinite() && options.overlapCm in 0.5..2.5) { "Overlap must be 0.5–2.5 cm." }
    val objects=pattern.visibleObjects().filter { options.measurements || it.kind!=Kind.MEASURE }
    val labels=if(options.measurements) exportLabels(pattern,objects,true,pattern.precision.connectedTotals) else emptyList()
    val drawing=exportBounds(objects,labels)
    val padding=0.5
    val width=(options.orientation.width-2*PRINT_MARGIN_X)/PDF_POINTS_PER_CM
    val height=(options.orientation.height-2*PRINT_MARGIN_Y)/PDF_POINTS_PER_CM
    fun count(length:Double,capacity:Double):Int {
        val remaining=max(0.0,length+2*padding-capacity)
        val n=1+ceil(max(0.0,remaining/(capacity-options.overlapCm)-1e-10))
        require(n.isFinite() && n<=MAX_PRINT_TILES) { "Pattern exceeds the ${MAX_PRINT_TILES}-sheet export limit." }
        return n.toInt()
    }
    val columns=count(drawing.width,width);val rows=count(drawing.height,height)
    require(columns.toLong()*rows<=MAX_PRINT_TILES) { "Pattern exceeds the ${MAX_PRINT_TILES}-sheet export limit." }
    return LetterPlan(options,drawing,columns,rows,drawing.min-Pt(padding,padding),objects,labels)
}

fun Bounds.intersects(other:Bounds):Boolean =
    min.x<=other.max.x && max.x>=other.min.x && min.y<=other.max.y && max.y>=other.min.y
