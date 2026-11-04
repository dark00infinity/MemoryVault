package com.memoryvault.app.ml.rag

import org.json.JSONObject

/**
 * The model's reply in the value-pointer format (see PromptBuilder.buildPointerPrompt):
 * {"found":true,"text":"Your closing balance is {12}.","value_ids":[12]}. The text holds slots, "{12}", that name a value of
 * the saved text by its tag number; [fill] writes each from the value itself, so a value in the shown answer is a stretch of
 * the saved text, never something the model typed.
 */
class PointerReply(val found: Boolean, val text: String, val ids: List<Int>) {

    companion object {
        /** The format as a pattern for constrained decoding: found, a text without quotes or line breaks, and up to eight numbers. */
        const val PATTERN = """\{"found":(true|false),"text":"[^"\\\n]*","value_ids":\[([0-9]{1,3}(,[0-9]{1,3}){0,7})?\]\}"""

        private val SLOT = Regex("""\{(\d{1,3})\}""")

        /** The reply, or null when it is not in the format or names a value that does not exist in [validIds]. */
        fun parse(raw: String, validIds: Set<Int>): PointerReply? {
            val json = try {
                JSONObject(raw.trim())
            } catch (e: Exception) {
                return null
            }
            if (!json.has("found") || json.opt("found") !is Boolean) return null
            val found = json.getBoolean("found")
            val text = json.optString("text")
            val array = json.optJSONArray("value_ids") ?: return null
            val ids = ArrayList<Int>()
            for (i in 0 until array.length()) {
                val id = array.optInt(i, -1)
                if (id !in validIds) return null
                ids.add(id)
            }
            return PointerReply(found, text, ids)
        }

        /** The text with every slot written from [values]; null when a slot names a value that does not exist or the text is empty. */
        fun fill(reply: PointerReply, values: Map<Int, String>): String? {
            if (reply.text.isBlank()) return null
            var unknown = false
            val filled = SLOT.replace(reply.text) { match ->
                values[match.groupValues[1].toInt()] ?: run { unknown = true; match.value }
            }
            return if (unknown) null else filled.trim()
        }
    }
}
