// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import java.io.File
import java.io.RandomAccessFile

internal object WavHeaderUtil {
    const val HEADER_BYTES = 44
    const val SAMPLE_RATE = 16_000
    const val PCM_BYTES_PER_SECOND = SAMPLE_RATE * 2L

    fun buildHeader(pcmBytes: Long): ByteArray {
        val totalDataLen = pcmBytes + 36
        val byteRate = SAMPLE_RATE * 1 * 16 / 8
        val header = ByteArray(HEADER_BYTES)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, totalDataLen.toInt())
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)
        writeShortLE(header, 20, 1)
        writeShortLE(header, 22, 1)
        writeIntLE(header, 24, SAMPLE_RATE)
        writeIntLE(header, 28, byteRate)
        writeShortLE(header, 32, 2)
        writeShortLE(header, 34, 16)
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, pcmBytes.toInt())
        return header
    }

    fun writeWavHeader(raf: RandomAccessFile, pcmBytes: Long) {
        raf.seek(0)
        raf.write(buildHeader(pcmBytes))
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((v shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v shr 8) and 0xFF).toByte()
    }
}

/**
 * Splits long 16 kHz mono WAV recordings into clean standalone WAV chunk files
 * so cloud APIs and batch decoders process unlimited-length speech reliably.
 */
internal object WavChunker {
    fun splitIfNeeded(
        wavFile: File,
        maxChunkSeconds: Int = 45,
        overlapSeconds: Int = 0
    ): List<File> {
        val safeChunkSec = maxChunkSeconds.coerceAtLeast(2)
        val safeOverlapSec = overlapSeconds.coerceIn(0, safeChunkSec / 3)
        val maxPcmBytes = safeChunkSec * WavHeaderUtil.PCM_BYTES_PER_SECOND
        val overlapBytes = safeOverlapSec * WavHeaderUtil.PCM_BYTES_PER_SECOND
        val strideBytes = (maxPcmBytes - overlapBytes).coerceAtLeast(WavHeaderUtil.PCM_BYTES_PER_SECOND)
        val fileLen = wavFile.length()
        if (fileLen <= WavHeaderUtil.HEADER_BYTES) return listOf(wavFile)
        val totalPcmBytes = fileLen - WavHeaderUtil.HEADER_BYTES
        if (totalPcmBytes <= maxPcmBytes) return listOf(wavFile)

        val chunks = mutableListOf<File>()
        try {
            RandomAccessFile(wavFile, "r").use { src ->
                var offset = 0L
                val buffer = ByteArray(16_384)
                while (offset < totalPcmBytes) {
                    val partSize = minOf(totalPcmBytes - offset, maxPcmBytes)
                    val part = File.createTempFile("tapwing_cloud_chunk_", ".wav", wavFile.parentFile)
                    chunks += part
                    src.seek(WavHeaderUtil.HEADER_BYTES.toLong() + offset)
                    RandomAccessFile(part, "rw").use { dst ->
                        dst.write(WavHeaderUtil.buildHeader(partSize))
                        var leftInPart = partSize
                        while (leftInPart > 0) {
                            val toRead = minOf(leftInPart, buffer.size.toLong()).toInt()
                            src.readFully(buffer, 0, toRead)
                            dst.write(buffer, 0, toRead)
                            leftInPart -= toRead
                        }
                    }
                    if (offset + partSize >= totalPcmBytes) break
                    offset += strideBytes
                }
            }
            return chunks
        } catch (ex: Exception) {
            chunks.forEach { it.delete() }
            throw ex
        }
    }
}
