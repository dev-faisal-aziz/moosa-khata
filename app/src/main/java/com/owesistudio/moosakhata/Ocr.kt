package com.owesistudio.moosakhata

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

data class OcrResult(val text: String, val amountPaisa: Long?, val billRef: String?)

/** Bill text se total amount aur bill number ka andaza. User confirm karega, khud save nahi hota. */
fun parseBillText(text: String): OcrResult {
    val amountRe = Regex("""(?i)(?:rs\.?|pkr)?\s*([0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""")
    var best: Long? = null
    var bestScore = -1
    for (line in text.lines()) {
        val lower = line.lowercase()
        val score = when {
            "grand total" in lower || "total payable" in lower || "net total" in lower -> 4
            "total" in lower -> 3
            "amount" in lower || "balance" in lower -> 2
            else -> 0
        }
        for (m in amountRe.findAll(line)) {
            val v = parsePaisa(m.groupValues[1]) ?: continue
            if (v <= 0) continue
            // Saal / phone jaisi lambi numbers total nahi hotin
            if (score == 0 && v > 100_000_000L) continue
            if (score > bestScore || (score == bestScore && (best == null || v > best!!))) {
                best = v; bestScore = score
            }
        }
    }
    val ref = Regex("""(?i)(?:bill|invoice|inv|receipt)\s*(?:no\.?\s*)?[:#]?\s*([A-Za-z0-9\-/]{2,20})""")
        .find(text)?.groupValues?.get(1)
    return OcrResult(text, best, ref)
}

fun ocrBill(bytes: ByteArray, onResult: (OcrResult?, String?) -> Unit) {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    if (bmp == null) { onResult(null, Lang.t("Could not read the picture")); return }
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    recognizer.process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { onResult(parseBillText(it.text), null) }
        .addOnFailureListener { onResult(null, "OCR problem: ${it.message}") }
        .addOnCompleteListener { recognizer.close() }
}
