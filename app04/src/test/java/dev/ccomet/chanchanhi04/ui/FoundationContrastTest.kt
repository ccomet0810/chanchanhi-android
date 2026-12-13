package dev.ccomet.chanchanhi04.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class FoundationContrastTest{
    private fun luminance(c:Int):Double=doubleArrayOf(.2126,.7152,.0722).mapIndexed{i,w->
        val v=((c ushr (16-i*8))and 255)/255.0;w*if(v<=.04045)v/12.92 else ((v+.055)/1.055).pow(2.4)
    }.sum()
    private fun contrast(a:Int,b:Int):Double{val x=luminance(a);val y=luminance(b);return(maxOf(x,y)+.05)/(minOf(x,y)+.05)}
    private fun composite(fill:Int,background:Int):Int{
        val alpha=fill ushr 24
        fun channel(shift:Int):Int{
            val front=(fill ushr shift) and 255
            val back=(background ushr shift) and 255
            return (front*alpha+back*(255-alpha)+127)/255
        }
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
    @Test fun `floating panels and controls remain translucent and legible over dark and light screens`(){
        val panels=listOf(Foundation.GuideSurfaceLight,Foundation.GuideSurfaceTint,Foundation.ThinkingSurfaceTint,
            Foundation.GuideCommandSurface,Foundation.VoiceSurface,Foundation.VoiceSurfaceTint)
        for(panel in panels){
            assertTrue("Screen must show through floating surfaces",(panel ushr 24)<=220)
            val dark=composite(panel,0)
            val light=composite(panel,-1)
            assertTrue(contrast(Foundation.Ink,dark)>=7)
            assertTrue(contrast(Foundation.Muted,dark)>=4.5)
            assertTrue(contrast(Foundation.Green,composite(Foundation.OverlayField,dark))>=4.5)
            assertTrue(contrast(Foundation.Muted,composite(Foundation.OverlayDisabled,dark))>=4.5)
            assertTrue(contrast(-1,composite(Foundation.OverlayPrimary,light))>=4.5)
            for(fill in listOf(Foundation.OverlayField,Foundation.OverlayFieldFocused,Foundation.OverlayDisabled,Foundation.OverlayPrimary)){
                assertTrue("Button must not mask the screen",composite(fill,dark)!=composite(fill,light))
            }
        }
    }
    @Test fun `text and control colors stay legible across shared surfaces`(){
        for(surface in listOf(Foundation.Paper,Foundation.Surface,Foundation.Selected)){
            assertTrue("Main ink contrast",contrast(Foundation.Ink,surface)>=7)
            assertTrue("Secondary text contrast",contrast(Foundation.Muted,surface)>=7)
        }
        assertTrue("Primary action label contrast",contrast(-1,Foundation.Green)>=7)
        assertTrue("Disabled labels stay readable",contrast(Foundation.Muted,Foundation.Disabled)>=4.5)
        assertTrue("Visible control boundary",contrast(Foundation.Outline,Foundation.Surface)>=3)
    }
}
