package com.moodify.player.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogParsersTest {
    @Test
    fun jamendoParsesTracksAndSkipsStreamless() {
        val body =
            """
            {"results":[
              {"id":123,"name":"Song A","artist_name":"Artist A","album_name":"Album A",
               "album_id":9,"duration":201,"audio":"https://example.test/a.mp3",
               "image":"https://example.test/img.jpg?width=300"},
              {"id":124,"name":"No Stream","artist_name":"Artist B","duration":180}
            ]}
            """.trimIndent()
        val tracks = CatalogParsers.parseJamendo(body)
        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertEquals(CatalogSource.JAMENDO, track.source)
        assertEquals("123", track.id)
        assertEquals("jamendo:123", track.cacheKey)
        assertEquals("Song A", track.title)
        assertEquals("Artist A", track.artist)
        assertEquals(201, track.durationSec)
        assertEquals("https://example.test/a.mp3", track.streamUrl)
        assertTrue(track.artworkUrl.contains("width=600"))
    }

    @Test
    fun iTunesParsesPreviewAndArtworkUpgrade() {
        val body =
            """
            {"resultCount":1,"results":[
              {"trackId":456,"trackName":"Song B","artistName":"Artist B",
               "collectionName":"Album B","collectionId":77,
               "artworkUrl100":"https://example.test/100x100bb.jpg",
               "trackTimeMillis":215000,"previewUrl":"https://example.test/p.m4a",
               "trackExplicitness":"explicit"}]}
            """.trimIndent()
        val track = CatalogParsers.parseITunes(body).single()
        assertEquals(CatalogSource.ITUNES, track.source)
        assertEquals("456", track.id)
        assertEquals(215, track.durationSec)
        assertEquals("https://example.test/p.m4a", track.streamUrl)
        assertEquals("https://example.test/600x600bb.jpg", track.artworkUrl)
        assertTrue(track.explicit)
    }

    @Test
    fun musicBrainzParsesMetadataOnly() {
        val body =
            """
            {"recordings":[
              {"id":"mb-1","title":"Song C","length":189000,
               "artist-credit":[{"name":"Artist C"}],
               "releases":[{"id":"rel-1","title":"Album C"}]},
              {"id":"","title":"Broken"}
            ]}
            """.trimIndent()
        val tracks = CatalogParsers.parseMusicBrainz(body)
        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertEquals(CatalogSource.MUSICBRAINZ, track.source)
        assertEquals("Artist C", track.artist)
        assertEquals("Album C", track.album)
        assertEquals("rel-1", track.albumId)
        assertEquals(189, track.durationSec)
        assertEquals("", track.streamUrl)
        assertFalse(track.explicit)
    }

    @Test
    fun radioBrowserParsesStationsAndSkipsBroken() {
        val body =
            """
            [
              {"stationuuid":"uuid-1","name":"Jazz FM","url_resolved":"https://example.test/jazz",
               "url":"https://example.test/jazz-alt","country":"United Kingdom",
               "tags":"jazz,smooth","favicon":"https://example.test/jazz.png"},
              {"stationuuid":"uuid-2","name":"Fallback","url_resolved":"",
               "url":"http://example.test:8000/live","country":"","tags":"rock"},
              {"stationuuid":"uuid-3","name":"Dead","url_resolved":"","url":""}
            ]
            """.trimIndent()
        val tracks = CatalogParsers.parseRadioBrowser(body)
        assertEquals(2, tracks.size)
        val track = tracks.first()
        assertEquals(CatalogSource.RADIOBROWSER, track.source)
        assertEquals("uuid-1", track.id)
        assertEquals("radiobrowser:uuid-1", track.cacheKey)
        assertEquals("United Kingdom", track.artist)
        assertEquals(0, track.durationSec)
        assertEquals("https://example.test/jazz", track.streamUrl)
        assertEquals("rock", tracks[1].artist)
        assertEquals("http://example.test:8000/live", tracks[1].streamUrl)
    }

    @Test
    fun malformedBodiesYieldEmptyLists() {
        assertTrue(CatalogParsers.parseJamendo("not json").isEmpty())
        assertTrue(CatalogParsers.parseITunes("{}").isEmpty())
        assertTrue(CatalogParsers.parseMusicBrainz("[]").isEmpty())
    }
}
