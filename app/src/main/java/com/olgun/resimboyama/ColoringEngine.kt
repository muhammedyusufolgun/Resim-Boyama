package com.olgun.resimboyama

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin, deterministic outline extraction. Alpha is composited against white.
 * A separable Gaussian, Sobel gradients, non-maximum suppression and hysteresis
 * suppress noise while preserving connected boundaries for a printable page.
 */
object ColoringEngine {
    fun outline(pixels: IntArray, width: Int, height: Int): IntArray {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
        val size = pixels.size
        val white = -1
        val black = 0xff000000.toInt()
        if (width < 3 || height < 3) return IntArray(size) { white }

        val gray = ByteArray(size)
        for (i in 0 until size) {
            val p = pixels[i]
            val a = p ushr 24
            val luma = (77 * ((p ushr 16) and 255) + 150 * ((p ushr 8) and 255) + 29 * (p and 255) + 128) shr 8
            gray[i] = ((a * luma + (255 - a) * 255 + 127) / 255).toByte()
        }
        fun ByteArray.at(i: Int) = this[i].toInt() and 255
        val tmp = ByteArray(size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                tmp[row+x] = ((gray.at(row+max(0,x-2)) + 4*gray.at(row+max(0,x-1)) +
                    6*gray.at(row+x) + 4*gray.at(row+min(width-1,x+1)) +
                    gray.at(row+min(width-1,x+2)) + 8)/16).toByte()
            }
        }
        for (y in 0 until height) {
            val a = max(0,y-2)*width
            val b = max(0,y-1)*width
            val c = y*width
            val d = min(height-1,y+1)*width
            val e = min(height-1,y+2)*width
            for (x in 0 until width) {
                gray[c+x] = ((tmp.at(a+x)+4*tmp.at(b+x)+6*tmp.at(c+x)+4*tmp.at(d+x)+tmp.at(e+x)+8)/16).toByte()
            }
        }

        val mag = ShortArray(size)
        val dir = ByteArray(size)
        for (y in 1 until height-1) for (x in 1 until width-1) {
            val i = y*width+x
            val nw=gray.at(i-width-1); val n=gray.at(i-width); val ne=gray.at(i-width+1)
            val w=gray.at(i-1); val e=gray.at(i+1)
            val sw=gray.at(i+width-1); val s=gray.at(i+width); val se=gray.at(i+width+1)
            val gx=ne+2*e+se-nw-2*w-sw
            val gy=sw+2*s+se-nw-2*n-ne
            val ax=abs(gx); val ay=abs(gy)
            mag[i]=(ax+ay).toShort()
            dir[i]=when {
                ay*100 <= ax*41 -> 0
                ax*100 <= ay*41 -> 1
                (gx>=0)==(gy>=0) -> 2
                else -> 3
            }
        }
        val peaks = ShortArray(size)
        val hist = IntArray(2041)
        var count = 0
        for (y in 1 until height-1) for (x in 1 until width-1) {
            val i=y*width+x
            val v=mag[i].toInt()
            if (v < 22) continue
            val offset=when(dir[i].toInt()) { 0->1; 1->width; 2->width+1; else->width-1 }
            if (v >= mag[i-offset].toInt() && v > mag[i+offset].toInt()) {
                peaks[i]=v.toShort()
                hist[v]++
                count++
            }
        }
        if(count==0) return IntArray(size) { white }
        // Adaptive threshold with a floor preventing tiny sensor noise becoming lines.
        val target=(count*0.82).toInt().coerceAtLeast(1)
        var total=0
        var high=58
        for(v in 22 until hist.size) {
            total+=hist[v]
            if(total>=target) { high=v.coerceIn(58,180); break }
        }
        val low=max(24,(high*0.44).toInt())
        val marked=ByteArray(size)
        val queue=IntArray(count)
        var head=0; var tail=0
        for(i in peaks.indices) if(peaks[i].toInt()>=high) {
            marked[i]=1
            queue[tail++]=i
        }
        while(head<tail) {
            val i=queue[head++]
            val y=i/width; val x=i-y*width
            for(dy in -1..1) for(dx in -1..1) {
                if(dx==0 && dy==0) continue
                val xx=x+dx; val yy=y+dy
                if(xx<=0 || xx>=width-1 || yy<=0 || yy>=height-1) continue
                val j=yy*width+xx
                if(marked[j].toInt()==0 && peaks[j].toInt()>=low) {
                    marked[j]=1
                    queue[tail++]=j
                }
            }
        }
        val result=IntArray(size) { white }
        val thicken=max(width,height)>=650
        for(i in marked.indices) if(marked[i].toInt()!=0) {
            result[i]=black
            if(thicken) {
                val x=i%width; val y=i/width
                if(x>0) result[i-1]=black
                if(x<width-1) result[i+1]=black
                if(y>0) result[i-width]=black
                if(y<height-1) result[i+width]=black
            }
        }
        return result
    }
}
