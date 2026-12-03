package fr.sonfire.studio

import java.util.UUID
import kotlin.math.min

enum class LayerKind { IMAGE, TEXT, PAINT }
enum class Mix { NORMAL, MULTIPLY, SCREEN }
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width get() = right - left
    val height get() = bottom - top
    init { require(listOf(left, top, right, bottom).all { it.isFinite() && it in 0f..1f } && width > .01f && height > .01f) }
    companion object {
        fun aspect(width: Int, height: Int, ratio: Float): Crop {
            require(width > 0 && height > 0 && ratio.isFinite() && ratio > 0)
            val current = width.toFloat() / height
            return if (current > ratio) { val w = ratio / current; Crop((1-w)/2, 0f, (1+w)/2, 1f) }
                else { val h = current / ratio; Crop(0f, (1-h)/2, 1f, (1+h)/2) }
        }
    }
}
data class LocalAdjustment(val region: PolygonSelection, val exposure: Float=0f, val contrast: Float=1f, val saturation: Float=1f) {
    fun valid() = region.valid() && exposure.isFinite() && contrast.isFinite() && saturation.isFinite() && exposure in -1f..1f && contrast in 0f..2f && saturation in 0f..2f
}
data class Layer(
    val id: String = UUID.randomUUID().toString(), val kind: LayerKind, val label: String,
    val asset: String? = null, val text: String = "", val color: Int = -1,
    val x: Float = .5f, val y: Float = .5f, val scale: Float = 1f, val angle: Float = 0f,
    val opacity: Float = 1f, val visible: Boolean = true, val mix: Mix = Mix.NORMAL,
    val exposure: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
    val strokes: List<BrushStroke> = emptyList(), val mask: List<BrushStroke> = emptyList(), val maskEnabled: Boolean = true,val selectionMask: PolygonSelection? = null,
    val localAdjustments: List<LocalAdjustment> = emptyList(), val textSize: Float = .085f
) {
    fun valid(): Boolean = localAdjustments.size<=32 && localAdjustments.all { it.valid() } && (kind==LayerKind.IMAGE || localAdjustments.isEmpty()) && (selectionMask?.valid()!=false) && (kind==LayerKind.IMAGE || selectionMask==null) && strokes.size <= 200 && mask.size <= 200 && strokes.all { it.valid() } && mask.all { it.valid() } &&
        (kind == LayerKind.PAINT || strokes.isEmpty()) && (kind == LayerKind.IMAGE || mask.isEmpty()) &&
        id.matches(Regex("[a-f0-9-]{36}")) && label.length <= 120 && text.length <= 2000 &&
        (kind != LayerKind.IMAGE || asset?.matches(Regex("[a-f0-9-]{36}\\.png")) == true) &&
        listOf(x,y,scale,angle,opacity,exposure,contrast,saturation,textSize).all { it.isFinite() } &&
        x in -1f..2f && y in -1f..2f && scale in .05f..4f && angle in -180f..180f && opacity in 0f..1f &&
        exposure in -1f..1f && contrast in 0f..2f && saturation in 0f..2f && textSize in .02f..0.4f
}
data class Project(val id: String = UUID.randomUUID().toString(), val name: String, val width: Int, val height: Int,
    val layers: List<Layer> = emptyList(), val crop: Crop = Crop(),val selection: PolygonSelection? = null) {
    init { require(id.matches(Regex("[a-f0-9-]{36}")) && name.length in 1..80 && width in 1..2048 && height in 1..2048 && layers.size <= 12 && (selection?.points?.size ?: 0)+layers.sumOf { l -> (l.strokes + l.mask).sumOf { it.pointCount }+(l.selectionMask?.points?.size ?: 0)+l.localAdjustments.sumOf {it.region.points.size} } <= 20_000 && (selection?.documentValid()!=false) && layers.all { it.valid() } && layers.map { it.id }.distinct().size == layers.size) }
    fun original(): Project = copy(layers=layers.firstOrNull {it.kind==LayerKind.IMAGE}?.let {listOf(Layer(id=it.id,kind=LayerKind.IMAGE,label=it.label,asset=it.asset))} ?: emptyList(),selection=null)
    fun edit(id: String, change: (Layer) -> Layer) = copy(layers = layers.map { if (it.id == id) change(it) else it })
    fun reorder(id: String, delta: Int): Project {
        val from = layers.indexOfFirst { it.id == id }; val to = from + delta
        if (from < 0 || to !in layers.indices) return this
        val result = layers.toMutableList(); val layer = result.removeAt(from); result.add(to,layer)
        return copy(layers = result)
    }
    fun duplicate(id: String): Project {
        val index = layers.indexOfFirst { it.id == id }
        if (index < 0 || layers.size >= 12) return this
        val points=(selection?.points?.size ?: 0)+layers.sumOf { l -> (l.strokes+l.mask).sumOf {it.pointCount}+(l.selectionMask?.points?.size ?: 0)+l.localAdjustments.sumOf {it.region.points.size} }
        if(points+(layers[index].strokes+layers[index].mask).sumOf {it.pointCount}+(layers[index].selectionMask?.points?.size ?: 0)+layers[index].localAdjustments.sumOf {it.region.points.size}>20_000) return this
        val result = layers.toMutableList(); result.add(index + 1, layers[index].copy(id = UUID.randomUUID().toString()))
        return copy(layers = result)
    }
    companion object {
        fun fit(width: Int, height: Int, max: Int = 2048): Pair<Int,Int> {
            require(width > 0 && height > 0 && max > 0)
            val ratio = min(1.0, max.toDouble() / maxOf(width,height))
            return maxOf(1,(width*ratio).toInt()) to maxOf(1,(height*ratio).toInt())
        }
    }
}
class History(private val limit: Int = 30) {
    private val past = ArrayDeque<Project>()
    private val future = ArrayDeque<Project>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    fun record(before: Project, after: Project) {
        if (before == after) return
        past.addLast(before); while (past.size > limit) past.removeFirst(); future.clear()
    }
    fun undo(current: Project): Project { if (!canUndo) return current; future.addLast(current); return past.removeLast() }
    fun redo(current: Project): Project { if (!canRedo) return current; past.addLast(current); return future.removeLast() }
    fun clear() { past.clear(); future.clear() }
}
