package com.omersusin.geckorium.core.portable

/** Mozilla's wrapper around one LZ4 block: "mozLz40", the size, then the block. */
object MozLz4 {

    private val MAGIC = "mozLz40\u0000".toByteArray(Charsets.US_ASCII)

    /** Null when the data is something else or damaged. */
    fun decode(data: ByteArray): ByteArray? {
        if (data.size < 12) return null
        val magic = "mozLz40\u0000".toByteArray(Charsets.US_ASCII)
        for (i in magic.indices) {
            if (data[i] != magic[i]) return null
        }
        val expected = (data[8].toLong() and 0xFF) or
            ((data[9].toLong() and 0xFF) shl 8) or
            ((data[10].toLong() and 0xFF) shl 16) or
            ((data[11].toLong() and 0xFF) shl 24)
        if (expected <= 0 || expected > 64L * 1024 * 1024) return null

        val out = ByteArray(expected.toInt())
        var inPos = 12
        var outPos = 0
        try {
            while (inPos < data.size && outPos < out.size) {
                val token = data[inPos++].toInt() and 0xFF
                var literalLength = token ushr 4
                if (literalLength == 15) {
                    while (true) {
                        val b = data[inPos++].toInt() and 0xFF
                        literalLength += b
                        if (b != 255) break
                    }
                }
                if (inPos + literalLength > data.size ||
                    outPos + literalLength > out.size
                ) return null
                System.arraycopy(data, inPos, out, outPos, literalLength)
                inPos += literalLength
                outPos += literalLength
                if (inPos >= data.size || outPos >= out.size) break

                if (inPos + 2 > data.size) return null
                val offset = (data[inPos].toInt() and 0xFF) or
                    ((data[inPos + 1].toInt() and 0xFF) shl 8)
                inPos += 2
                if (offset <= 0 || offset > outPos) return null
                var matchLength = token and 0x0F
                if (matchLength == 15) {
                    while (true) {
                        val b = data[inPos++].toInt() and 0xFF
                        matchLength += b
                        if (b != 255) break
                    }
                }
                matchLength += 4
                if (outPos + matchLength > out.size) return null
                for (i in 0 until matchLength) {
                    out[outPos + i] = out[outPos - offset + i]
                }
                outPos += matchLength
            }
        } catch (_: Exception) {
            return null
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }

    /**
     * Writes the text as one long literal. That is valid LZ4, only not small.
     * Firefox writes the file again, compressed, a few seconds after it starts.
     */
    fun encode(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(data.size + data.size / 255 + 32)
        out.write(MAGIC)
        for (shift in listOf(0, 8, 16, 24)) out.write(data.size ushr shift)
        out.write(if (data.size >= 15) 0xF0 else data.size shl 4)
        if (data.size >= 15) {
            var rest = data.size - 15
            while (rest >= 255) {
                out.write(255)
                rest -= 255
            }
            out.write(rest)
        }
        out.write(data)
        return out.toByteArray()
    }
}
