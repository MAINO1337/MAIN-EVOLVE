package com.maino.evolve.terminal

import java.io.InputStream

/** Drains process output to avoid pipe deadlocks while retaining a strict UI memory bound. */
internal object TerminalOutputLimiter {
    fun read(input: InputStream, maxChars: Int): String {
        require(maxChars > 0)
        val output = StringBuilder(minOf(maxChars, 4096))
        val buffer = CharArray(2048)
        var truncated = false
        input.bufferedReader().use { reader ->
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                val remaining = maxChars - output.length
                if (remaining > 0) {
                    val accepted = minOf(count, remaining)
                    output.append(buffer, 0, accepted)
                    if (accepted < count) truncated = true
                } else {
                    truncated = true
                }
            }
        }
        if (truncated) output.append("\\n[output truncated]")
        return output.toString()
    }
}
