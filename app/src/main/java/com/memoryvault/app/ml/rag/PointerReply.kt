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
        /**
         * The format as a pattern for constrained decoding: found, a text, and up to eight numbers. The text cannot hold a digit,
         * a bracket or a brace except as a slot ("{12}"), so the model cannot type a value at all: every number in the answer
         * comes from the saved text. (A first version allowed digits in the text; the model then still wrote garbled values
         * there, "August 202026", "Rs 844,25030", and lost 6 answers net on the long-document set.)
         */
        const val PATTERN = """\{"found":(true|false),"text":"([^"\\\n0-9{}\[\]]|\{[0-9]{1,3}\})*","value_ids":\[([0-9]{1,3}(,[0-9]{1,3}){0,7})?\]\}"""

        private val SLOT = Regex("""\{(\d{1,3})\}""")

        /**
         * A rough count of the tokens of [text] for Gemma, which reads every digit as a token of its own: digits count one each,
         * everything else one per three characters. Errs on the high side for prose.
         */
        fun estimatedTokens(text: String): Int {
            val digits = text.count { it.isDigit() }
            return digits + (text.length - digits) / 3
        }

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
            val text = StringBuilder()
            var last = 0
            for (match in SLOT.findAll(reply.text)) {
                val value = values[match.groupValues[1].toInt()]
                if (value == null) {
                    unknown = true
                    break
                }
                var before = reply.text.substring(last, match.range.first)
                // "Rs {12}" with the value "Rs 4,489.90": the currency is written once.
                val unit = value.substringBefore(value.firstOrNull { it.isDigit() } ?: ' ', "").trim()
                if (unit.isNotEmpty() && before.trimEnd().endsWith(unit, ignoreCase = true)) {
                    before = before.trimEnd().dropLast(unit.length).let { if (it.isEmpty() || it.endsWith(' ')) it else "$it " }
                }
                text.append(before).append(value)
                last = match.range.last + 1
            }
            if (unknown) return null
            text.append(reply.text.substring(last))
            return text.toString().trim()
        }
    }
}
