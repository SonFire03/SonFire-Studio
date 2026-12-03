package fr.sonfire.studio

import kotlin.math.max

/** View-only state: offsets are fractions of the viewport, never document coordinates. */
data class Viewport(val zoom: Float=1f,val x: Float=0f,val y: Float=0f) {
    init {require(zoom.isFinite() && zoom in 1f..8f && x.isFinite() && y.isFinite())}
    fun zoomTo(value: Float): Viewport {
        require(value.isFinite())
        val next=value.coerceIn(1f,8f);val ratio=next/zoom
        return copy(zoom=next,x=x*ratio,y=y*ratio)
    }
    fun gesture(cx: Float,cy: Float,dx: Float,dy: Float,factor: Float): Viewport {
        if(!listOf(cx,cy,dx,dy,factor).all {it.isFinite()} || factor<=0f) return this
        val next=(zoom*factor).coerceIn(1f,8f);val ratio=next/zoom
        return Viewport(next,(x-(cx-.5f))*ratio+(cx-.5f)+dx,(y-(cy-.5f))*ratio+(cy-.5f)+dy)
    }
    fun clamp(contentWidth: Float,contentHeight: Float,width: Float,height: Float): Viewport {
        if(width<=0f || height<=0f) return Viewport(zoom)
        val maxX=max(0f,(contentWidth*zoom-width)/2/width)
        val maxY=max(0f,(contentHeight*zoom-height)/2/height)
        return copy(x=x.coerceIn(-maxX,maxX),y=y.coerceIn(-maxY,maxY))
    }
}
