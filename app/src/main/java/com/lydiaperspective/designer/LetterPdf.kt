package com.lydiaperspective.designer

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import kotlin.math.*

/** Minimal vector PDF generator. Every drawing coordinate is expressed in PDF points (72/in). */
object LetterPdf {
    private const val BLACK=0xFF000000L
    private const val MARK=0xFF969696L
    private const val FRAME=0xFFB0B0B0L
    private data class Item(val shape:Shape,val bounds:Bounds)
    private fun num(n:Double):String {
        require(n.isFinite()) { "Invalid print coordinate" }
        val rounded=round(n*100000.0)/100000.0
        return if(rounded==0.0) "0" else BigDecimal.valueOf(rounded).stripTrailingZeros().toPlainString()
    }
    private fun safeText(text:String)=buildString {
        for(c in text) {
            val ch=if(c.code in 32..126) c else ' '
            if(ch=='(' || ch==')' || ch=='\\') append('\\')
            append(ch)
        }
    }
    private class Page(val height:Int) {
        val content=StringBuilder()
        fun raw(s:String){content.appendLine(s)}
        fun stroke(color:Long,width:Double=0.65,dash:List<Double> = emptyList()) {
            val r=((color shr 16) and 255)/255.0;val g=((color shr 8) and 255)/255.0;val b=(color and 255)/255.0
            raw("${num(r)} ${num(g)} ${num(b)} RG ${num(width)} w [${dash.joinToString(" "){num(it)}}] 0 d 1 J 1 j")
        }
        fun line(a:Pt,b:Pt) { raw("${num(a.x)} ${num(height-a.y)} m ${num(b.x)} ${num(height-b.y)} l S") }
        fun rect(x:Double,y:Double,w:Double,h:Double,operation:String="S") {
            raw("${num(x)} ${num(height-y-h)} ${num(w)} ${num(h)} re $operation")
        }
        fun path(points:List<Pt>,closed:Boolean=false) {
            if(points.size<2)return
            raw("${num(points.first().x)} ${num(height-points.first().y)} m")
            for(p in points.drop(1)) raw("${num(p.x)} ${num(height-p.y)} l")
            raw(if(closed)"h S" else "S")
        }
        fun text(text:String,x:Double,y:Double,size:Double=9.0) {
            raw("BT /F1 ${num(size)} Tf 0 g 1 0 0 1 ${num(x)} ${num(height-y)} Tm (${safeText(text)}) Tj ET")
        }
        fun centered(text:String,x:Double,y:Double,size:Double=9.0) {
            // Helvetica average advance; enough for short calibration/tile labels.
            this.text(text,x-text.length*size*0.25,y,size)
        }
        fun bytes():ByteArray=content.toString().toByteArray(Charsets.US_ASCII)
    }
    private fun dash(style:LineStyle)=when(style) {
        LineStyle.SOLID -> emptyList()
        LineStyle.FOLD -> listOf(10.0,5.0)
        LineStyle.STITCH -> listOf(4.0,3.0)
        LineStyle.GUIDE -> listOf(1.5,3.0)
    }
    private fun calibration(plan:LetterPlan,name:String):ByteArray {
        val p=Page(plan.pageHeight)
        val left=PRINT_MARGIN_X
        p.text("LYD Designer - Letter sewing pattern",left,50.0,16.0)
        p.text(name.take(70),left,68.0,10.0)
        p.text("PRINT PAGE 1 FIRST. Paper: US Letter 8.5 x 11 in. Actual size / 100%.",left,88.0,10.0)
        p.text("Disable Fit, Shrink, borderless expansion, and duplex. Do not print as Poster.",left,103.0,9.0)
        p.text("Measure both sides of this square with a ruler before printing the pattern.",left,118.0,9.0)
        val y=140.0;val side=10.0*PDF_POINTS_PER_CM
        p.stroke(BLACK,0.75);p.rect(left,y,side,side)
        p.centered("10 cm",left+side/2,y-5.0,10.0)
        p.text("10 cm",left+side+6,y+side/2,10.0)
        val x=left+side+43
        p.text("Assembly",x,y+15,12.0)
        val notes=listOf("1. Print single-sided at 100%.","2. Start with row 1, column 1.","3. Trim LEFT/TOP where labelled.",
            "4. Match + crosses in the overlap.","5. Tape, then check dimensions.",
            "Overlap: ${num(plan.options.overlapCm)} cm","Solid = cut; long dash = fold","Short dash = stitch; dot = guide")
        notes.forEachIndexed { i,t -> p.text(t,x,y+34+i*13,8.0) }
        val mapY=y+side+28
        p.text("Tile map: ${plan.columns} columns x ${plan.rows} rows - ${plan.tileCount} pattern sheets",left,mapY,10.0)
        val availableHeight=max(15.0,min(185.0,plan.pageHeight-60.0-mapY-8))
        val cell=min((plan.pageWidth-2*left)/plan.columns,availableHeight/plan.rows)
        p.stroke(FRAME,0.4)
        for(tile in plan.tiles()) {
            val tx=left+tile.column*cell;val ty=mapY+8+tile.row*cell
            p.rect(tx,ty,cell,cell)
            if(cell>=13) p.centered(tile.page.toString(),tx+cell/2,ty+cell*0.68,min(8.0,cell*0.5))
        }
        p.text("Page 1 of ${plan.totalPages} - calibration and assembly map",left,plan.pageHeight-PRINT_MARGIN_X,9.0)
        return p.bytes()
    }
    private fun tilePage(plan:LetterPlan,tile:LetterTile,items:List<Item>):ByteArray {
        val p=Page(plan.pageHeight)
        val left=PRINT_MARGIN_X;val top=PRINT_MARGIN_Y
        val w=plan.contentWidthPt;val h=plan.contentHeightPt
        p.text("Page ${tile.page}/${plan.totalPages}   Row ${tile.row+1}/${plan.rows}   Column ${tile.column+1}/${plan.columns}   LETTER - 100%",left,43.0,10.0)
        p.raw("q");p.rect(left,top,w,h,"W n")
        p.raw("% pattern geometry")
        for(item in items) {
            if(!item.bounds.intersects(tile.bounds))continue
            val o=item.shape
            val style=if(o.kind==Kind.MEASURE)LineStyle.GUIDE else o.layer.style
            p.stroke(if(plan.options.color)o.layer.color else BLACK,
                if(o.layer==Layer.CUT)0.9 else 0.65,dash(style))
            p.path(o.vertices().map { plan.point(tile,it) },o.kind==Kind.RECTANGLE)
        }
        p.raw("% end pattern geometry")
        if(plan.options.measurements) for(label in plan.labels) {
            val pos=plan.point(tile,label.position)
            label.guide?.let { (a,b) ->
                p.stroke(MARK,0.5);p.line(plan.point(tile,a),plan.point(tile,b))
            }
            p.centered(label.text,pos.x,pos.y,EXPORT_TEXT_CM*PDF_POINTS_PER_CM)
        }
        p.raw("Q")
        p.stroke(FRAME,0.5,listOf(3.0,3.0));p.rect(left,top,w,h)
        // Overlap crosses sit in identical physical positions on neighbouring tiles.
        p.stroke(MARK,0.5)
        val arm=min(0.14,plan.options.overlapCm/3)*PDF_POINTS_PER_CM
        for(mark in plan.registration(tile)) {
            val q=plan.point(tile,mark)
            p.line(q-Pt(arm,0.0),q+Pt(arm,0.0));p.line(q-Pt(0.0,arm),q+Pt(0.0,arm))
        }
        val trim=when {
            tile.row>0 && tile.column>0 -> "Trim LEFT and TOP at grey frame."
            tile.row>0 -> "Trim TOP at grey frame."
            tile.column>0 -> "Trim LEFT at grey frame."
            else -> "Start tile - keep margins."
        }
        p.text("$trim   Align + crosses. Overlap ${num(plan.options.overlapCm)} cm.",left,plan.pageHeight-PRINT_MARGIN_X,8.0)
        return p.bytes()
    }

