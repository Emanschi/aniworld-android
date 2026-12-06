package io.github.emanschi.aniworldandroid.core.cast

/**
 * Die `CastMessage` des CASTV2-Protokolls (Gegenstück zu `CastMessage` in `CastClient.swift`), von Hand
 * kodiert, damit keine Protobuf-Bibliothek nötig ist. Genutzt werden nur Text-Nutzlasten; binäre
 * Nutzlasten (Feld 7) werden beim Lesen übersprungen.
 */
data class CastMessage(
    val sourceId: String,
    val destinationId: String,
    val namespace: String,
    val payload: String,
) {
    /** Kodiert die Nachricht samt 4-Byte-Längenpräfix (Big Endian). */
    fun framed(): ByteArray {
        val body = Buffer()
        // 1: protocol_version = CASTV2_1_0 (0)
        body.tag(1, 0); body.varint(0)
        // 2..4: Absender, Ziel, Namespace
        body.string(2, sourceId)
        body.string(3, destinationId)
        body.string(4, namespace)
        // 5: payload_type = STRING (0)
        body.tag(5, 0); body.varint(0)
        // 6: payload_utf8
        body.string(6, payload)
        val bytes = body.toByteArray()
        val length = bytes.size
        return byteArrayOf(
            (length ushr 24).toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte(),
        ) + bytes
    }

    companion object {
        /** Obergrenze für eine einzelne Nachricht; größere Längen gelten als kaputte Verbindung. */
        const val MAX_FRAME = 8 * 1024 * 1024

        /** Liest die Länge aus einem 4-Byte-Präfix. */
        fun frameLength(prefix: ByteArray): Int {
            require(prefix.size >= 4)
            return ((prefix[0].toInt() and 0xFF) shl 24) or ((prefix[1].toInt() and 0xFF) shl 16) or
                ((prefix[2].toInt() and 0xFF) shl 8) or (prefix[3].toInt() and 0xFF)
        }

        /** Dekodiert einen Nachrichtenrumpf (ohne Längenpräfix); `null` bei kaputten Daten. */
        fun decode(bytes: ByteArray): CastMessage? {
            var source = ""
            var destination = ""
            var namespace = ""
            var payload = ""
            val index = intArrayOf(0)
            while (index[0] < bytes.size) {
                val tag = readVarint(bytes, index) ?: return null
                val field = (tag ushr 3).toInt()
                when ((tag and 0x7).toInt()) {
                    0 -> readVarint(bytes, index) ?: return null
                    1 -> { if (index[0] + 8 > bytes.size) return null; index[0] += 8 }
                    2 -> {
                        val length = readVarint(bytes, index) ?: return null
                        if (length < 0 || length > bytes.size - index[0]) return null
                        val text = String(bytes, index[0], length.toInt(), Charsets.UTF_8)
                        index[0] += length.toInt()
                        when (field) {
                            2 -> source = text
                            3 -> destination = text
                            4 -> namespace = text
                            6 -> payload = text
                            else -> Unit // 7 = payload_binary und unbekannte Felder
                        }
                    }
                    5 -> { if (index[0] + 4 > bytes.size) return null; index[0] += 4 }
                    else -> return null
                }
            }
            return CastMessage(source, destination, namespace, payload)
        }

        private fun readVarint(bytes: ByteArray, index: IntArray): Long? {
            var result = 0L
            var shift = 0
            while (index[0] < bytes.size && shift < 64) {
                val byte = bytes[index[0]++].toInt() and 0xFF
                result = result or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
            return null
        }
    }

    private class Buffer {
        private val out = java.io.ByteArrayOutputStream()

        fun varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        fun tag(field: Int, wireType: Int) = varint(((field shl 3) or wireType).toLong())

        fun string(field: Int, value: String) {
            val utf8 = value.toByteArray(Charsets.UTF_8)
            tag(field, 2)
            varint(utf8.size.toLong())
            out.write(utf8)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
