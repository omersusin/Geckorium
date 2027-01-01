package com.omersusin.geckorium.core.portable

/** Just enough ASN.1 DER for the files of Firefox's password store. */
class Der private constructor(private val tag: Int, private val body: ByteArray) {

    val bytes: ByteArray get() = if (tag == OCTETS || tag == OID) body else throw IllegalArgumentException("Not bytes")
    val number: Int get() = body.fold(0) { value, b -> (value shl 8) or (b.toInt() and 0xFF) }
    val oid: String get() = body.joinToString("") { "%02x".format(it) }

    private val parts: List<Der> by lazy {
        require(tag == SEQUENCE) { "Not a sequence" }
        val list = ArrayList<Der>()
        var at = 0
        while (at < body.size) {
            val (item, next) = parse(body, at)
            list.add(item)
            at = next
        }
        list
    }

    operator fun get(index: Int): Der = parts.getOrNull(index) ?: throw IllegalArgumentException("Too short")

    companion object {
        private const val SEQUENCE = 0x30
        private const val OCTETS = 0x04
        private const val OID = 0x06

        fun read(data: ByteArray): Der = parse(data, 0).first

        fun sequence(vararg parts: ByteArray) = item(SEQUENCE, parts.fold(ByteArray(0)) { all, part -> all + part })
        fun octets(data: ByteArray) = item(OCTETS, data)
        fun oid(hex: String) = item(OID, hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())

        private fun item(tag: Int, body: ByteArray): ByteArray {
            val size = when {
                body.size < 0x80 -> byteArrayOf(body.size.toByte())
                body.size < 0x100 -> byteArrayOf(0x81.toByte(), body.size.toByte())
                else -> byteArrayOf(0x82.toByte(), (body.size ushr 8).toByte(), body.size.toByte())
            }
            return byteArrayOf(tag.toByte()) + size + body
        }

        private fun parse(data: ByteArray, start: Int): Pair<Der, Int> {
            fun byte(i: Int) = data.getOrNull(i)?.let { it.toInt() and 0xFF } ?: throw IllegalArgumentException("Too short")
            var at = start + 2
            var size = byte(start + 1)
            if (size >= 0x80) {
                val count = size and 0x7F
                require(count in 1..3) { "Bad length" }
                size = 0
                repeat(count) { size = (size shl 8) or byte(at++) }
            }
            require(at + size <= data.size) { "Too short" }
            return Der(byte(start), data.copyOfRange(at, at + size)) to at + size
        }
    }
}
