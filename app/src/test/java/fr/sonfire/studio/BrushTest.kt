package fr.sonfire.studio

import org.junit.Assert.*
import org.junit.Test

class BrushTest {
    private fun layer()=Layer(kind=LayerKind.PAINT,label="Paint")
    private fun project(layer: Layer)=Project(name="Fixture",width=800,height=600,layers=listOf(layer))
    @Test fun coordinatesAccountForCropTranslationRotationAndScale() {
        val layer=layer().copy(scale=2f,angle=90f)
        val p=project(layer).copy(crop=Crop.aspect(800,600,1f))
        val point=BrushGeometry.local(p,layer,1f,.5f)
        assertEquals(0f,point.x,.0001f);assertEquals(-.1875f,point.y,.0001f)
        assertEquals(.005f,BrushGeometry.width(p,layer,8f),.0001f)
    }
    @Test fun touchAtLayerCentreRemainsCentredAtAnyAspectRatio() {
        val layer=layer().copy(x=.7f,y=.2f,angle=-130f,scale=.3f)
        val point=BrushGeometry.local(project(layer),layer,.7f,.2f)
        assertEquals(0f,point.x,.0001f);assertEquals(0f,point.y,.0001f)
    }
    @Test fun longGesturesRemainBoundedAndKeepTheirEndpoints() {
        val samples=StrokeSamples()
        for(index in 0..9999) samples.add(BrushPoint(index/10000f,0f))
        assertTrue(samples.points.size<=512)
        assertEquals(BrushPoint(0f,0f),samples.points.first())
        assertEquals(BrushPoint(.9999f,0f),samples.points.last())
    }
    @Test fun strokeValidationRejectsBadSizesAndNumbers() {
        val stroke=BrushStroke(listOf(BrushPoint(0f,0f)),.02f)
        assertTrue(stroke.valid());assertFalse(stroke.copy(points=emptyList()).valid())
        assertFalse(stroke.copy(width=Float.NaN).valid());assertFalse(stroke.copy(opacity=1.1f).valid())
        assertFalse(stroke.copy(points=listOf(BrushPoint(Float.POSITIVE_INFINITY,0f))).valid())
        assertFalse(stroke.copy(points=List(513) {BrushPoint(0f,0f)}).valid())
    }
    @Test fun eraserAndMaskEditsRemainUndoableAndIndependent() {
        val base=layer();val before=project(base)
        val stroke=BrushStroke(listOf(BrushPoint(0f,0f)),.1f,erase=true)
        val after=before.edit(base.id) {it.copy(strokes=it.strokes+stroke)}
        val history=History();history.record(before,after)
        assertTrue(before.layers.first().strokes.isEmpty())
        assertEquals(before,history.undo(after));assertEquals(after,history.redo(before))
        val duplicated=after.duplicate(base.id)
        val edited=duplicated.edit(duplicated.layers.last().id) {it.copy(strokes=emptyList())}
        assertEquals(1,edited.layers.first().strokes.size)
    }
    @Test fun strokesCannotBeAttachedToAnIncompatibleLayer() {
        val stroke=BrushStroke(listOf(BrushPoint(0f,0f)),.1f)
        assertThrows(IllegalArgumentException::class.java) {project(layer().copy(mask=listOf(stroke)))}
        assertThrows(IllegalArgumentException::class.java) {project(Layer(kind=LayerKind.TEXT,label="Text",strokes=listOf(stroke)))}
        val many=layer().copy(strokes=List(25) {stroke.copy(points=List(512) {BrushPoint(0f,0f)})})
        val bounded=project(many);assertEquals(bounded,bounded.duplicate(many.id))
        val huge=layer().copy(strokes=List(40) {stroke.copy(points=List(512) {BrushPoint(0f,0f)})})
        assertThrows(IllegalArgumentException::class.java) {project(huge)}
    }
}
