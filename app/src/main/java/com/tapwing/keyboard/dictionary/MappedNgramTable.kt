// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Zero-Dalvik-heap memory-mapped n-gram lookup table (`TWNGRM1`) supporting both
 * bigram (`prev\tnext\tscore`) and trigram (`w1 w2\tw3\tscore`) quantized scores (`1..255`).
 */
class MappedNgramTable internal constructor(
    val langCode: String,
    private val buffer: ByteBuffer,
    val entryCount: Int,
    private val indexOffset: Int,
    private val stringPoolOffset: Int,
    private val stringPoolLength: Int
) {
    private val stringPoolEnd: Int = stringPoolOffset + stringPoolLength

    fun scoreFor(contextKey: String, nextWord: String): Int {
        if (entryCount <= 0) return 0
        val ctx = StaticNgramStore.normalizeKey(contextKey, langCode).toByteArray(Charsets.UTF_8)
        val nxt = StaticNgramStore.normalizeKey(nextWord, langCode).toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = entryCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = comparePair(mid, ctx, nxt)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return synchronized(buffer) {
                    buffer.get(indexOffset + mid * ENTRY_BYTES + 12).toInt() and 0xFF
                }
            }
        }
        return 0
    }

    fun nextWordScores(contextKey: String, limit: Int): List<BigramScore> {
        if (entryCount <= 0 || limit <= 0) return emptyList()
        val ctx = StaticNgramStore.normalizeKey(contextKey, langCode).toByteArray(Charsets.UTF_8)
        val start = lowerBoundContext(ctx)
        if (start >= entryCount) return emptyList()
        val results = ArrayList<BigramScore>(limit * 2)
        var i = start
        val maxScan = (start + MAX_SCAN).coerceAtMost(entryCount)
        while (i < maxScan) {
            val match = synchronized(buffer) {
                val pos = indexOffset + i * ENTRY_BYTES
                val ctxOff = buffer.getInt(pos)
                val ctxLen = buffer.getShort(pos + 4).toInt() and 0xFFFF
                if (compareBytes(ctxOff, ctxLen, ctx) != 0) {
                    null
                } else {
                    val nxtOff = buffer.getInt(pos + 6)
                    val nxtLen = buffer.getShort(pos + 10).toInt() and 0xFFFF
                    val score = buffer.get(pos + 12).toInt() and 0xFF
                    BigramScore(readUtf8Locked(nxtOff, nxtLen), score)
                }
            } ?: break
            results += match
            i++
        }
        return results
            .sortedWith(compareByDescending<BigramScore> { it.score }.thenBy { it.nextWord })
            .take(limit)
    }

    private fun lowerBoundContext(ctx: ByteArray): Int {
        var lo = 0
        var hi = entryCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val cmp = synchronized(buffer) {
                val pos = indexOffset + mid * ENTRY_BYTES
                compareBytes(buffer.getInt(pos), buffer.getShort(pos + 4).toInt() and 0xFFFF, ctx)
            }
            if (cmp < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun comparePair(idx: Int, ctx: ByteArray, nxt: ByteArray): Int = synchronized(buffer) {
        val pos = indexOffset + idx * ENTRY_BYTES
        val cCmp = compareBytes(buffer.getInt(pos), buffer.getShort(pos + 4).toInt() and 0xFFFF, ctx)
        if (cCmp != 0) return cCmp
        return compareBytes(buffer.getInt(pos + 6), buffer.getShort(pos + 10).toInt() and 0xFFFF, nxt)
    }

    private fun compareBytes(relOff: Int, len: Int, target: ByteArray): Int {
        val absOff = stringPoolOffset + relOff
        val minLen = minOf(len, target.size)
        for (i in 0 until minLen) {
            val a = buffer.get(absOff + i).toInt() and 0xFF
            val b = target[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return len - target.size
    }

    private fun readUtf8Locked(relOff: Int, len: Int): String {
        val absOff = stringPoolOffset + relOff
        if (absOff < stringPoolOffset || len < 0 || absOff + len > stringPoolEnd) return ""
        val bytes = ByteArray(len)
        for (i in 0 until len) bytes[i] = buffer.get(absOff + i)
        return String(bytes, Charsets.UTF_8)
    }

    companion object {
        const val MAGIC: Int = 0x314E5754 // "TWN1" LE
        const val VERSION: Int = 1
        private const val HEADER_BYTES = 24
        private const val ENTRY_BYTES = 16 // ctxOff:4, ctxLen:2, nxtOff:4, nxtLen:2, score:1, pad:3
        private const val MAX_SCAN = 256
        private const val MAX_ENTRIES = 250_000

        fun openOrNull(file: File, langCode: String): MappedNgramTable? {
            if (!file.isFile) return null
            return runCatching {
                val length = file.length()
                if (length < HEADER_BYTES || length > Int.MAX_VALUE.toLong()) return null
                val mapped = RandomAccessFile(file, "r").use { raf ->
                    raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, length)
                }
                mapped.order(ByteOrder.LITTLE_ENDIAN)
                if (mapped.getInt(0) != MAGIC || mapped.getInt(4) != VERSION) return null
                val count = mapped.getInt(8)
                val indexOffset = mapped.getInt(12)
                val poolOffset = mapped.getInt(16)
                val poolLength = mapped.getInt(20)
                if (count < 0 || count > MAX_ENTRIES) return null
                if (indexOffset < HEADER_BYTES) return null
                if (poolOffset.toLong() < indexOffset.toLong() + count.toLong() * ENTRY_BYTES) return null
                if (poolLength < 0 || poolOffset.toLong() + poolLength.toLong() > length) return null
                MappedNgramTable(langCode, mapped, count, indexOffset, poolOffset, poolLength)
            }.getOrNull()
        }

        fun writeAtomically(
            destFile: File,
            rows: List<Triple<String, String, Int>>
        ): Boolean = runCatching {
            val parent = destFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()

            val sorted = rows
                .map { (ctx, nxt, score) ->
                    Triple(
                        ctx.toByteArray(Charsets.UTF_8),
                        nxt.toByteArray(Charsets.UTF_8),
                        score.coerceIn(1, 255)
                    )
                }
                .filter { it.first.size <= 0xFFFF && it.second.size <= 0xFFFF }
                .sortedWith { a, b ->
                    val c = compareUnsigned(a.first, b.first)
                    if (c != 0) c else compareUnsigned(a.second, b.second)
                }

            val count = sorted.size
            val indexOffset = HEADER_BYTES
            val poolOffset = indexOffset + count * ENTRY_BYTES
            val pool = ByteArrayOutputStream(count * 12)
            val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")

            val ctxOffsets = IntArray(count)
            val nxtOffsets = IntArray(count)
            for (i in sorted.indices) {
                ctxOffsets[i] = pool.size()
                pool.write(sorted[i].first)
                nxtOffsets[i] = pool.size()
                pool.write(sorted[i].second)
            }
            val poolBytes = pool.toByteArray()

            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpFile), 32 * 1024)).use { out ->
                fun writeLeInt(v: Int) {
                    out.write(v and 0xFF)
                    out.write((v ushr 8) and 0xFF)
                    out.write((v ushr 16) and 0xFF)
                    out.write((v ushr 24) and 0xFF)
                }
                fun writeLeShort(v: Int) {
                    out.write(v and 0xFF)
                    out.write((v ushr 8) and 0xFF)
                }
                writeLeInt(MAGIC)
                writeLeInt(VERSION)
                writeLeInt(count)
                writeLeInt(indexOffset)
                writeLeInt(poolOffset)
                writeLeInt(poolBytes.size)
                for (i in sorted.indices) {
                    writeLeInt(ctxOffsets[i])
                    writeLeShort(sorted[i].first.size)
                    writeLeInt(nxtOffsets[i])
                    writeLeShort(sorted[i].second.size)
                    out.write(sorted[i].third)
                    out.write(0)
                    out.write(0)
                    out.write(0)
                }
                out.write(poolBytes)
                out.flush()
            }
            if (destFile.exists()) destFile.delete()
            tmpFile.renameTo(destFile) || run {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
                true
            }
        }.getOrDefault(false)

        private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
            val minLen = minOf(a.size, b.size)
            for (i in 0 until minLen) {
                val av = a[i].toInt() and 0xFF
                val bv = b[i].toInt() and 0xFF
                if (av != bv) return av - bv
            }
            return a.size - b.size
        }
    }
}
