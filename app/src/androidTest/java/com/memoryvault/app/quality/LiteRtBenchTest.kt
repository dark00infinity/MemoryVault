package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Speed benchmark of Google's LiteRT-LM runtime on a real phone, with a prompt shaped like the
 * app's own (instructions, five saved-text excerpts, a question). Arguments:
 * -e litertModel models/gemma-4-E2B-it.litertlm  -e backend cpu|gpu
 * Results go to the log (tag LITERT).
 */
@RunWith(AndroidJUnit4::class)
class LiteRtBenchTest {

    private fun say(line: String) = Log.i("LITERT", line)

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun speed() {
        val args = InstrumentationRegistry.getArguments()
        val model = File(context.filesDir, args.getString("litertModel") ?: "models/gemma-4-E2B-it.litertlm")
        assumeTrue("model file missing: $model", model.exists())
        val backendName = args.getString("backend") ?: "cpu"
        val backend = if (backendName == "gpu") Backend.GPU() else Backend.CPU()

        val t0 = System.currentTimeMillis()
        val engine = Engine(EngineConfig(modelPath = model.path, backend = backend, cacheDir = context.cacheDir.path))
        engine.initialize()
        say("INIT backend=$backendName ms=${System.currentTimeMillis() - t0}")

        repeat(args.getString("runs")?.toIntOrNull() ?: 3) { run ->
            val conversation = engine.createConversation(
                ConversationConfig(systemInstruction = Contents.of("You are MemoryVault, a private memory assistant.")),
            )
            val start = System.currentTimeMillis()
            var first = -1L
            val out = StringBuilder()
            // The callback form: the Flow form needs a newer kotlinx.coroutines than this project uses.
            val done = java.util.concurrent.CountDownLatch(1)
            var failure: Throwable? = null
            conversation.sendMessageAsync(PROMPT, object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (first < 0) first = System.currentTimeMillis()
                    out.append(message.toString())
                }
                override fun onDone() = done.countDown()
                override fun onError(throwable: Throwable) {
                    failure = throwable
                    done.countDown()
                }
            })
            done.await(10, java.util.concurrent.TimeUnit.MINUTES)
            failure?.let { say("ERROR ${it}") }
            val end = System.currentTimeMillis()
            say("RUN $run backend=$backendName promptChars=${PROMPT.length} firstToken=${first - start}ms total=${end - start}ms answerChars=${out.length} answer=${out.toString().replace('\n', ' ').take(120)}")
            conversation.close()
        }
        engine.close()
    }

    private companion object {
        val PROMPT = """
            Answer the question using ONLY the context below, speaking to the user as "you".
            Reply in one complete sentence that states the key detail from the context (the date, amount or name), even for yes or no questions. Never reply with just yes or no.
            Dates in the context are followed by how far they are from today, for example "(tomorrow)" or "(3 days ago)". A due date that is already in the past means overdue.
            If the context does not mention what is asked, reply with exactly NO_ANSWER and nothing else.
            Write plain text only: no markdown, no asterisks, no em dashes.
            Today is Friday, 16 October 2026. Each source shows the date it was saved.

            <context>
            [1] (Source: car_insurance.txt, saved 11 Oct 2026)
            Car insurance with ICICI Lombard, policy IL-55120. Renews on 13 November 2026 (in 28 days). Premium Rs 9,800. Roadside assistance 1800 266 7766.

            [2] (Source: health_policy.pdf, saved 16 Sep 2026)
            Star Health family floater policy SH-660021
            Sum insured Rs 10,00,000. Premium due 10 December 2026 (in 55 days).
            Hospital helpline 1800 425 2255

            [3] (Source: bike_insurance.txt, saved 4 Sep 2026)
            Bike insurance Digit policy D-33410, expires 19 January 2027 (in 95 days), insured value Rs 78,000.

            [4] (Source: pollution_certificate.txt, saved 12 Aug 2026)
            Pollution certificate for MH-12-AB-4455 valid till 25 December 2026 (in 70 days).

            [5] (Source: laptop_warranty.txt, saved 2 Aug 2026)
            Dell XPS 13 warranty expires 4 May 2027 (in 200 days). Service tag 7FQ2K93. Support 1800 425 4026.
            </context>

            Question: when does my car insurance renew
        """.trimIndent()
    }
}
