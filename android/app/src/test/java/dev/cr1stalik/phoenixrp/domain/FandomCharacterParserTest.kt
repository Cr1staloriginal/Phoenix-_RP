package dev.cr1stalik.phoenixrp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FandomCharacterParserTest {
    @Test
    fun extractsCharacterSectionsFromMediaWikiText() {
        val article = ImportedReference(
            title = "Aster",
            sourceUrl = "https://example.fandom.com/wiki/Aster",
            text = """
                Aster is a fictional explorer known for her curiosity.
                == Personality ==
                She is thoughtful, brave and loyal to her friends.
                == Appearance ==
                She wears a blue coat and carries a small compass.
                == Biography ==
                Aster grew up in a coastal village and became an explorer.
                == Voice ==
                She speaks calmly and chooses her words carefully.
            """.trimIndent()
        )

        val character = FandomCharacterParser.parse(article)

        assertEquals("Aster", character.name)
        assertTrue(character.description.contains("curiosity"))
        assertTrue(character.description.contains("thoughtful"))
        assertTrue(character.appearance.contains("blue coat"))
        assertTrue(character.background.contains("coastal village"))
        assertTrue(character.speechStyle.contains("calmly"))
        assertTrue(character.background.contains(article.sourceUrl))
    }

    @Test
    fun cleansWikitextLinksTemplatesAndFormatting() {
        val article = ImportedReference(
            title = "Lumi",
            sourceUrl = "https://example.fandom.com/wiki/Lumi",
            text = """
                {{Character infobox|name=Lumi}}
                Lumi is a curious forest guardian.
                == Personality ==
                '''Lumi''' is kind and [[brave|courageous]], but cautious.
                == Appearance ==
                She wears a {{color|blue}} cloak.
                == Biography ==
                Lumi was raised in a quiet forest village.
            """.trimIndent()
        )

        val character = FandomCharacterParser.parse(article)

        assertTrue(character.description.contains("Lumi is a curious forest guardian"))
        assertTrue(character.description.contains("courageous"))
        assertTrue(character.description.contains("kind"))
        assertTrue(character.appearance.contains("cloak"))
        assertTrue(character.background.contains("quiet forest village"))
        assertTrue(!character.description.contains("{{"))
    }

    @Test
    fun preservesArticleWhenNoRecognizedSectionsExist() {
        val article = ImportedReference(
            "Unknown",
            "https://example.fandom.com/wiki/Unknown",
            "This is a sufficiently long article about a fictional character. " +
                "It contains general information but no recognized section headings."
        )

        val character = FandomCharacterParser.parse(article)

        assertTrue(character.description.contains("general information"))
        assertTrue(character.background.contains(article.sourceUrl))
        assertTrue(character.opening.isNotBlank())
    }
}
