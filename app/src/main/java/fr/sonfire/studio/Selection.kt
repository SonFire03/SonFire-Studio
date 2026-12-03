package fr.sonfire.studio

/** Document selections use [0,1] coordinates; stroke clips and masks use layer-local units. */
data class PolygonSelection(val points: List<BrushPoint>,val inverted: Boolean=false) {
    fun valid(): Boolean = points.size in 3..128 && points.all {it.x.isFinite() && it.y.isFinite() && it.x in -64f..64f && it.y in -64f..64f} &&
        points.maxOf {it.x}-points.minOf {it.x}>.000001f && points.maxOf {it.y}-points.minOf {it.y}>.000001f &&
        points.drop(1).zipWithNext().any {(a,b)-> val o=points.first();kotlin.math.abs((a.x-o.x)*(b.y-o.y)-(a.y-o.y)*(b.x-o.x))>1e-9f}
    fun documentValid() = valid() && points.all {it.x in 0f..1f && it.y in 0f..1f}
    fun local(project: Project,layer: Layer) = copy(points=points.map {BrushGeometry.document(project,layer,it.x,it.y)})
    companion object {
        fun rectangle(a: BrushPoint,b: BrushPoint)=PolygonSelection(listOf(
            BrushPoint(minOf(a.x,b.x),minOf(a.y,b.y)),BrushPoint(maxOf(a.x,b.x),minOf(a.y,b.y)),
            BrushPoint(maxOf(a.x,b.x),maxOf(a.y,b.y)),BrushPoint(minOf(a.x,b.x),maxOf(a.y,b.y))))
    }
}
