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
    @Test fun gridSnapOffAndAlignmentUseDifferentCoordinates() {
        val start=Pt(0.3,1.2)
        val end=Pt(7.6,2.1)
        val base=Pattern(precision=Precision(snapPoints=false))
        assertEquals(Pt(8.0,2.0),draftEnd(end,start,base,0.2).point)
        val align=base.copy(precision=base.precision.copy(snapGrid=false,alignGrid=true))
        assertEquals(Pt(7.6,1.2),draftEnd(end,start,align,0.2).point)
        assertEquals(Pt(0.3,7.6),draftEnd(Pt(1.3,7.6),start,align,0.2).point)
        val off=base.copy(precision=base.precision.copy(snapGrid=false))
        assertEquals(end,draftEnd(end,start,off,0.2).point)
    }

    @Test fun snappingIntersectionsOfVisibleFiniteSegments() {
        val a=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,3.0),Pt(10.0,3.0)))
        val b=Shape(kind=Kind.LINE,layer=Layer.FOLD,points=listOf(Pt(2.0,0.0),Pt(2.0,8.0)))
        val p=Pattern(objects=listOf(a,b),precision=Precision(snapGrid=false))
        val cursor=Pt(2.05,3.02)
        assertEquals(Snap(Pt(2.0,3.0),"Intersection"),snapPoint(cursor,p,0.2))
        assertEquals(Snap(cursor),snapPoint(cursor,p,0.2,b.id))
        assertEquals(Snap(cursor),snapPoint(cursor,p.copy(layers=p.layers+(Layer.FOLD to LayerState(visible=false))),0.2))
        assertNull(segmentIntersection(a.a,a.b,Pt(11.0,0.0),Pt(11.0,8.0)))
        assertNull(segmentIntersection(a.a,a.b,Pt(0.0,3.0),Pt(5.0,3.0)))
    }

    @Test fun constrainedEndpointDoesNotMoveObjectSnapOffAxis() {
        val a=Pt(0.0,0.3)
        val shape=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(8.0,0.4),Pt(10.0,0.4)))
        val p=Pattern(objects=listOf(shape),precision=Precision(orthogonal=true))
        val result=draftEnd(Pt(7.95,0.4),a,p,0.3)
        assertEquals(Pt(8.0,0.3),result.point)
        assertEquals("Grid / axis",result.type)
    }

    @Test fun guidedPenMakesAxisTurnsAndCompactsCollinearSamples() {
        val p=Pattern(precision=Precision(grid=1.0,snapPoints=false,allowTurns=true))
        val points=mutableListOf(Pt(0.0,0.0))
        listOf(Pt(3.2,0.1),Pt(6.1,0.2),Pt(6.1,4.1)).forEach {
            appendGuidedVertex(points,penTurn(it,points.last(),p,0.2).point)
        }
        assertEquals(listOf(Pt(0.0,0.0),Pt(6.0,0.0),Pt(6.0,4.0)),points)
        assertEquals(10.0,Shape(kind=Kind.POLYLINE,layer=Layer.CUT,points=points).length(),1e-8)
    }

    @Test fun smoothingAndVisibleGridDoNotChangeStoredScale() {
        val a=Pt(0.0,0.0); val b=Pt(10.0,5.0)
        assertEquals(b,smoothPen(a,b,0))
        assertTrue(smoothPen(a,b,75).distance(a)<b.distance(a))
        assertEquals(0.1,visibleGridSpacing(0.1,150.0,8.0),1e-9)
        assertEquals(5.0,visibleGridSpacing(1.0,2.0,8.0),1e-9)
        assertEquals(Pt(1.0,2.0),gridSnap(Pt(1.1,2.1),1.0))
    }
    @Test fun directLineLengthKeepsStartAndAngleWithoutGridRounding() {
        val line=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(1.0,2.0),Pt(4.0,6.0)))
        val label=dimensionsOf(line).single()
        assertEquals(5.0,label.length,1e-10)
        assertEquals(Pt(2.5,4.0),label.anchor)
        val changed=resizeDimension(line,label.ref,12.345)
        assertEquals(line.id,changed.id)
        assertEquals(line.a,changed.a)
        assertEquals(line.layer,changed.layer)
        assertEquals(12.345,changed.length(),1e-9)
        assertEquals(0.6,(changed.b.x-changed.a.x)/changed.length(),1e-9)
        assertEquals(0.8,(changed.b.y-changed.a.y)/changed.length(),1e-9)
        assertSame(line,resizeDimension(line,label.ref,5.0))
    }

    @Test fun rectangleWidthAndHeightEditIndependently() {
        val r=Shape(kind=Kind.RECTANGLE,layer=Layer.CUT,points=listOf(Pt(10.0,20.0),Pt(0.0,0.0)))
        val labels=dimensionsOf(r)
        val wider=resizeDimension(r,labels.first { it.ref.kind==DimensionKind.WIDTH }.ref,13.25)
        assertEquals(Pt(0.0,0.0),wider.a)
        assertEquals(Pt(13.25,20.0),wider.b)
        val taller=resizeDimension(wider,labels.first { it.ref.kind==DimensionKind.HEIGHT }.ref,25.5)
        assertEquals(Pt(13.25,25.5),taller.b)
    }

    @Test fun directPolylineDimensionMovesSharedEndpointAndPreservesClosure() {
        val line=Shape(kind=Kind.POLYLINE,layer=Layer.FOLD,
            points=listOf(Pt(0.0,0.0),Pt(4.0,0.0),Pt(4.0,3.0),Pt(0.0,0.0)))
        val labels=dimensionsOf(line)
        val changed=resizeDimension(line,labels[0].ref,8.0)
        assertEquals(listOf(Pt(0.0,0.0),Pt(8.0,0.0),Pt(4.0,3.0),Pt(0.0,0.0)),changed.points)
        val closed=resizeDimension(line,labels[2].ref,10.0)
        assertEquals(closed.a,closed.b)
        assertEquals(10.0,closed.points[2].distance(closed.b),1e-10)
    }

    @Test fun measurementToolUsesEditableLengthAndInvalidDimensionsFail() {
        val line=Shape(kind=Kind.MEASURE,layer=Layer.GUIDES,points=listOf(Pt(3.0,0.0),Pt(0.0,0.0)))
        val ref=dimensionsOf(line).single().ref
        assertEquals(Pt(-2.0,0.0),resizeDimension(line,ref,5.0).b)
        listOf(0.0,-4.0,Double.NaN,Double.POSITIVE_INFINITY,1e7).forEach {
            assertTrue(runCatching { resizeDimension(line,ref,it) }.isFailure)
        }
        assertTrue(runCatching { resizeDimension(line,ref.copy(shapeId="missing"),2.0) }.isFailure)
        val zero=line.copy(points=listOf(line.a,line.a))
        assertTrue(runCatching { resizeDimension(zero,ref,4.0) }.isFailure)
    }
    @Test fun connectedStraightEdgesCombineOnlyAcrossTouchingCollinearSegments() {
        fun line(a: Pt,b: Pt,layer: Layer=Layer.CUT)=Shape(kind=Kind.LINE,layer=layer,points=listOf(a,b))
        val shapes=listOf(
            line(Pt(0.0,0.0),Pt(40.0,0.0)),
            line(Pt(100.0,0.0),Pt(40.0,0.0)),
            line(Pt(100.0,0.0),Pt(100.0,20.0)), // corner
            line(Pt(100.1,0.0),Pt(150.0,0.0)), // actual gap
            line(Pt(0.0,2.0),Pt(40.0,2.0)) // parallel but not collinear
        )
        val total=connectedSpans(Pattern(objects=shapes)).single()
        assertEquals(Pt(0.0,0.0),total.a)
        assertEquals(Pt(100.0,0.0),total.b)
        assertEquals(100.0,total.length,1e-8)
    }

    @Test fun connectedOverlapCountsOnlyUniqueLengthAndExcludesMeasurements() {
        fun line(a: Double,b: Double,layer: Layer=Layer.CUT)=Shape(kind=Kind.LINE,layer=layer,points=listOf(Pt(a,0.0),Pt(b,0.0)))
        val p=Pattern(objects=listOf(line(0.0,60.0),line(40.0,100.0,Layer.FOLD),line(20.0,50.0),
            Shape(kind=Kind.MEASURE,layer=Layer.GUIDES,points=listOf(Pt(100.0,0.0),Pt(200.0,0.0)))))
        assertEquals(100.0,connectedSpans(p).single().length,1e-8)
        val hidden=p.copy(layers=p.layers+(Layer.FOLD to LayerState(visible=false)))
        assertTrue(connectedSpans(hidden).isEmpty())
    }

    @Test fun adjacentRectanglesHaveCombinedTopAndBottomEdgeMeasurements() {
        fun rectangle(a: Double,b: Double)=Shape(kind=Kind.RECTANGLE,layer=Layer.CUT,points=listOf(Pt(a,0.0),Pt(b,80.0)))
        val spans=connectedSpans(Pattern(objects=listOf(rectangle(0.0,40.0),rectangle(40.0,100.0))))
        assertEquals(2,spans.size)
        assertTrue(spans.all { kotlin.math.abs(it.length-100.0)<1e-8 && it.a.y==it.b.y })
        assertEquals(setOf(0.0,80.0),spans.map { it.a.y }.toSet())
    }

    @Test fun diagonalPolylineAndReversedLineCombine() {
        val poly=Shape(kind=Kind.POLYLINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(3.0,-4.0),Pt(6.0,-8.0)))
        val line=Shape(kind=Kind.LINE,layer=Layer.FOLD,points=listOf(Pt(9.0,-12.0),Pt(6.0,-8.0)))
        assertEquals(15.0,connectedSpans(Pattern(objects=listOf(poly,line))).single().length,1e-8)
    }

    @Test fun groupOperationsPreserveCoordinatesLayersAndDuplicateIndependently() {
        val a=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(0.0,0.0),Pt(3.0,0.0)))
        val b=Shape(kind=Kind.RECTANGLE,layer=Layer.STITCH,points=listOf(Pt(3.0,0.0),Pt(5.0,5.0)))
        val c=Shape(kind=Kind.LINE,layer=Layer.FOLD,points=listOf(Pt(9.0,0.0),Pt(10.0,0.0)))
        val ids=setOf(a.id,b.id)
        val grouped=groupedShapes(listOf(a,b,c),ids,"group")
        assertEquals(ids,Pattern(objects=grouped).groupSelection(a.id))
        assertEquals(setOf(c.id),Pattern(objects=grouped).groupSelection(c.id))
        assertEquals(a.points,grouped[0].points)
        assertEquals(b.layer,grouped[1].layer)
        val copies=duplicateShapes(grouped.take(2),Pt(2.0,2.0))
        assertNotEquals("group",copies[0].groupId)
        assertNotNull(copies[0].groupId)
        assertEquals(copies[0].groupId,copies[1].groupId)
        assertTrue(copies.none { it.id in ids })
        assertEquals(Pt(2.0,2.0),copies[0].a)
        assertEquals(listOf(a,b,c),groupedShapes(grouped,ids,null))
    }

    @Test fun movingGroupCanExcludeEveryMemberFromObjectSnap() {
        val a=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(1.0,0.0),Pt(2.0,0.0)),groupId="g")
        val b=Shape(kind=Kind.LINE,layer=Layer.CUT,points=listOf(Pt(3.0,0.0),Pt(4.0,0.0)),groupId="g")
        val p=Pattern(objects=listOf(a,b),precision=Precision(snapGrid=false))
        val target=Pt(3.05,0.0)
        assertEquals(b.a,snapPoint(target,p,0.2).point)
        assertEquals(target,snapPoint(target,p,0.2,excludeIds=setOf(a.id,b.id)).point)
    }
}
