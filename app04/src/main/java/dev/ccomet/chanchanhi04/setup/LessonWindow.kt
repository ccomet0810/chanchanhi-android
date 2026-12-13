package dev.ccomet.chanchanhi04.setup

/** The initial full-screen window and a PiP parked at the bottom both fail this test. */
internal object LessonWindow {
    fun clearOfActions(top:Int,bottom:Int,displayHeight:Int):Boolean =
        displayHeight>0 && top>=0 && bottom>top && bottom<=displayHeight*2/3
}
