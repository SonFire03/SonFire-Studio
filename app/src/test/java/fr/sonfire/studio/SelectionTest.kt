package fr.sonfire.studio

import org.junit.Assert.*
import org.junit.Test

class SelectionTest {
    @Test fun rectangleNormalizesDragDirection() {
        val region=PolygonSelection.rectangle(BrushPoint(.8f,.7f),BrushPoint(.2f,.1f))
        assertTrue(region.documentValid())
        assertEquals(BrushPoint(.2f,.1f),region.points.first())
        assertEquals(BrushPoint(.8f,.7f),region.points[2])
    }
    @Test fun zeroAreaAndInvalidCoordinatesAreRejected() {
        assertFalse(PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(0f,1f)).valid())
        assertFalse(PolygonSelection(listOf(BrushPoint(0f,0f),BrushPoint(.5f,.5f),BrushPoint(1f,1f))).valid())
        assertFalse(PolygonSelection(listOf(BrushPoint(0f,0f),BrushPoint(1f,0f))).valid())
        assertFalse(PolygonSelection(listOf(BrushPoint(Float.NaN,0f),BrushPoint(1f,0f),BrushPoint(1f,1f))).valid())
        assertFalse(PolygonSelection.rectangle(BrushPoint(-.1f,0f),BrushPoint(1f,1f)).documentValid())
    }
    @Test fun selectionMaskUsesTheInverseLayerTransform() {
        val layer=Layer(kind=LayerKind.IMAGE,label="Fixture",asset="00000000-0000-0000-0000-000000000000.png",angle=90f,scale=2f)
        val project=Project(name="Fixture",width=800,height=600,layers=listOf(layer))
        val local=PolygonSelection.rectangle(BrushPoint(.5f,.5f),BrushPoint(1f,1f)).local(project,layer)
        assertEquals(0f,local.points.first().x,.0001f);assertEquals(0f,local.points.first().y,.0001f)
        assertEquals(.1875f,local.points[2].x,.0001f);assertEquals(-.25f,local.points[2].y,.0001f)
        val cropped=project.copy(crop=Crop(.25f,.25f,.75f,.75f))
        val corner=BrushGeometry.local(cropped,layer,0f,0f)
        assertEquals(-.09375f,corner.x,.0001f);assertEquals(.125f,corner.y,.0001f)
    }
    @Test fun clipSnapshotDoesNotFollowLaterSelectionChanges() {
        val first=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f))
        val stroke=BrushStroke(listOf(BrushPoint(0f,0f)),.1f,clip=first)
        val inverse=first.copy(inverted=true)
        assertFalse(stroke.clip!!.inverted);assertTrue(inverse.inverted)
        assertEquals(5,stroke.pointCount)
    }
    @Test fun selectedDocumentStateIsUndoable() {
        val project=Project(name="Fixture",width=800,height=600)
        val selected=project.copy(selection=PolygonSelection.rectangle(BrushPoint(0f,0f),BrushPoint(.5f,1f)))
        val history=History();history.record(project,selected)
        assertEquals(project,history.undo(selected));assertEquals(selected,history.redo(project))
    }
    @Test fun nonImageLayersCannotCarrySelectionMasks() {
        val region=PolygonSelection.rectangle(BrushPoint(-.5f,-.5f),BrushPoint(.5f,.5f))
        assertFalse(Layer(kind=LayerKind.TEXT,label="Invalid",selectionMask=region).valid())
        val samples=StrokeSamples(128)
        for(i in 0..2000) samples.add(BrushPoint(i/2000f,0f))
        assertTrue(samples.points.size<=128);assertEquals(BrushPoint(1f,0f),samples.points.last())
    }
}
