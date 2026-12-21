package com.lydiaperspective.designer

import org.junit.Assert.*
import org.junit.Test

class GeometryTest {
    @Test fun gridSnapsInCentimetres() {
        assertEquals(Pt(1.5,-2.0),gridSnap(Pt(1.49,-1.91),0.5))
    }
    @Test fun rectangleOffsetRetainsExactDimensions() {
        val r=Shape(kind=Kind.RECTANGLE,layer=Layer.STITCH,points=listOf(Pt(130.0,210.0),Pt(0.0,0.0)))
        val o=offsetRectangle(r,1.5)
        assertEquals(Pt(-1.5,-1.5),o.a)
        assertEquals(133.0,o.b.x-o.a.x,1e-8)
        assertEquals(213.0,o.b.y-o.a.y,1e-8)
        assertEquals(Layer.CUT,o.layer)
    }
    @Test fun curtainUsesFinishedMeasurementsAndHems() {
        val shapes=curtainPanel(Pt(0.0,0.0),140.0,210.0,3.0,12.0,10.0)
        assertEquals(5,shapes.size)
        assertEquals(Pt(146.0,232.0),shapes.first().b)
        assertEquals(Pt(3.0,0.0),shapes[1].a)
        assertEquals(Pt(146.0,222.0),shapes.last().b)
    }
    @Test fun snappingPrefersVisibleEndpointsAndMidpoints() {
        val line=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.3,0.4),Pt(10.3,0.4)))
        val p=Pattern(objects=listOf(line))
        assertEquals(line.a,snapPoint(Pt(0.35,0.4),p,0.2).point)
        assertEquals(5.3,snapPoint(Pt(5.31,0.39),p,0.2).point.x,1e-8)
        val hidden=p.copy(layers=p.layers+(Layer.CUT to LayerState(visible=false)))
        assertEquals(Pt(0.0,0.0),snapPoint(Pt(0.35,0.4),hidden,0.2).point)
        assertEquals(Pt(0.0,0.0),snapPoint(Pt(0.35,0.4),p,0.2,line.id).point)
    }
    @Test fun hitTestHonoursLayerLocks() {
        val line=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(10.0,0.0)))
        val p=Pattern(objects=listOf(line))
        assertEquals(line,hitTest(Pt(5.0,0.1),p,0.2))
        assertNull(hitTest(Pt(5.0,0.1),p.copy(layers=p.layers+(Layer.CUT to LayerState(locked=true))),0.2))
    }
    @Test fun orthogonalEndpointAndTranslation() {
        assertEquals(Pt(8.0,2.0),orthogonalEnd(Pt(2.0,2.0),Pt(8.0,3.0)))
        assertEquals(Pt(2.0,12.0),orthogonalEnd(Pt(2.0,2.0),Pt(3.0,12.0)))
        val line=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(3.0,4.0)))
        assertEquals(5.0,line.translated(Pt(4.0,7.0)).length(),1e-8)
    }
}
