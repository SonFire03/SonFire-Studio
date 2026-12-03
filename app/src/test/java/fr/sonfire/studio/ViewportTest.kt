package fr.sonfire.studio

import org.junit.Assert.*
import org.junit.Test

class ViewportTest {
    @Test fun zoomIsBoundedAndNeverChangesDocumentCoordinates() {
        assertEquals(8f,Viewport().zoomTo(99f).zoom,0f)
        assertEquals(1f,Viewport(8f).zoomTo(.1f).zoom,0f)
        assertEquals(Viewport(2f),Viewport().gesture(.5f,.5f,0f,0f,2f))
    }
    @Test fun zoomKeepsTheFocalPointAtTheSameScreenPosition() {
        val after=Viewport().gesture(.75f,.25f,0f,0f,2f)
        assertEquals(-.25f,after.x,.0001f);assertEquals(.25f,after.y,.0001f)
        assertEquals(.25f,.25f*after.zoom+after.x,.0001f)
    }
    @Test fun panIsLimitedToTheActualZoomedContent() {
        val clamped=Viewport(2f,9f,-9f).clamp(100f,50f,100f,100f)
        assertEquals(.5f,clamped.x,0f);assertEquals(0f,clamped.y,0f)
        assertEquals(Viewport(),Viewport(1f,2f,2f).clamp(100f,100f,100f,100f))
    }
    @Test fun invalidGestureDoesNotCorruptTheView() {
        val view=Viewport(2f)
        assertEquals(view,view.gesture(.5f,.5f,Float.NaN,0f,2f))
        assertEquals(view,view.gesture(.5f,.5f,0f,0f,0f))
        assertThrows(IllegalArgumentException::class.java) {Viewport(Float.NaN)}
        assertThrows(IllegalArgumentException::class.java) {view.zoomTo(Float.POSITIVE_INFINITY)}
    }
}