    /** Streams a standards-compatible PDF with explicit MediaBoxes and compressed vector page streams. */
    fun write(plan:LetterPlan,name:String,output:OutputStream) {
        val items=plan.objects.map { Item(it,requireNotNull(bounds(listOf(it)))) }
        val tiles=plan.tiles()
        // Protect phones from pathological imports, before any bytes are written.
        var work=0L
        for(tile in tiles) for(item in items) if(item.bounds.intersects(tile.bounds)) {
            work+=item.shape.points.size.toLong()
            require(work<=5_000_000) { "Pattern is too complex for one print export. Hide unrelated layers and retry." }
        }
        val pageCount=plan.totalPages
        val count=3+2*pageCount
        val offsets=LongArray(count+1)
        var position=0L
        fun bytes(data:ByteArray){output.write(data);position+=data.size}
        fun ascii(text:String)=bytes(text.toByteArray(Charsets.US_ASCII))
        fun obj(id:Int,body:String) { offsets[id]=position;ascii("$id 0 obj\n$body\nendobj\n") }
        bytes("%PDF-1.6\n%âãÏÓ\n".toByteArray(Charsets.ISO_8859_1))
        obj(1,"<< /Type /Catalog /Pages 2 0 R /ViewerPreferences << /PrintScaling /None >> >>")
        obj(2,"<< /Type /Pages /Count $pageCount /Kids [${(0 until pageCount).joinToString(" "){ "${4+2*it} 0 R" }}] >>")
        obj(3,"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        for(i in 0 until pageCount) {
            val id=4+2*i
            val stream=if(i==0)calibration(plan,name) else tilePage(plan,tiles[i-1],items)
            val buffer=ByteArrayOutputStream()
            DeflaterOutputStream(buffer).use { it.write(stream) }
            val compressed=buffer.toByteArray()
            obj(id,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${plan.pageWidth} ${plan.pageHeight}] /Resources << /Font << /F1 3 0 R >> >> /Contents ${id+1} 0 R >>")
            offsets[id+1]=position
            ascii("${id+1} 0 obj\n<< /Length ${compressed.size} /Filter /FlateDecode >>\nstream\n")
            bytes(compressed);ascii("\nendstream\nendobj\n")
        }
        val xref=position
        ascii("xref\n0 ${count+1}\n0000000000 65535 f \n")
        for(i in 1..count) ascii(String.format(Locale.US,"%010d 00000 n \n",offsets[i]))
        ascii("trailer\n<< /Size ${count+1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        output.flush()
    }
}
