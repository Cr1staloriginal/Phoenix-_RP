package dev.cr1stalik.phoenixrp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ImportFoundationTest {
    private fun validHeader(): ByteArray = ByteBuffer.allocate(24)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(byteArrayOf(0x47, 0x47, 0x55, 0x46))
        .putInt(3)
        .putLong(1)
        .putLong(1)
        .array()

    @Test
    fun validGgufHeaderIsAccepted() {
        val file = File.createTempFile("phoenix-model", ".gguf")
        try {
            file.writeBytes(validHeader())
            assertTrue(GgufModelInspector.inspect(file).isGguf)
        } finally {
            file.delete()
        }
    }

    @Test
    fun invalidGgufMagicIsRejected() {
        val file = File.createTempFile("phoenix-model", ".gguf")
        try {
            file.writeBytes(ByteArray(24))
            assertFalse(GgufModelInspector.inspect(file).isGguf)
        } finally {
            file.delete()
        }
    }

    @Test
    fun invalidGgufVersionIsRejected() {
        val file = File.createTempFile("phoenix-model", ".gguf")
        try {
            file.writeBytes(validHeader().also { it[4] = 9 })
            assertFalse(GgufModelInspector.inspect(file).isGguf)
        } finally {
            file.delete()
        }
    }

    @Test
    fun encodedRussianFandomTitleIsDecodedBeforeApiRequest() {
        assertTrue(decodeFandomPageTitle("/wiki/%D0%9A%D0%B0%D0%B9%D0%BB_%D0%9A%D1%80%D0%B5%D0%B9%D0%BD") == "Кайл Крейн")
    }


    @Test
    fun localizedRussianFandomPathIsDecoded() {
        assertTrue(
            decodeFandomPageTitle("/ru/wiki/%D0%9A%D0%B0%D0%B9%D0%BB_%D0%9A%D1%80%D0%B5%D0%B9%D0%BD") ==
                "Кайл Крейн"
        )
    }

    @Test
    fun plusInFandomTitleIsNotConvertedToSpace() {
        assertTrue(decodeFandomPageTitle("/wiki/C%2B%2B") == "C++")
    }

    @Test
    fun fandomTextNeedsEnoughContentAndKeepsSource() {
        val result = FandomTextImporter.fromPastedText(
            "Lore",
            "https://example.fandom.com/wiki/Lore",
            "This is a sufficiently long copied article text that contains more than eighty characters for the importer."
        )
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().sourceUrl.startsWith("https://"))
    }
}
