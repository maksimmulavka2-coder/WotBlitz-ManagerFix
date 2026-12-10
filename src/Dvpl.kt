package com.blitzmanager

import java.util.zip.CRC32
import java.util.zip.Inflater

// Формат DVPL: данные + 20 байт в конце (размер до сжатия, размер данных, crc32, тип сжатия, метка "DVPL")
object Dvpl {
    private fun le(d: ByteArray, o: Int) =
        (d[o].toInt() and 255) or ((d[o + 1].toInt() and 255) shl 8) or
            ((d[o + 2].toInt() and 255) shl 16) or ((d[o + 3].toInt() and 255) shl 24)

    private fun put(d: ByteArray, o: Int, v: Int) {
        d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte(); d[o + 2] = (v shr 16).toByte(); d[o + 3] = (v shr 24).toByte()
    }

    fun isDvpl(d: ByteArray) = d.size >= 20 && String(d, d.size - 4, 4, Charsets.US_ASCII) == "DVPL"

    fun decode(d: ByteArray): ByteArray {
        require(isDvpl(d)) { "это не DVPL-файл" }
        val f = d.size - 20
        val orig = le(d, f)
        val comp = le(d, f + 4)
        val type = le(d, f + 12)
        require(comp == f) { "размер данных не совпадает" }
        val payload = d.copyOfRange(0, comp)
        return when (type) {
            0 -> payload
            1, 2 -> lz4(payload, orig)
            3 -> inflate(payload, orig)
            else -> throw IllegalArgumentException("тип сжатия $type не поддерживается")
        }
    }

    // упаковка без сжатия (тип 0)
    fun encode(raw: ByteArray): ByteArray {
        val n = raw.size
        val out = ByteArray(n + 20)
        System.arraycopy(raw, 0, out, 0, n)
        val c = CRC32()
        c.update(raw)
        put(out, n, n)
        put(out, n + 4, n)
        put(out, n + 8, c.value.toInt())
        put(out, n + 12, 0)
        "DVPL".toByteArray(Charsets.US_ASCII).copyInto(out, n + 16)
        return out
    }

    private fun lz4(src: ByteArray, outLen: Int): ByteArray {
        val dst = ByteArray(outLen)
        var s = 0
        var d = 0
        while (s < src.size) {
            val tok = src[s++].toInt() and 255
            var lit = tok ushr 4
            if (lit == 15) {
                while (true) { val b = src[s++].toInt() and 255; lit += b; if (b != 255) break }
            }
            System.arraycopy(src, s, dst, d, lit)
            s += lit; d += lit
            if (s >= src.size) break
            val off = (src[s].toInt() and 255) or ((src[s + 1].toInt() and 255) shl 8)
            s += 2
            var ml = tok and 15
            if (ml == 15) {
                while (true) { val b = src[s++].toInt() and 255; ml += b; if (b != 255) break }
            }
            ml += 4
            var p = d - off
            for (i in 0 until ml) dst[d++] = dst[p++]
        }
        return dst
    }

    private fun inflate(src: ByteArray, outLen: Int): ByteArray {
        val inf = Inflater(true)
        inf.setInput(src)
        val out = ByteArray(outLen)
        var n = 0
        while (n < outLen && !inf.finished()) {
            val r = inf.inflate(out, n, outLen - n)
            if (r == 0 && (inf.needsInput() || inf.needsDictionary())) break
            n += r
        }
        inf.end()
        return out
    }
}
