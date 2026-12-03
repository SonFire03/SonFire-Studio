package fr.sonfire.studio
import org.junit.Test
import org.junit.Assert.*
class VideoTimingTest {
    @Test fun cutAndDissolveOffsetsAreDeterministic(){
        val p=VideoTiming.place(listOf(1000,1200,600),listOf(VideoTransition.CUT,VideoTransition.DISSOLVE,VideoTransition.CUT))
        assertEquals(listOf(0L,667L,1867L),p.map {it.startMs});assertEquals(2467L,p.last().startMs+p.last().durationMs)
    }
    @Test fun shortDissolveDoesNotConsumeWholeClip(){val p=VideoTiming.place(listOf(100,100),listOf(VideoTransition.CUT,VideoTransition.DISSOLVE));assertEquals(67L,p.last().startMs)}
    @Test fun speedAdjustsDuration(){assertEquals(500L,ClipStyle(speed=2f).duration(500,1500));assertEquals(4000L,ClipStyle(speed=.25f).duration(500,1500))}
    @Test fun splitRejectsEdges(){assertNull(VideoTiming.split(0,1000,0));assertNull(VideoTiming.split(0,1000,950));assertNotNull(VideoTiming.split(0,1000,500))}
    @Test fun invalidControlsRejected(){assertTrue(runCatching {ClipStyle(speed=0f)}.isFailure);assertTrue(runCatching {ClipStyle(cropLeft=.9f,cropRight=.91f)}.isFailure);assertTrue(runCatching {VideoCaption(text="x",endMs=0)}.isFailure);assertTrue(runCatching {VideoExportOptions(fps=0)}.isFailure)}
    @Test fun estimateIsExplicitBitrateCalculation(){assertEquals(7740000.0,VideoTiming.estimateBytes(10000,6_000_000),1.0)}
}
