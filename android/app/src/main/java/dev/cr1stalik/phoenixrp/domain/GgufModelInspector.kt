package dev.cr1stalik.phoenixrp.domain

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInfo(val isGguf: Boolean, val sizeBytes: Long, val warning: String?)

object GgufModelInspector {
    private const val MIN_HEADER_SIZE = 24L

    fun inspect(file: File): GgufInfo {
        if (!file.isFile || file.length() < MIN_HEADER_SIZE) {
            return GgufInfo(false, file.length(), "Файл слишком мал для корректного заголовка GGUF.")
        }
        val header = ByteArray(MIN_HEADER_SIZE.toInt())
        val readOk = runCatching {
            file.inputStream().use { input ->
                var offset = 0
                while (offset < header.size) {
                    val count = input.read(header, offset, header.size - offset)
                    if (count < 0) return@use false
                    offset += count
                }
                true
            }
        }.getOrDefault(false)
        if (!readOk || !header.copyOfRange(0, 4).contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
            return GgufInfo(false, file.length(), "Файл не прошёл проверку сигнатуры GGUF.")
        }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4)
        val version = buffer.int.toLong() and 0xffffffffL
        val tensorCount = buffer.long
        val metadataCount = buffer.long
        if (version !in 2L..3L) {
            return GgufInfo(false, file.length(), "Неподдерживаемая версия заголовка GGUF: $version.")
        }
        if (tensorCount <= 0L || metadataCount <= 0L) {
            return GgufInfo(false, file.length(), "В заголовке GGUF отсутствуют тензоры или метаданные.")
        }
        val warning = if (file.length() > 2_000_000_000L) {
            "Большая модель: проверь свободное место и оперативную память устройства."
        } else null
        return GgufInfo(true, file.length(), warning)
    }
}
