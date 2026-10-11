package com.memoryvault.app.core.data.room

/** Builds SQL LIKE patterns from user text so that characters such as % and _ match literally. */
object LikePattern {

    const val ESCAPE = '\\'

    /** A pattern matching [text] anywhere, for use with `LIKE :pattern ESCAPE '\'`. */
    fun contains(text: String): String {
        val out = StringBuilder(text.length + 2)
        out.append('%')
        for (c in text) {
            if (c == '%' || c == '_' || c == ESCAPE) out.append(ESCAPE)
            out.append(c)
        }
        out.append('%')
        return out.toString()
    }
}
