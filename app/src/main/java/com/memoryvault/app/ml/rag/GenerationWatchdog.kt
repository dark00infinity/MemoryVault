package com.memoryvault.app.ml.rag

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The model produced nothing, or stopped producing, for longer than the limits allow. */
class GenerationStalledException(val firstToken: Boolean, val waitedMillis: Long) :
    Exception(if (firstToken) "No first token after $waitedMillis ms" else "No token for $waitedMillis ms")

/** How long to wait for the first piece of a reply (the model reads the whole prompt first) and for each one after it. */
data class WatchdogLimits(val firstTokenMillis: Long, val betweenTokensMillis: Long) {
    companion object {
        /**
         * Measured answers take 1.8 s (GPU) and 3.8 s (CPU) on LiteRT-LM, and 25-53 s in all on llama.cpp's CPU, so these
         * are several times the normal wait: a limit that fires on a slow but working phone is worse than none.
         */
        fun forRuntime(gpu: Boolean, llamaCpp: Boolean): WatchdogLimits = when {
            llamaCpp -> WatchdogLimits(firstTokenMillis = 180_000, betweenTokensMillis = 30_000)
            gpu -> WatchdogLimits(firstTokenMillis = 20_000, betweenTokensMillis = 10_000)
            else -> WatchdogLimits(firstTokenMillis = 60_000, betweenTokensMillis = 10_000)
        }
    }
}

/**
 * Passes the pieces of this flow on as they come, but gives up if the first one takes longer than
 * [WatchdogLimits.firstTokenMillis] or any later one longer than [WatchdogLimits.betweenTokensMillis]: [onStall] is
 * called (to interrupt the model) and the flow fails with [GenerationStalledException]. A model that hangs in native
 * code never returns on its own, and without this the person would wait for ever.
 *
 * The upstream flow runs in its own coroutine and is cancelled when the watchdog fires or the collector goes away.
 */
fun <T> Flow<T>.withWatchdog(limits: WatchdogLimits, onStall: () -> Unit): Flow<T> = flow {
    coroutineScope {
        val pieces = Channel<T>(Channel.UNLIMITED)
        val upstream = launch {
            try {
                collect { pieces.send(it) }
                pieces.close()
            } catch (e: kotlinx.coroutines.CancellationException) {
                pieces.close()
                throw e
            } catch (e: Throwable) {
                pieces.close(e)
            }
        }
        var first = true
        while (true) {
            val wait = if (first) limits.firstTokenMillis else limits.betweenTokensMillis
            val result: ChannelResult<T>? = withTimeoutOrNull(wait) { pieces.receiveCatching() }
            if (result == null) {
                onStall()
                upstream.cancel()
                throw GenerationStalledException(firstToken = first, waitedMillis = wait)
            }
            if (result.isClosed) {
                result.exceptionOrNull()?.let { throw it }
                break
            }
            first = false
            emit(result.getOrThrow())
        }
    }
}
