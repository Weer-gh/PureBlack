package studio.pureblack.library

import studio.pureblack.localized

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class FlacInfo(val rate: Int, val bits: Int, val channels: Int, val samples: Long,
                    val tags: Map<String, String>, val cover: ByteArray?)

object Flac {
    private const val MAX_PICTURE = 8 * 1024 * 1024

    fun read(source: InputStream): FlacInfo {
        val input = DataInputStream(source.buffered())
        require(input.readInt() == 0x664c6143) { localized("Missing FLAC signature", "Нет сигнатуры FLAC") }
        var stream: Long? = null
        val tags = mutableMapOf<String, String>()
        var cover: ByteArray? = null
        var front = false
        var metadataSize = 0
        do {
            val header = input.readUnsignedByte()
            val type = header and 127
            val size = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            metadataSize += 4 + size
            require(metadataSize <= 64 * 1024 * 1024)
            require(stream != null || type == 0)
            when {
                type == 0 -> {
                    require(size == 34 && stream == null)
                    val bytes = ByteArray(34).also(input::readFully)
                    stream = ByteBuffer.wrap(bytes, 10, 8).long
                }
                type == 4 && size <= 1024 * 1024 -> {
                    val block = ByteBuffer.wrap(ByteArray(size).also(input::readFully)).order(ByteOrder.LITTLE_ENDIAN)
                    runCatching {
                        val vendor = block.int
                        require(vendor in 0..block.remaining())
                        block.position(block.position() + vendor)
                        val count = block.int
                        require(count in 0..16000)
                        repeat(count) {
                            val length = block.int
                            require(length in 0..block.remaining())
                            val field = ByteArray(length).also(block::get).toString(Charsets.UTF_8)
                            val key = field.substringBefore('=').uppercase(Locale.ROOT)
                            val value = field.substringAfter('=', "").trim()
                            if (value.isNotEmpty()) tags.putIfAbsent(key, value)
                        }
                    }
                }
                type == 6 && size <= MAX_PICTURE && !front -> {
                    val bytes = ByteArray(size).also(input::readFully)
                    runCatching {
                        val picture = DataInputStream(ByteArrayInputStream(bytes))
                        val kind = picture.readInt()
                        repeat(2) { val length = picture.readInt(); require(length in 0..picture.available()); picture.skipBytes(length) }
                        repeat(4) { picture.readInt() }
                        val length = picture.readInt()
                        require(length in 1..picture.available())
                        if (kind == 3 || cover == null) {
                            cover = ByteArray(length).also(picture::readFully)
                            front = kind == 3
                        }
                    }
                }
                else -> {
                    var remaining = size
                    while (remaining > 0) {
                        val skipped = input.skipBytes(remaining)
                        if (skipped == 0) input.readUnsignedByte()
                        remaining -= skipped.coerceAtLeast(1)
                    }
                }
            }
        } while (header and 128 == 0)
        val value = requireNotNull(stream)
        val rate = (value ushr 44).toInt()
        require(rate > 0)
        return FlacInfo(rate, ((value ushr 36) and 31).toInt() + 1, ((value ushr 41) and 7).toInt() + 1,
            value and 0xfffffffffL, tags, cover)
    }
}

