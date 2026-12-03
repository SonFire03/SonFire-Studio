package fr.sonfire.studio
import org.junit.Test
import org.junit.Assert.*
class LocalAdjustmentTest {
    private val region=PolygonSelection.rectangle(BrushPoint(-.5f,-.5f),BrushPoint(0f,.5f))
    private val image=Layer(kind=LayerKind.IMAGE,label="Fixture",asset="00000000-0000-0000-0000-000000000000.png")
    @Test fun invalidCorrectionsAndNonImagesAreRejected() {
        assertFalse(LocalAdjustment(region,exposure=Float.NaN).valid())
        assertFalse(LocalAdjustment(region,contrast=3f).valid())
        assertFalse(Layer(kind=LayerKind.TEXT,label="Fixture",localAdjustments=listOf(LocalAdjustment(region))).valid())
        assertFalse(image.copy(localAdjustments=List(33) {LocalAdjustment(region)}).valid())
    }
    @Test fun correctionIsImmutableUndoableAndDuplicated() {
        val p=Project(name="Fixture",width=160,height=120,layers=listOf(image))
        val after=p.edit(image.id) {it.copy(localAdjustments=listOf(LocalAdjustment(region,exposure=.5f)))}
        val h=History();h.record(p,after)
        assertEquals(p,h.undo(after));assertEquals(after,h.redo(p))
        assertEquals(after.layers[0].localAdjustments,after.duplicate(image.id).layers[1].localAdjustments)
        assertEquals(p,after.original())
    }
    @Test fun comparisonPreservesCropAndRemovesEdits() {
        val p=Project(name="Fixture",width=160,height=120,crop=Crop(.1f,.1f,.9f,.9f),layers=listOf(image.copy(opacity=.5f,scale=2f,maskEnabled=false,exposure=.6f),Layer(kind=LayerKind.TEXT,label="Text",text="Fixture")))
        assertEquals(p.crop,p.original().crop);assertEquals(listOf(image),p.original().layers)
    }
}
