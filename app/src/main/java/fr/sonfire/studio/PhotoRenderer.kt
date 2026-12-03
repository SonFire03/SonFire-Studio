package fr.sonfire.studio

import android.graphics.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

internal class PhotoRenderer(private val store: ProjectStore) {
    suspend fun render(project: Project, maxSize: Int = 1024): Bitmap {
        val cw=project.width.toFloat(); val ch=project.height.toFloat(); val crop=project.crop
        val (width,height)=Project.fit((cw*crop.width).roundToInt().coerceAtLeast(1),(ch*crop.height).roundToInt().coerceAtLeast(1),maxSize)
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(bitmap)
            canvas.scale(width/(cw*crop.width),height/(ch*crop.height))
            canvas.translate(-cw*crop.left,-ch*crop.top)
            for (layer in project.layers.filter { it.visible && it.opacity > 0 }) {
                currentCoroutineContext().ensureActive()
                val checkpoint=canvas.save()
                try {
                    canvas.translate(layer.x*cw,layer.y*ch);canvas.rotate(layer.angle);canvas.scale(layer.scale,layer.scale)
                    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha=(layer.opacity*255).roundToInt()
                        xfermode=PorterDuffXfermode(when(layer.mix) { Mix.NORMAL->PorterDuff.Mode.SRC_OVER; Mix.MULTIPLY->PorterDuff.Mode.MULTIPLY; Mix.SCREEN->PorterDuff.Mode.SCREEN })
                    }
                    if (layer.kind==LayerKind.IMAGE) {
                        val source=ImageDecoder.createSource(store.asset(project,requireNotNull(layer.asset)))
                        val image=ImageDecoder.decodeBitmap(source) { decoder,info,_ ->
                            val (w,h)=Project.fit(info.size.width,info.size.height,2048.coerceAtMost((maxSize*layer.scale).roundToInt().coerceAtLeast(512)))
                            decoder.setTargetSize(w,h);decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                        try {
                            val adjusted=if(layer.localAdjustments.isNotEmpty()) adjustImage(image,layer) else null
                            paint.colorFilter=if(adjusted==null) tone(layer.exposure,layer.contrast,layer.saturation) else null
                            try {
                                val input=adjusted ?: image
                                val ratio=input.height.toFloat()/input.width
                                val masked=if(layer.maskEnabled && (layer.mask.isNotEmpty() || layer.selectionMask!=null)) maskImage(input,layer.mask,layer.selectionMask) else null
                                try { canvas.drawBitmap(masked ?: input,null,RectF(-cw/2,-cw*ratio/2,cw/2,cw*ratio/2),paint) }
                                finally { masked?.recycle() }
                            } finally {adjusted?.recycle()}
                        } finally { image.recycle() }
                    } else if(layer.kind==LayerKind.PAINT) {
                        // Erasing is isolated to this paint layer, never the images underneath.
                        val isolated=canvas.saveLayer(null,paint)
                        try { layer.strokes.forEach { stroke ->
                            currentCoroutineContext().ensureActive();drawStroke(canvas,stroke,cw)
                        } } finally {canvas.restoreToCount(isolated)}
                    } else {
                        paint.color=layer.color;paint.alpha=(layer.opacity*255).roundToInt();paint.textSize=layer.textSize*cw
                        paint.typeface=Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD);paint.textAlign=Paint.Align.CENTER
                        val lines=layer.text.split('\n');val step=paint.fontSpacing;val first=-(lines.size-1)*step/2-(paint.ascent()+paint.descent())/2
                        lines.forEachIndexed { index,line -> canvas.drawText(line,0f,first+index*step,paint) }
                    }
                } finally { canvas.restoreToCount(checkpoint) }
            }
            currentCoroutineContext().ensureActive()
            return bitmap
        } catch (failure: Throwable) { bitmap.recycle();throw failure }
    }
    private fun tone(exposure: Float,contrast: Float,saturation: Float): ColorMatrixColorFilter {
        val sat=ColorMatrix().apply {setSaturation(saturation)}
        val shift=128f*(1-contrast)+exposure*128f;val c=contrast
        val matrix=ColorMatrix(floatArrayOf(c,0f,0f,0f,shift,0f,c,0f,0f,shift,0f,0f,c,0f,shift,0f,0f,0f,1f,0f))
        matrix.postConcat(sat);return ColorMatrixColorFilter(matrix)
    }
    private suspend fun adjustImage(image: Bitmap,layer: Layer): Bitmap {
        val result=Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(result)
            canvas.drawBitmap(image,0f,0f,Paint().apply {colorFilter=tone(layer.exposure,layer.contrast,layer.saturation)})
            for(a in layer.localAdjustments) {
                currentCoroutineContext().ensureActive()
                val previous=requireNotNull(result.copy(Bitmap.Config.ARGB_8888,false))
                try {
                    val count=canvas.save();canvas.translate(image.width/2f,image.height/2f)
                    canvas.clipPath(selectionPath(a.region,image.width.toFloat()));canvas.translate(-image.width/2f,-image.height/2f)
                    canvas.drawBitmap(previous,0f,0f,Paint().apply {colorFilter=tone(a.exposure,a.contrast,a.saturation);xfermode=PorterDuffXfermode(PorterDuff.Mode.SRC)})
                    canvas.restoreToCount(count)
                } finally {previous.recycle()}
            }
            return result
        } catch(failure: Throwable) {result.recycle();throw failure}
    }
    private suspend fun maskImage(image: Bitmap,strokes: List<BrushStroke>,region: PolygonSelection?): Bitmap {
        val mask=Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
        var result: Bitmap?=null
        try {
            val canvas=Canvas(mask)
            if(region==null) canvas.drawColor(Color.WHITE)
            canvas.translate(image.width/2f,image.height/2f)
            if(region!=null) canvas.drawPath(selectionPath(region,image.width.toFloat()),Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE})
            strokes.forEach { stroke -> currentCoroutineContext().ensureActive();drawStroke(canvas,stroke.copy(color=Color.WHITE),image.width.toFloat()) }
            result=requireNotNull(image.copy(Bitmap.Config.ARGB_8888,true))
            Canvas(result).drawBitmap(mask,0f,0f,Paint().apply {xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)})
            return result
        } catch(failure: Throwable) {result?.recycle();throw failure}
        finally {mask.recycle()}
    }
    private fun drawStroke(canvas: Canvas,stroke: BrushStroke,unit: Float) {
        val checkpoint=canvas.save()
        try {
        stroke.clip?.let {canvas.clipPath(selectionPath(it,unit))}
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=stroke.color;alpha=(stroke.opacity*255).roundToInt()
            strokeWidth=stroke.width*unit;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE
            if(stroke.erase) xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
        val first=stroke.points.first()
        if(stroke.points.size==1) {paint.style=Paint.Style.FILL;canvas.drawCircle(first.x*unit,first.y*unit,stroke.width*unit/2,paint)}
        else {
            val path=Path().apply {moveTo(first.x*unit,first.y*unit);stroke.points.drop(1).forEach {lineTo(it.x*unit,it.y*unit)}}
            canvas.drawPath(path,paint)
        }
        } finally {canvas.restoreToCount(checkpoint)}
    }
    private fun selectionPath(selection: PolygonSelection,unit: Float)=Path().apply {
        val first=selection.points.first();moveTo(first.x*unit,first.y*unit)
        selection.points.drop(1).forEach {lineTo(it.x*unit,it.y*unit)};close()
        fillType=if(selection.inverted) Path.FillType.INVERSE_EVEN_ODD else Path.FillType.EVEN_ODD
    }
}

