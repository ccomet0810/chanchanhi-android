package dev.ccomet.chanchanhi04.qa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ccomet.chanchanhi04.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrandArtworkTest {
    @Test fun tapRingAndHandSurviveLauncherMasksAndSmallHeaders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val colors = listOf(Color.rgb(20, 83, 45), Color.rgb(193, 247, 123), Color.WHITE)
        for (resource in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round, R.drawable.ic_brand_title)) {
            val art = requireNotNull(context.getDrawable(resource)).mutate()
            val width = if (resource == R.drawable.ic_brand_title) 100 else 32
            val bitmap = Bitmap.createBitmap(width, 32, Bitmap.Config.ARGB_8888)
            art.setBounds(0, 0, width, 32)
            art.draw(Canvas(bitmap))
            val mark = IntArray(32 * 32)
            bitmap.getPixels(mark, 0, 32, 0, 0, 32, 32)
            for (color in colors) {
                assertTrue("Missing ${Integer.toHexString(color)} in ${context.resources.getResourceName(resource)}",
                    mark.count { it == color } >= 12)
            }
            if (width > 32) {
                assertTrue("Wordmark is empty", (38 until width).any { x ->
                    (0 until 32).any { y -> bitmap.getPixel(x, y) == colors.first() }
                })
            }
        }
    }
}
