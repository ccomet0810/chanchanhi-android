package dev.ccomet.chanchanhi04.platform

import android.graphics.Bitmap
import com.example.aplassistmvp0.accessibility.NodeBounds
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import dev.ccomet.chanchanhi04.agent.LocalTextPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Never encode, persist or send a recovery frame. Keep the bitmap alive until ML Kit finishes. */
internal object LocalScreenText {
    suspend fun find(bitmap: Bitmap, plan: LocalTextPlan, pickerTitle: String? = null): NodeBounds? = withContext(Dispatchers.Default) {
        val reader = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        try {
            val result = Tasks.await(reader.process(InputImage.fromBitmap(bitmap, 0)))
            val lines = result.textBlocks.flatMap { block -> block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                LocalTextPlan.Line(line.text, NodeBounds(box.left, box.top, box.right, box.bottom))
            } }
            plan.locate(lines, bitmap.width, bitmap.height, pickerTitle)
        } finally { reader.close() }
    }
}
