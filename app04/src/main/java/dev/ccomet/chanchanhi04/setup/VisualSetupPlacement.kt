package dev.ccomet.chanchanhi04.setup

data class VisualSetupPlacement(val top:Int,val height:Int,val avoidsTarget:Boolean)

/** A full-width panel may scroll within a free vertical band instead of covering its target. */
object VisualSetupAvoidance {
    fun place(safeTop:Int,safeBottom:Int,height:Int,currentTop:Int,targetTop:Int?=null,targetBottom:Int?=null,gap:Int=0,
        minimumHeight:Int=0):VisualSetupPlacement {
        require(safeBottom>safeTop&&height>0&&gap>=0)
        val desiredHeight=height.coerceAtMost(safeBottom-safeTop)
        val current=currentTop.coerceIn(safeTop,safeBottom-desiredHeight)
        if(targetTop==null||targetBottom==null||targetBottom<=safeTop||targetTop>=safeBottom)
            return VisualSetupPlacement(current,desiredHeight,true)
        val blockedTop=(targetTop-gap).coerceIn(safeTop,safeBottom)
        val blockedBottom=(targetBottom+gap).coerceIn(safeTop,safeBottom)
        if(current+desiredHeight<=blockedTop||current>=blockedBottom)return VisualSetupPlacement(current,desiredHeight,true)
        val above=blockedTop-safeTop
        val below=safeBottom-blockedBottom
        if(above==0&&below==0)return VisualSetupPlacement(current,desiredHeight,false)
        val useAbove=when {
            above>=desiredHeight&&below>=desiredHeight->kotlin.math.abs(current-(blockedTop-desiredHeight))<=kotlin.math.abs(current-blockedBottom)
            above>=desiredHeight->true
            below>=desiredHeight->false
            else->above>=below
        }
        val fitted=desiredHeight.coerceAtMost(if(useAbove)above else below)
        val readableHeight=minimumHeight.coerceIn(0,desiredHeight)
        if(fitted<readableHeight){
            // A list can fill the screen. Leave as much of it open as possible and keep the instruction readable.
            return VisualSetupPlacement(if(useAbove)safeTop else safeBottom-readableHeight,readableHeight,false)
        }
        val top=if(useAbove)(current.coerceIn(safeTop,blockedTop-fitted))else current.coerceIn(blockedBottom,safeBottom-fitted)
        return VisualSetupPlacement(top,fitted,true)
    }
}
