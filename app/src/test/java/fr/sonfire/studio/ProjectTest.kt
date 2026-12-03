package fr.sonfire.studio

import org.junit.Assert.*
import org.junit.Test

class ProjectTest {
    private fun layer()=Layer(kind=LayerKind.TEXT,label="Texte",text="Fixture")
    private fun project()=Project(name="Fixture",width=800,height=600,layers=listOf(layer()))
    @Test fun importDimensionsAreBoundedWithoutUpscaling() {
        assertEquals(2048 to 1536,Project.fit(8000,6000))
        assertEquals(100 to 300,Project.fit(100,300))
        assertEquals(1 to 2048,Project.fit(1,50000))
        assertThrows(IllegalArgumentException::class.java) {Project.fit(0,10)}
    }
    @Test fun cropKeepsCoordinatesWithinCanvas() {
        val landscape=Crop.aspect(800,600,1f)
        assertEquals(.125f,landscape.left,.0001f);assertEquals(.875f,landscape.right,.0001f)
        val portrait=Crop.aspect(600,800,1f)
        assertEquals(.125f,portrait.top,.0001f)
        assertEquals(Crop(),Crop.aspect(800,600,4f/3f))
        assertThrows(IllegalArgumentException::class.java) {Crop(right=0f)}
        assertThrows(IllegalArgumentException::class.java) {Crop.aspect(800,600,Float.NaN)}
    }
    @Test fun editsNeverMutateTheOriginalDocument() {
        val before=project();val after=before.edit(before.layers[0].id) {it.copy(opacity=.2f)}
        assertEquals(1f,before.layers[0].opacity,0f);assertEquals(.2f,after.layers[0].opacity,0f)
    }
    @Test fun stackingAndDuplicationPreserveAssetsAndUniqueIds() {
        val first=layer();val second=layer();val p=project().copy(layers=listOf(first,second))
        assertEquals(listOf(second,first),p.reorder(first.id,1).layers)
        assertEquals(p,p.reorder(first.id,-1))
        val duplicate=p.duplicate(first.id)
        assertEquals(3,duplicate.layers.size);assertNotEquals(first.id,duplicate.layers[1].id)
        assertEquals(first.text,duplicate.layers[1].text)
    }
    @Test fun historySupportsBranchingAndBoundedRetention() {
        val history=History(2);val a=project();val b=a.copy(name="B");val c=a.copy(name="C");val d=a.copy(name="D")
        history.record(a,b);history.record(b,c);history.record(c,d)
        assertEquals(c,history.undo(d));assertEquals(b,history.undo(c));assertFalse(history.canUndo)
        assertEquals(c,history.redo(b));history.record(c,a);assertFalse(history.canRedo)
        assertEquals(c,history.undo(a))
    }
    @Test fun cancelledOrNoopChangesDoNotPolluteHistory() {
        val history=History();val p=project();history.record(p,p)
        assertFalse(history.canUndo);history.record(p,p.copy(name="Edited"));history.clear()
        assertFalse(history.canUndo);assertFalse(history.canRedo)
    }
    @Test fun malformedDocumentsAndPathsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {project().copy(width=8000)}
        assertThrows(IllegalArgumentException::class.java) {project().copy(layers=List(13) {layer()})}
        assertThrows(IllegalArgumentException::class.java) {project().copy(layers=listOf(layer().copy(x=Float.NaN)))}
        assertFalse(Layer(kind=LayerKind.IMAGE,label="Bad",asset="../../photo.png").valid())
        val l=layer();assertThrows(IllegalArgumentException::class.java) {project().copy(layers=listOf(l,l))}
    }
}
