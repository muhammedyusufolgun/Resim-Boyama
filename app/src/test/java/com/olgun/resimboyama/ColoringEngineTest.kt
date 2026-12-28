package com.olgun.resimboyama

import org.junit.Test
import org.junit.Assert.*

class ColoringEngineTest {
    private val black = 0xff000000.toInt()
    private val white = -1

    @Test fun uniformPhotoIsBlankWhitePage() {
        assertTrue(ColoringEngine.outline(IntArray(100*100){0xff777777.toInt()},100,100).all{it==white})
    }
    @Test fun transparentPixelsAreCompositedWhite() {
        assertTrue(ColoringEngine.outline(IntArray(32*32){0x00000000},32,32).all{it==white})
    }
    @Test fun rectangleProducesCleanBinaryOutline() {
        val w=128
        val h=96
        val source=IntArray(w*h){white}
        for(y in 20..75) for(x in 30..90) source[y*w+x]=black
        val result=ColoringEngine.outline(source,w,h)
        assertEquals(w*h,result.size)
        assertTrue(result.all{it==black || it==white})
        val dark=result.count{it==black}
        assertTrue("Outline expected, found "+dark,dark in 150..700)
        assertEquals(white,result[48*w+60])
        assertEquals(white,result[4*w+4])
        assertTrue((27..33).any{result[48*w+it]==black})
        assertTrue((17..23).any{result[it*w+60]==black})
    }
    @Test fun tinyAndNarrowPhotosAreHandled() {
        assertEquals(white,ColoringEngine.outline(intArrayOf(black),1,1)[0])
        assertEquals(20,ColoringEngine.outline(IntArray(20){black},2,10).size)
    }
    @Test fun rejectsInvalidDimensions() {
        try { ColoringEngine.outline(IntArray(3),2,2); fail("expected exception") }
        catch (_: IllegalArgumentException) {}
    }
    @Test fun largePhotoProducesNonemptyOutline() {
        val w=1024
        val h=768
        val image=IntArray(w*h){if(it%w<w/2) black else white}
        val result=ColoringEngine.outline(image,w,h)
        assertTrue(result.count{it==black} in 600..4000)
    }
}
