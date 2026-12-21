package com.lydiaperspective.designer

import java.io.ByteArrayOutputStream
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PrintExportTest {
    private fun rectangle(w:Double,h:Double)=Shape(kind=Kind.RECTANGLE,layer=Layer.CUT,points=listOf(Pt(-5.0,-3.0),Pt(w-5.0,h-3.0)))
    @Test fun letterLayoutPreservesCentimetresAndOverlap() {
        val p=letterPlan(Pattern(objects=listOf(rectangle(40.0,50.0))),LetterPrintOptions())
        assertEquals(612,p.pageWidth);assertEquals(792,p.pageHeight)
        assertEquals(3,p.columns);assertEquals(3,p.rows);assertEquals(10,p.totalPages)
        assertEquals(19.05,p.widthCm,1e-9);assertEquals(24.13,p.heightCm,1e-9)
        val a=p.tile(0,0);val b=p.tile(0,1);val c=p.tile(1,0)
        assertEquals(1.0,a.bounds.max.x-b.bounds.min.x,1e-9)
        assertEquals(1.0,a.bounds.max.y-c.bounds.min.y,1e-9)
        val m=p.registration(a).first { q -> p.registration(b).any { it.distance(q)<1e-9 } }
        assertEquals(p.stepX*PDF_POINTS_PER_CM,p.point(a,m).x-p.point(b,m).x,1e-8)
        assertEquals(p.point(a,m).y,p.point(b,m).y,1e-8)
        val o=p.point(a,a.bounds.min);val q=p.point(a,a.bounds.min+Pt(10.0,10.0))
        assertEquals(10*72/2.54,q.x-o.x,1e-9);assertEquals(10*72/2.54,q.y-o.y,1e-9)
        val last=p.tile(p.rows-1,p.columns-1)
        assertTrue(last.bounds.max.x>=p.drawing.max.x+0.5-1e-9)
        assertTrue(last.bounds.max.y>=p.drawing.max.y+0.5-1e-9)
        assertEquals(10,last.page)
    }
    @Test fun orientationAndExactBoundary() {
        val plan=letterPlan(Pattern(objects=listOf(rectangle(18.05,23.13))),LetterPrintOptions())
        assertEquals(1,plan.tileCount)
        val landscape=letterPlan(Pattern(objects=listOf(rectangle(24.0,16.0))),LetterPrintOptions(orientation=LetterOrientation.LANDSCAPE))
        assertEquals(792,landscape.pageWidth);assertEquals(612,landscape.pageHeight);assertEquals(1,landscape.tileCount)
        assertTrue(runCatching { letterPlan(Pattern(objects=listOf(rectangle(99999.0,99999.0))),LetterPrintOptions()) }.isFailure)
    }
    @Test fun generatedPdfHasExactLetterMediaBoxesAndCalibrationAndVectorGeometry() {
        val shape=rectangle(10.0,10.0)
        val plan=letterPlan(Pattern(objects=listOf(shape)),LetterPrintOptions())
        val buffer=ByteArrayOutputStream();LetterPdf.write(plan,"Test (pattern)\\",buffer)
        Loader.loadPDF(buffer.toByteArray()).use { doc ->
            assertEquals(2,doc.numberOfPages)
            for(page in doc.pages) {
                assertEquals(612f,page.mediaBox.width,0f);assertEquals(792f,page.mediaBox.height,0f)
            }
            val calibration=doc.getPage(0).contents.use { it.readBytes().toString(Charsets.US_ASCII) }
            assertTrue(calibration.contains("283.46457 283.46457 re S"))
            val commands=doc.getPage(1).contents.use { it.readBytes().toString(Charsets.US_ASCII) }
            val geometry=commands.substringAfter("% pattern geometry").substringBefore("% end pattern geometry")
            val coords=Regex("(-?[0-9.]+) (-?[0-9.]+) [ml]").findAll(geometry).map {
                Pt(it.groupValues[1].toDouble(),it.groupValues[2].toDouble())
            }.toList()
            assertEquals(4,coords.size)
            assertEquals(10*PDF_POINTS_PER_CM,coords[0].distance(coords[1]),0.00002)
            assertEquals(10*PDF_POINTS_PER_CM,coords[1].distance(coords[2]),0.00002)
            val raster=PDFRenderer(doc).renderImageWithDPI(0,72f)
            assertEquals(612,raster.width);assertEquals(792,raster.height)
        }
    }
    @Test fun unitSwitchDoesNotRescalePdfAndSvgShowsUnitsAndTotals() {
        val a=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(2.54,0.0)))
        val b=a.copy(id="b",points=listOf(Pt(2.54,0.0),Pt(5.08,0.0)))
        val cm=Pattern(objects=listOf(a,b),precision=Precision(connectedTotals=true))
        val inch=cm.copy(precision=cm.precision.copy(units=LengthUnit.INCH))
        assertEquals("1 in",LengthUnit.INCH.display(a.length()))
        assertEquals(25.4,LengthUnit.MM.fromCm(2.54),1e-9)
        assertEquals(2.54,LengthUnit.INCH.toCm(1.0),1e-9)
        assertEquals(letterPlan(cm,LetterPrintOptions()),letterPlan(inch,LetterPrintOptions()))
        val svg=PatternFiles.svg(inch)
        assertTrue(svg.contains(">1 in</text>"));assertTrue(svg.contains(">Total 2 in</text>"))
        assertTrue(svg.contains("points=\"0,0 2.54,0\""))
        val hidden=inch.copy(precision=inch.precision.copy(dimensions=false,connectedTotals=false))
        assertFalse(PatternFiles.svg(hidden).contains("<text"))
    }
    @Test fun customLayersAndUnitsRoundTripInProjectJson() {
        val l=Layer.custom("Hem guide",0xFF112233,LineStyle.FOLD)
        val shape=Shape(kind=Kind.LINE,layer=l,points=listOf(Pt(0.0,0.0),Pt(10.0,0.0)),groupId="group")
        val p=Pattern(objects=listOf(shape),layers=Layer.entries.associateWith { LayerState() }+(l to LayerState(locked=true)),
            active=l,precision=Precision(units=LengthUnit.MM))
        val restored=PatternFiles.decode(PatternFiles.encode(p))
        assertEquals(p,restored)
        assertTrue(PatternFiles.svg(restored).contains("stroke=\"#112233\""))
        assertTrue(PatternFiles.svg(restored).contains("stroke-dasharray=\"0.8 0.4\""))
    }
    @Test fun resizeHandlesPreserveOppositeRectangleCornerAndPolylineClosure() {
        val a=rectangle(10.0,15.0)
        val r=resizeShapeHandle(a,2,Pt(15.0,25.0))!!
        assertEquals(a.a,r.a);assertEquals(Pt(15.0,25.0),r.b)
        val upper=resizeShapeHandle(a,0,Pt(-10.0,-10.0))!!
        assertEquals(a.b,upper.b)
        assertNull(resizeShapeHandle(a,0,a.b))
        val line=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(2.0,0.0)))
        assertEquals(Pt(3.0,1.0),resizeShapeHandle(line,1,Pt(3.0,1.0))!!.b)
        val poly=Shape(kind=Kind.POLYLINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(3.0,0.0),Pt(3.0,3.0),Pt(0.0,0.0)))
        val revised=resizeShapeHandle(poly,0,Pt(-1.0,-1.0))!!
        assertEquals(revised.a,revised.b)
    }
}
