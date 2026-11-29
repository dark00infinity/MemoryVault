package com.memoryvault.app.ml.embedding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiteRtEmbeddingBackendTest {

    @Test
    fun `the engine's too-long error gives the token count and the limit`() {
        val message = "ComputeEmbedding failed: INVALID_ARGUMENT: ERROR: [third_party/odml/litert_lm/runtime/core/embedding_engine_impl.cc:1619]\n" +
            "\u2514 Input sequence length (2186) exceeds maximum supported signature length (2048)."
        assertEquals(2186 to 2048, LiteRtEmbeddingBackend.tooLong(message))
    }

    @Test
    fun `other errors and no message give nothing`() {
        assertNull(LiteRtEmbeddingBackend.tooLong("Out of memory"))
        assertNull(LiteRtEmbeddingBackend.tooLong(null))
    }
}
