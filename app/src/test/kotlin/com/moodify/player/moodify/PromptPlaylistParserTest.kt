package com.moodify.player.moodify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptPlaylistParserTest {
    @Test
    fun parsesNumberedArtistTitleLines() {
        val text =
            """
            1. Miles Davis - So What
            2) John Coltrane - Giant Steps
            - Bill Evans - Waltz for Debby
            """.trimIndent()
        assertEquals(
            listOf(
                "Miles Davis" to "So What",
                "John Coltrane" to "Giant Steps",
                "Bill Evans" to "Waltz for Debby",
            ),
            PromptPlaylistParser.parsePicks(text),
        )
    }

    @Test
    fun stripsMarkdownQuotesAndSkipsNoise() {
        val text =
            """
            # Playlist for a rainy drive
            **Adele - Someone Like You**
            "Norah Jones - Come Away With Me"
            `Jack Johnson - Banana Pancakes`

            Sure! Here are some songs:
            """.trimIndent()
        val picks = PromptPlaylistParser.parsePicks(text)
        // Header and chatter without a separator become title-only
        // picks only when non-blank; markdown markers are stripped.
        assertEquals("Adele", picks[0].first)
        assertEquals("Someone Like You", picks[0].second)
        assertEquals("Norah Jones", picks[1].first)
        assertEquals("Jack Johnson", picks[2].first)
    }

    @Test
    fun dedupesCaseInsensitivelyAndCaps() {
        val text =
            (1..30).joinToString("\n") { if (it == 2) "artist - song" else "Artist - Song $it" } +
                "\nARTIST - SONG"
        val picks = PromptPlaylistParser.parsePicks(text, limit = 20)
        assertEquals(20, picks.size)
        assertEquals(1, picks.count { it.first.equals("artist", true) && it.second.equals("song", true) })
    }

    @Test
    fun artistTitleSplitOnFirstSeparatorOnly() {
        val picks = PromptPlaylistParser.parsePicks("Artist - Song - Remastered")
        assertEquals(listOf("Artist" to "Song - Remastered"), picks)
    }

    @Test
    fun emptyInputYieldsEmpty() {
        assertTrue(PromptPlaylistParser.parsePicks("").isEmpty())
        assertTrue(PromptPlaylistParser.parsePicks("   \n\n").isEmpty())
    }
}
