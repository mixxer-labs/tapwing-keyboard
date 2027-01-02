// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Zero-Dalvik-heap, memory-mapped read-only binary dictionary (`TWDICT1`).
 *
 * File layout (little-endian):
 * - `[0..3]`   magic `0x31445754` ("TWD1")
 * - `[4..7]`   version `1`
 * - `[8..11]`  entryCount (N)
 * - `[12..15]` indexOffset (array of N * 12 bytes: lowerOff:Int, lowerLen:Int, freq:Int)
 * - `[16..19]` canonicalOffset (array of N * 8 bytes: canonOff:Int, canonLen:Int; len==0 means same as lower)
 * - `[20..23]` stringPoolOffset
 * - `[24..27]` stringPoolLength
 *
 * Entries are sorted by unsigned UTF-8 bytes of `lower`, enabling O(log N) binary search
 * for exact lookups and O(log N + K) prefix scans directly against the OS page cache.
 */
class MappedDictionaryPack internal constructor(
    val locale: String,
    private val buffer: ByteBuffer,
    val entryCount: Int,
    private val indexOffset: Int,
    private val canonicalOffset: Int,
    private val stringPoolOffset: Int,
    private val stringPoolLength: Int
) {
    private val stringPoolEnd: Int = stringPoolOffset + stringPoolLength

    fun contains(word: String): Boolean {
        val key = BundledDictionaryLoader.normalizeKey(word, locale)
        return findExactIndex(key.toByteArray(Charsets.UTF_8)) >= 0
    }

    fun frequencyOf(lowerWord: String): Int {
        val idx = findExactIndex(lowerWord.toByteArray(Charsets.UTF_8))
        if (idx < 0) return 0
        return synchronized(buffer) {
            buffer.getInt(indexOffset + idx * ENTRY_BYTES + 8)
        }
    }

    fun canonicalOf(word: String): String {
        val key = BundledDictionaryLoader.normalizeKey(word, locale)
        val idx = findExactIndex(key.toByteArray(Charsets.UTF_8))
        if (idx < 0) return word
        return readCanonicalAt(idx, fallback = key)
    }

    fun prefixMatches(lowerPrefix: String, limit: Int): List<String> {
        if (limit <= 0 || lowerPrefix.isEmpty() || entryCount <= 0) return emptyList()
        val prefixBytes = lowerPrefix.toByteArray(Charsets.UTF_8)
        val start = lowerBound(prefixBytes)
        if (start >= entryCount) return emptyList()
        val hits = ArrayList<Pair<String, Int>>(limit * 2)
        var i = start
        val maxScan = (start + MAX_PREFIX_SCAN).coerceAtMost(entryCount)
        while (i < maxScan) {
            val (off, len, freq) = readIndexEntry(i)
            if (!startsWith(off, len, prefixBytes)) break
            if (len > prefixBytes.size) {
                hits += readCanonicalAt(i, fallback = readUtf8(off, len)) to freq
            }
            i++
        }
        if (hits.size <= 1) return hits.map { it.first }
        return hits.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /**
     * Streams `(lowerWord, freq)` entries for one-shot trie construction without retaining
     * permanent Java maps on the Dalvik heap.
     */
    fun topEntriesByFrequency(limit: Int): List<Pair<String, Int>> {
        if (limit <= 0 || entryCount <= 0) return emptyList()
        val takeCount = minOf(limit, entryCount)
        val out = ArrayList<Pair<String, Int>>(takeCount)
        // Min-heap of size takeCount storing (freq, idx) to avoid loading all UTF-8 strings upfront.
        val heap = java.util.PriorityQueue<Long>(takeCount + 1)
        synchronized(buffer) {
            for (i in 0 until entryCount) {
                val freq = buffer.getInt(indexOffset + i * ENTRY_BYTES + 8)
                val packed = (freq.toLong() shl 32) or (i.toLong() and 0xFFFFFFFFL)
                if (heap.size < takeCount) {
                    heap.offer(packed)
                } else {
                    val minVal = heap.peek()
                    if (minVal != null && packed > minVal) {
                        heap.poll()
                        heap.offer(packed)
                    }
                }
            }
            val selected = ArrayList<Long>(heap)
            selected.sortDescending()
            for (packed in selected) {
                val idx = (packed and 0xFFFFFFFFL).toInt()
                val freq = (packed ushr 32).toInt()
                val pos = indexOffset + idx * ENTRY_BYTES
                val off = buffer.getInt(pos)
                val len = buffer.getInt(pos + 4)
                out += readUtf8Locked(off, len) to freq
            }
        }
        return out
    }

    private fun readIndexEntry(idx: Int): Triple<Int, Int, Int> = synchronized(buffer) {
        val pos = indexOffset + idx * ENTRY_BYTES
        Triple(buffer.getInt(pos), buffer.getInt(pos + 4), buffer.getInt(pos + 8))
    }

    private fun readCanonicalAt(idx: Int, fallback: String): String = synchronized(buffer) {
        val pos = canonicalOffset + idx * CANON_BYTES
        val off = buffer.getInt(pos)
        val len = buffer.getInt(pos + 4)
        if (len <= 0) fallback else readUtf8Locked(off, len)
    }

    private fun readUtf8(relOff: Int, len: Int): String = synchronized(buffer) {
        readUtf8Locked(relOff, len)
    }

    private fun readUtf8Locked(relOff: Int, len: Int): String {
        val absOff = stringPoolOffset + relOff
        if (absOff < stringPoolOffset || len < 0 || absOff + len > stringPoolEnd) return ""
        val bytes = ByteArray(len)
        for (i in 0 until len) bytes[i] = buffer.get(absOff + i)
        return String(bytes, Charsets.UTF_8)
    }

    private fun findExactIndex(keyBytes: ByteArray): Int {
        var lo = 0
        var hi = entryCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareEntry(mid, keyBytes)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    private fun lowerBound(prefixBytes: ByteArray): Int {
        var lo = 0
        var hi = entryCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareEntry(mid, prefixBytes) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun compareEntry(idx: Int, keyBytes: ByteArray): Int = synchronized(buffer) {
        val pos = indexOffset + idx * ENTRY_BYTES
        val absOff = stringPoolOffset + buffer.getInt(pos)
        val len = buffer.getInt(pos + 4)
        val minLen = minOf(len, keyBytes.size)
        for (i in 0 until minLen) {
            val a = buffer.get(absOff + i).toInt() and 0xFF
            val b = keyBytes[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return len - keyBytes.size
    }

    private fun startsWith(relOff: Int, len: Int, prefixBytes: ByteArray): Boolean = synchronized(buffer) {
        if (len < prefixBytes.size) return false
        val absOff = stringPoolOffset + relOff
        if (absOff < stringPoolOffset || absOff + prefixBytes.size > stringPoolEnd) return false
        for (i in prefixBytes.indices) {
            val a = buffer.get(absOff + i).toInt() and 0xFF
            val b = prefixBytes[i].toInt() and 0xFF
            if (a != b) return false
        }
        return true
    }

    companion object {
        const val MAGIC: Int = 0x31445754 // "TWD1" LE
        const val VERSION: Int = 1
        private const val HEADER_BYTES = 28
        private const val ENTRY_BYTES = 12
        private const val CANON_BYTES = 8
        private const val MAX_PREFIX_SCAN = 512
        private const val MAX_ALLOWED_ENTRIES = 500_000

        /**
         * Opens a memory-mapped dictionary pack. Returns `null` if the file does not exist,
         * is truncated, has a corrupt magic/version header, or fails bounds checks.
         */
        fun openOrNull(file: File, locale: String): MappedDictionaryPack? {
            if (!file.isFile) return null
            return runCatching {
                val length = file.length()
                if (length < HEADER_BYTES || length > Int.MAX_VALUE.toLong()) return null
                val mapped = RandomAccessFile(file, "r").use { raf ->
                    raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, length)
                }
                mapped.order(ByteOrder.LITTLE_ENDIAN)
                if (mapped.getInt(0) != MAGIC || mapped.getInt(4) != VERSION) return null
                val entryCount = mapped.getInt(8)
                val indexOffset = mapped.getInt(12)
                val canonicalOffset = mapped.getInt(16)
                val stringPoolOffset = mapped.getInt(20)
                val stringPoolLength = mapped.getInt(24)

                if (entryCount < 0 || entryCount > MAX_ALLOWED_ENTRIES) return null
                val indexBytes = entryCount.toLong() * ENTRY_BYTES
                val canonBytes = entryCount.toLong() * CANON_BYTES
                if (indexOffset < HEADER_BYTES) return null
                if (canonicalOffset.toLong() < indexOffset.toLong() + indexBytes) return null
                if (stringPoolOffset.toLong() < canonicalOffset.toLong() + canonBytes) return null
                if (stringPoolLength < 0) return null
                if (stringPoolOffset.toLong() + stringPoolLength.toLong() > length) return null

                // Validate sample boundary indices eagerly so corrupt files fail closed on open.
                if (entryCount > 0) {
                    val lastPos = indexOffset + (entryCount - 1) * ENTRY_BYTES
                    val lastOff = mapped.getInt(lastPos)
                    val lastLen = mapped.getInt(lastPos + 4)
                    if (lastOff < 0 || lastLen < 0 || lastOff.toLong() + lastLen.toLong() > stringPoolLength.toLong()) {
                        return null
                    }
                }
                MappedDictionaryPack(
                    locale = locale,
                    buffer = mapped,
                    entryCount = entryCount,
                    indexOffset = indexOffset,
                    canonicalOffset = canonicalOffset,
                    stringPoolOffset = stringPoolOffset,
                    stringPoolLength = stringPoolLength
                )
            }.getOrNull()
        }

        /**
         * Compiles `(lowerWord -> (canonicalWord, frequency))` into an atomic `.twdict` file.
         */
        fun writeAtomically(
            destFile: File,
            entries: Map<String, Pair<String, Int>>
        ): Boolean = runCatching {
            val parent = destFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()

            val sorted = entries.entries
                .map { (lower, pair) ->
                    Triple(lower.toByteArray(Charsets.UTF_8), pair.first, pair.second)
                }
                .sortedWith { a, b -> compareUnsigned(a.first, b.first) }

            val entryCount = sorted.size
            val indexOffset = HEADER_BYTES
            val canonicalOffset = indexOffset + entryCount * ENTRY_BYTES
            val stringPoolOffset = canonicalOffset + entryCount * CANON_BYTES

            val poolStream = java.io.ByteArrayOutputStream(entryCount * 10)
            val indexTable = IntArray(entryCount * 3)
            val canonTable = IntArray(entryCount * 2)

            for (i in sorted.indices) {
                val (lowerBytes, canonical, freq) = sorted[i]
                val lowerOff = poolStream.size()
                poolStream.write(lowerBytes)
                indexTable[i * 3] = lowerOff
                indexTable[i * 3 + 1] = lowerBytes.size
                indexTable[i * 3 + 2] = freq

                val canonBytes = canonical.toByteArray(Charsets.UTF_8)
                if (!canonBytes.contentEquals(lowerBytes)) {
                    canonTable[i * 2] = poolStream.size()
                    canonTable[i * 2 + 1] = canonBytes.size
                    poolStream.write(canonBytes)
                }
            }
            val poolBytes = poolStream.toByteArray()
            val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpFile), 32 * 1024)).use { out ->
                fun writeLeInt(v: Int) {
                    out.write(v and 0xFF)
                    out.write((v ushr 8) and 0xFF)
                    out.write((v ushr 16) and 0xFF)
                    out.write((v ushr 24) and 0xFF)
                }
                writeLeInt(MAGIC)
                writeLeInt(VERSION)
                writeLeInt(entryCount)
                writeLeInt(indexOffset)
                writeLeInt(canonicalOffset)
                writeLeInt(stringPoolOffset)
                writeLeInt(poolBytes.size)
                for (v in indexTable) writeLeInt(v)
                for (v in canonTable) writeLeInt(v)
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
