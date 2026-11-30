package ir.bina.ocr.ocr

import org.json.JSONObject
import java.io.File

/** The CTC alphabet published with the model: `chars[id - 1]`, 0 is blank. */
object Vocabulary {

    fun load(file: File): List<String> {
        require(file.isFile) { "Vocabulary file is missing" }
        val json = JSONObject(file.readText())
        val chars = json.getJSONArray("chars")
        require(chars.length() > 0) { "Vocabulary is empty" }
        val alphabet = ArrayList<String>(chars.length())
        for (i in 0 until chars.length()) alphabet.add(chars.getString(i))
        return alphabet
    }
}
