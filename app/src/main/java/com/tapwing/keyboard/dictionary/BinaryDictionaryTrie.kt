// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.text.Normalizer
import java.util.zip.GZIPInputStream

/**
 * Compact read-only sorted binary dictionary (`TWDT` v1) backed by a [ByteBuffer]
 * (typically a memory-mapped [java.nio.MappedByteBuffer] via [FileChannel.map]).
 *
 * Layout (little-endian):
 * - Header (16 bytes): magic `"TWDT"`, uint16 `version` (1), uint16 `flags` (0),
 *   int32 `entryCount`, int32 `stringPoolOffset`.
 * - Entry table (`entryCount * 12` bytes, sorted by unsigned UTF-8 byte order of lowercase key):
 *   int32 `keyOffset` (relative to `stringPoolOffset`),
 *   uint16 `keyLen`,
 *   uint16 `canonLen` (0 = identical to lowercase key; >0 = canonical UTF-8 follows key bytes),
 *   int32 `freq`.
 * - String pool: concatenated UTF-8 key (and optional canonical) byte slices.
 *
 * Eliminates parsing TSV lines into large heap `HashMap`s and provides O(log N) exact lookup
 * plus fast range-based prefix matching.
 */
class BinaryDictionaryTrie private constructor(
    val langCode: String,
    private val buffer: ByteBuffer?,
    val size: Int,
    private val stringPoolOffset: Int
) {
    val isEmpty: Boolean
        get() = size == 0 || buffer == null

    fun contains(word: String): Boolean = findIndex(word) >= 0

    fun frequencyOf(word: String): Int {
        val buf = buffer ?: return 0
        val idx = findIndex(word)
        if (idx < 0) return 0
        return buf.getInt(HEADER_SIZE + idx * ENTRY_SIZE + 8)
    }

    fun canonicalOf(word: String): String? {
        val buf = buffer ?: return null
        val idx = findIndex(word)
        if (idx < 0) return null
        return readCanonicalAt(buf, idx)
    }

    fun prefixMatches(prefix: String, limit: Int = 6): List<String> {
        val buf = buffer ?: return emptyList()
        if (limit <= 0 || size == 0) return emptyList()
        val norm = BundledDictionaryLoader.normalizeKey(prefix, langCode)
        if (norm.isEmpty()) return emptyList()
        val prefixBytes = norm.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = size - 1
        var firstIdx = size
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareKeyAt(buf, mid, prefixBytes)
            if (cmp >= 0) {
                firstIdx = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        if (firstIdx >= size) return emptyList()

        val scored = ArrayList<Pair<String, Int>>(limit * 4)
        var i = firstIdx
        while (i < size && scored.size < MAX_PREFIX_SCAN) {
            if (!startsWithKeyAt(buf, i, prefixBytes)) break
            val freq = buf.getInt(HEADER_SIZE + i * ENTRY_SIZE + 8)
            val canon = readCanonicalAt(buf, i)
            if (!canon.equals(norm, ignoreCase = true)) {
                scored += canon to freq
            }
            i++
        }
        scored.sortByDescending { it.second }
        return scored.take(limit).map { it.first }
    }

    private fun findIndex(word: String): Int {
        val buf = buffer ?: return -1
        if (size == 0) return -1
        val norm = BundledDictionaryLoader.normalizeKey(word, langCode)
        if (norm.isEmpty()) return -1
        val target = norm.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareKeyAt(buf, mid, target)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    private fun compareKeyAt(buf: ByteBuffer, idx: Int, target: ByteArray): Int {
        val entryOff = HEADER_SIZE + idx * ENTRY_SIZE
        val keyOff = stringPoolOffset + buf.getInt(entryOff)
        val keyLen = buf.getShort(entryOff + 4).toInt() and 0xFFFF
        val minLen = minOf(keyLen, target.size)
        for (i in 0 until minLen) {
            val a = buf.get(keyOff + i).toInt() and 0xFF
            val b = target[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return keyLen - target.size
    }

    private fun startsWithKeyAt(buf: ByteBuffer, idx: Int, prefix: ByteArray): Boolean {
        val entryOff = HEADER_SIZE + idx * ENTRY_SIZE
        val keyOff = stringPoolOffset + buf.getInt(entryOff)
        val keyLen = buf.getShort(entryOff + 4).toInt() and 0xFFFF
        if (keyLen < prefix.size) return false
        for (i in prefix.indices) {
            if (buf.get(keyOff + i) != prefix[i]) return false
        }
        return true
    }

    private fun readCanonicalAt(buf: ByteBuffer, idx: Int): String {
        val entryOff = HEADER_SIZE + idx * ENTRY_SIZE
        val keyOff = stringPoolOffset + buf.getInt(entryOff)
        val keyLen = buf.getShort(entryOff + 4).toInt() and 0xFFFF
        val canonLen = buf.getShort(entryOff + 6).toInt() and 0xFFFF
        return if (canonLen == 0) {
            val bytes = ByteArray(keyLen)
            for (i in 0 until keyLen) bytes[i] = buf.get(keyOff + i)
            String(bytes, Charsets.UTF_8)
        } else {
            val canonOff = keyOff + keyLen
            val bytes = ByteArray(canonLen)
            for (i in 0 until canonLen) bytes[i] = buf.get(canonOff + i)
            String(bytes, Charsets.UTF_8)
        }
    }

    companion object {
        private val MAGIC = byteArrayOf('T'.code.toByte(), 'W'.code.toByte(), 'D'.code.toByte(), 'T'.code.toByte())
        private const val FORMAT_VERSION = 1
        private const val HEADER_SIZE = 16
        private const val ENTRY_SIZE = 12
        private const val MAX_ENTRIES = 250_000
        private const val MAX_PREFIX_SCAN = 256
        private const val MAX_DECOMPRESSED_BYTES = 24L * 1024L * 1024L

        fun empty(langCode: String): BinaryDictionaryTrie = BinaryDictionaryTrie(
            langCode = KeyboardLocales.baseLang(langCode),
            buffer = null,
            size = 0,
            stringPoolOffset = 0
        )

        fun encode(entries: List<Pair<String, Int>>, langCode: String): ByteArray {
            val baseLang = KeyboardLocales.baseLang(langCode)
            data class EncEntry(val keyBytes: ByteArray, val canonBytes: ByteArray?, val freq: Int)

            val dedup = LinkedHashMap<String, Pair<String, Int>>(entries.size)
            for ((rawWord, freq) in entries) {
                if (freq <= 0) continue
                val canon = Normalizer.normalize(rawWord.trim(), Normalizer.Form.NFC)
                if (canon.isEmpty()) continue
                val key = BundledDictionaryLoader.normalizeKey(canon, baseLang)
                val existing = dedup[key]
                if (existing == null || freq > existing.second) {
                    dedup[key] = canon to freq
                }
            }

            val encoded = dedup.entries.map { (key, pair) ->
                val keyBytes = key.toByteArray(Charsets.UTF_8)
                val canonBytes = if (pair.first == key) null else pair.first.toByteArray(Charsets.UTF_8)
                EncEntry(keyBytes, canonBytes, pair.second)
            }.sortedWith { a, b -> compareUnsigned(a.keyBytes, b.keyBytes) }

            val stringPool = ByteArrayOutputStream(encoded.size * 12)
            val offsets = IntArray(encoded.size)
            for (i in encoded.indices) {
                val e = encoded[i]
                offsets[i] = stringPool.size()
                stringPool.write(e.keyBytes)
                e.canonBytes?.let { stringPool.write(it) }
            }
            val poolBytes = stringPool.toByteArray()
            val poolOffset = HEADER_SIZE + encoded.size * ENTRY_SIZE
            val buf = ByteBuffer.allocate(poolOffset + poolBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.put(MAGIC)
            buf.putShort(FORMAT_VERSION.toShort())
            buf.putShort(0)
            buf.putInt(encoded.size)
            buf.putInt(poolOffset)
            for (i in encoded.indices) {
                val e = encoded[i]
                buf.putInt(offsets[i])
                buf.putShort(e.keyBytes.size.toShort())
                buf.putShort((e.canonBytes?.size ?: 0).toShort())
                buf.putInt(e.freq)
            }
            buf.put(poolBytes)
            return buf.array()
        }

        fun openBuffer(langCode: String, bytes: ByteArray): BinaryDictionaryTrie {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return validateAndWrap(langCode, buf)
        }

        fun openMappedFile(langCode: String, file: File): BinaryDictionaryTrie {
            val baseLang = KeyboardLocales.baseLang(langCode)
            if (!file.isFile || file.length() < HEADER_SIZE) return empty(baseLang)
            return try {
                RandomAccessFile(file, "r").use { raf ->
                    raf.channel.use { channel ->
                        val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
                        mapped.order(ByteOrder.LITTLE_ENDIAN)
                        validateAndWrap(baseLang, mapped)
                    }
                }
            } catch (_: IOException) {
                empty(baseLang)
            }
        }

        fun loadGzip(langCode: String, input: InputStream): BinaryDictionaryTrie {
            val baseLang = KeyboardLocales.baseLang(langCode)
            return try {
                GZIPInputStream(input).use { gzip ->
                    val out = ByteArrayOutputStream(256 * 1024)
                    val tmp = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = gzip.read(tmp)
                        if (read < 0) break
                        total += read
                        if (total > MAX_DECOMPRESSED_BYTES) return empty(baseLang)
                        out.write(tmp, 0, read)
                    }
                    openBuffer(baseLang, out.toByteArray())
                }
            } catch (_: IOException) {
                empty(baseLang)
            }
        }

        private fun validateAndWrap(langCode: String, buf: ByteBuffer): BinaryDictionaryTrie {
            val baseLang = KeyboardLocales.baseLang(langCode)
            val capacity = buf.capacity()
            if (capacity < HEADER_SIZE) return empty(baseLang)
            for (i in MAGIC.indices) {
                if (buf.get(i) != MAGIC[i]) return empty(baseLang)
            }
            val version = buf.getShort(4).toInt() and 0xFFFF
            if (version != FORMAT_VERSION) return empty(baseLang)
            val count = buf.getInt(8)
            val poolOffset = buf.getInt(12)
            if (count < 0 || count > MAX_ENTRIES) return empty(baseLang)
            val expectedPoolOffset = HEADER_SIZE.toLong() + count.toLong() * ENTRY_SIZE.toLong()
            if (poolOffset.toLong() != expectedPoolOffset || poolOffset > capacity) return empty(baseLang)
            return BinaryDictionaryTrie(
                langCode = baseLang,
                buffer = buf,
                size = count,
                stringPoolOffset = poolOffset
            )
        }

        private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
            val minLen = minOf(a.size, b.size)
            for (i in 0 until minLen) {
                val cmp = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (cmp != 0) return cmp
            }
            return a.size - b.size
        }
    }
}
