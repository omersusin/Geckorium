package com.omersusin.geckorium.core.portable

import org.iq80.snappy.Snappy
import java.io.ByteArrayOutputStream

/**
 * Reads values that Firefox wrote with its structured clone algorithm
 * (js/src/vm/StructuredClone.cpp), for example the settings of add-ons.
 *
 * The result uses plain types: null, Boolean, Int, Double, String, List and
 * Map. A type that JSON has no word for throws, because a value with a hole in
 * it would do more harm in an extension than a missing one.
 */
internal object StructuredClone {

    private const val HEADER = 0xFFF10000L
    private const val NULL = 0xFFFF0000L
    private const val UNDEFINED = 0xFFFF0001L
    private const val BOOLEAN = 0xFFFF0002L
    private const val INT32 = 0xFFFF0003L
    private const val STRING = 0xFFFF0004L
    private const val ARRAY = 0xFFFF0007L
    private const val OBJECT = 0xFFFF0008L
    private const val BOOLEAN_OBJECT = 0xFFFF000AL
    private const val STRING_OBJECT = 0xFFFF000BL
    private const val NUMBER_OBJECT = 0xFFFF000CL
    private const val BACK_REFERENCE = 0xFFFF000DL
    private const val END_OF_KEYS = 0xFFFF0013L

    /** Everything up to this tag is not a tag at all but the upper half of a number. */
    private const val FLOAT_MAX = 0xFFF00000L

    private val SNAPPY_FRAMES = byteArrayOf(-1, 6, 0, 0) + "sNaPpY".toByteArray(Charsets.US_ASCII)

    fun decode(raw: ByteArray): Any? = Parser(unpack(raw)).read()

    private fun unpack(raw: ByteArray): ByteArray = when {
        raw.size >= SNAPPY_FRAMES.size && SNAPPY_FRAMES.indices.all { raw[it] == SNAPPY_FRAMES[it] } -> unpackFrames(raw)
        raw.size >= 8 && word(raw, 0) ushr 32 == HEADER -> raw
        else -> Snappy.uncompress(raw, 0, raw.size)
    }

    private fun unpackFrames(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = SNAPPY_FRAMES.size
        while (pos + 8 <= raw.size) {
            val packed = raw[pos].toInt() == 0
            val size = (raw[pos + 1].toInt() and 0xFF) or
                ((raw[pos + 2].toInt() and 0xFF) shl 8) or ((raw[pos + 3].toInt() and 0xFF) shl 16)
            // Four bytes of checksum stand between the size and the data.
            val from = pos + 8
            val length = size - 4
            require(length >= 0 && from + length <= raw.size) { "Cut off" }
            if (packed) out.write(Snappy.uncompress(raw, from, length)) else out.write(raw, from, length)
            pos = from + length
        }
        return out.toByteArray()
    }

    private fun word(data: ByteArray, at: Int): Long {
        var value = 0L
        for (i in 7 downTo 0) value = (value shl 8) or (data[at + i].toLong() and 0xFF)
        return value
    }

    private class Parser(private val data: ByteArray) {
        private var pos = 0
        private val objects = ArrayList<Any>()
        private val open = ArrayList<Any>()

        fun read(): Any? {
            require(next() ushr 32 == HEADER) { "Not a structured clone" }
            val result = value()
            while (open.isNotEmpty()) {
                if (peek() ushr 32 == END_OF_KEYS) {
                    pos += 8
                    open.removeAt(open.lastIndex)
                    continue
                }
                // A nested object is only opened here. Its own fields follow, and
                // the fields of this one go on after them.
                val parent = open.last()
                val key = value()
                if (key == null) {
                    // Old versions ended an object this way.
                    open.removeAt(open.lastIndex)
                    continue
                }
                val field = value()
                @Suppress("UNCHECKED_CAST")
                when (parent) {
                    is MutableList<*> -> (parent as MutableList<Any?>).let { list ->
                        val index = (key as? Number)?.toInt() ?: -1
                        if (index in list.indices) list[index] = field
                    }
                    is MutableMap<*, *> -> (parent as MutableMap<String, Any?>)[key.toString()] = field
                }
            }
            return result
        }

        private fun value(): Any? {
            val word = next()
            val tag = word ushr 32
            val low = word and 0xFFFFFFFFL
            return when {
                tag <= FLOAT_MAX -> Double.fromBits(word)
                tag == NULL || tag == UNDEFINED -> null
                tag == BOOLEAN || tag == BOOLEAN_OBJECT -> low != 0L
                tag == INT32 -> low.toInt()
                tag == STRING || tag == STRING_OBJECT -> text(low)
                tag == NUMBER_OBJECT -> Double.fromBits(next())
                tag == ARRAY -> {
                    require(low <= data.size) { "Impossible length" }
                    MutableList<Any?>(low.toInt()) { null }.also(::opened)
                }
                tag == OBJECT -> LinkedHashMap<String, Any?>().also(::opened)
                tag == BACK_REFERENCE -> objects[low.toInt()]
                else -> throw IllegalArgumentException("No plain form for type ${tag.toString(16)}")
            }
        }

        private fun opened(value: Any) {
            objects.add(value)
            open.add(value)
        }

        /** The highest bit of the length says that every character takes one byte. */
        private fun text(meta: Long): String {
            val length = (meta and 0x7FFFFFFFL).toInt()
            val narrow = meta and 0x80000000L != 0L
            val size = if (narrow) length else length * 2
            require(size >= 0 && pos + size <= data.size) { "Cut off" }
            val result = String(data, pos, size, if (narrow) Charsets.ISO_8859_1 else Charsets.UTF_16LE)
            pos += size + (8 - size % 8) % 8
            return result
        }

        private fun peek(): Long {
            require(pos + 8 <= data.size) { "Cut off" }
            return word(data, pos)
        }

        private fun next(): Long = peek().also { pos += 8 }
    }
}
