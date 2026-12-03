package fr.sonfire.studio

import kotlin.math.cos
import kotlin.math.sin

data class BrushPoint(val x: Float,val y: Float)
data class BrushStroke(val points: List<BrushPoint>,val width: Float,val color: Int = -1,val opacity: Float = 1f,val erase: Boolean = false,val clip: PolygonSelection? = null) {
    val pointCount get()=points.size+(clip?.points?.size ?: 0)
    fun valid() = (clip?.valid()!=false) && points.size in 1..512 && points.all { it.x.isFinite() && it.y.isFinite() && it.x in -64f..64f && it.y in -64f..64f } &&
        width.isFinite() && width in .00001f..8f && opacity.isFinite() && opacity in 0f..1f
}
/** Layer-local units are fractions of the canvas width; origin is the layer centre. */
object BrushGeometry {
    fun local(project: Project,layer: Layer,u: Float,v: Float): BrushPoint {
        val px=project.crop.left+u*project.crop.width
        val py=project.crop.top+v*project.crop.height
        return document(project,layer,px,py)
    }
    fun document(project: Project,layer: Layer,px: Float,py: Float): BrushPoint {
        val dx=px-layer.x;val dy=(py-layer.y)*project.height/project.width
        val angle=Math.toRadians(layer.angle.toDouble());val c=cos(angle).toFloat();val s=sin(angle).toFloat()
        return BrushPoint((dx*c+dy*s)/layer.scale,(-dx*s+dy*c)/layer.scale)
    }
    fun width(project: Project,layer: Layer,pixels: Float)=pixels/project.width/layer.scale
}
/** Long gestures are decimated, preserving endpoints instead of silently dropping their tail. */
class StrokeSamples(private val max: Int=512) {
    init {require(max in 3..512)}
    private var values=emptyList<BrushPoint>()
    val points get()=values
    fun add(point: BrushPoint) {
        if(!point.x.isFinite() || !point.y.isFinite()) return
        if(values.lastOrNull()==point) return
        values=if(values.size>=max) values.filterIndexed { index,_ -> index%2==0 }+point else values+point
    }
}
