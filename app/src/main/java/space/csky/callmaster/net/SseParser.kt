package space.csky.callmaster.net

data class RawFrame(val event: String?, val data: String)

/**
 * Minimal Server-Sent Events parser. Feed raw text chunks (network reads), get complete frames.
 * Handles partial chunks, CRLF, comments and multi-line data fields.
 */
class SseParser {
    private val buffer = StringBuilder()
    private val data = StringBuilder()
    private var eventType: String? = null

    fun push(chunk: CharSequence): List<RawFrame> {
        buffer.append(chunk)
        val out = mutableListOf<RawFrame>()
        while (true) {
            val index = buffer.indexOf("\n")
            if (index < 0) break
            var line = buffer.substring(0, index)
            buffer.delete(0, index + 1)
            if (line.endsWith("\r")) line = line.dropLast(1)
            handleLine(line, out)
        }
        return out
    }

    fun reset() {
        buffer.setLength(0)
        data.setLength(0)
        eventType = null
    }

    private fun handleLine(line: String, out: MutableList<RawFrame>) {
        when {
            line.isEmpty() -> {
                if (data.isNotEmpty()) {
                    out.add(RawFrame(eventType, data.toString()))
                    data.setLength(0)
                }
                eventType = null
            }

            line.startsWith(":") -> Unit // comment / heartbeat

            line.startsWith("data:") -> {
                var value = line.substring(5)
                if (value.startsWith(" ")) value = value.substring(1)
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }

            line.startsWith("event:") -> {
                eventType = line.substring(6).trim()
            }
        }
    }
}
