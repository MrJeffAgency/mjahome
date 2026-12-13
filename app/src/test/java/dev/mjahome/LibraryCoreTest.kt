package dev.mjahome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCoreTest {
    @Test fun recognisesVideoExtensionsWhateverTheirCase() {
        assertEquals("video", LibraryCore.mediaKind("Movie.MKV"))
        assertEquals("video", LibraryCore.mediaKind("/storage/emulated/0/Movies/clip.mp4"))
        assertEquals("video", LibraryCore.mediaKind("Show.S01E02.webm"))
        assertNull(LibraryCore.mediaKind("cover.jpg"))
        assertNull(LibraryCore.mediaKind("song.flac"))
        assertNull(LibraryCore.mediaKind("notes"))
    }

    @Test fun givesBrowsersAVideoContentType() {
        assertEquals("video/x-matroska", LibraryCore.contentType("film.mkv"))
        assertEquals("video/mp4", LibraryCore.contentType("film.MP4"))
        assertEquals("application/octet-stream", LibraryCore.contentType("film.unknown"))
    }

    @Test fun readsTitlePipeUrlAndM3UStreams() {
        val streams = LibraryCore.parseStreams(
            """
            # My movie links
            Big Buck Bunny | https://example.com/movies/bunny.mp4
            Sintel | https://example.com/movies/sintel.mkv
            #EXTINF:-1 tvg-name="Tears of Steel",Tears of Steel (2012)
            https://example.com/tears.mp4
            https://example.com/plain/fallback-file.webm
            Broken | ftp://example.com/not-http.mp4
            Missing | not a url
            Duplicate | https://example.com/movies/bunny.mp4
            """.trimIndent(),
        )
        assertEquals(4, streams.size)
        assertEquals("Big Buck Bunny", streams[0].title)
        assertEquals("Tears of Steel (2012)", streams[2].title)
        assertEquals("fallback-file", streams[3].title)
        assertTrue(streams.none { it.url.contains("ftp:") })
        assertTrue(streams.none { it.url == "not a url" })
    }

    @Test fun extinfFallsBackToTvgNameAndSkipsBadUrls() {
        val streams = LibraryCore.parseStreams(
            """
            #EXTINF:-1 tvg-name="Named only"
            file:///sdcard/not-allowed.mp4
            #EXTINF:-1 tvg-name="Stream title"
            https://example.com/a.mp4
            #EXTINF:0,
            https://example.com/b.mp4
            """.trimIndent(),
        )
        assertEquals(2, streams.size)
        assertEquals("Stream title", streams[0].title)
        assertEquals("b", streams[1].title)
    }

    @Test fun takesMovieTitlesOutOfReleaseNames() {
        assertEquals("The Matrix", LibraryCore.titleFromFileName("The.Matrix.1999.1080p.BluRay.x264-GROUP.mkv"))
        assertEquals("Big Buck Bunny", LibraryCore.titleFromFileName("Big Buck Bunny (2008).mkv"))
        assertEquals("Sintel", LibraryCore.titleFromFileName("Sintel (2010).mp4"))
        assertEquals("Movie Name", LibraryCore.titleFromFileName("Movie_Name_2020_WEB-DL.mkv"))
        assertEquals("Some Film", LibraryCore.titleFromFileName("Some.Film.2021.2160p.HDR.mkv"))
        assertEquals("Director's Cut (Remastered)", LibraryCore.titleFromFileName("Director's Cut (Remastered).mp4"))
        assertEquals("1920x1080", LibraryCore.titleFromFileName("1920x1080.mp4"))
    }

    @Test fun recognisesEpisodeNamesInSeveralStyles() {
        assertEquals(LibraryCore.Episode("Nature Docs", 1, 2), LibraryCore.episodeFromFileName("Nature.Docs.S01E02.1080p.mkv"))
        assertEquals(LibraryCore.Episode("Show Name", 3, 12), LibraryCore.episodeFromFileName("Show Name - 3x12 - Title.mp4"))
        assertEquals(LibraryCore.Episode("Another Show", 2, 7), LibraryCore.episodeFromFileName("Another Show Season 2 Episode 7.mkv"))
        assertEquals(LibraryCore.Episode("", 1, 1), LibraryCore.episodeFromFileName("S01E01.mkv"))
        assertEquals(LibraryCore.Episode("Show", 1, 2), LibraryCore.episodeFromFileName("Show.S01E02E03.mkv"))
        assertNull(LibraryCore.episodeFromFileName("The.Matrix.1999.1080p.mkv"))
        assertNull(LibraryCore.episodeFromFileName("1920x1080.mp4"))
    }

    @Test fun episodeTitlesUseTheirSeriesName() {
        assertEquals("Nature Docs", LibraryCore.titleFromFileName("Nature.Docs.S01E02.1080p.mkv"))
        assertEquals("Show Name", LibraryCore.titleFromFileName("Show Name - 3x12 - Title.mp4"))
    }

    @Test fun readsTheYearOnlyWhenItIsAWholeToken() {
        assertEquals(1999, LibraryCore.yearFromFileName("The.Matrix.1999.1080p.mkv"))
        assertEquals(2010, LibraryCore.yearFromFileName("Sintel (2010).mp4"))
        assertEquals(2024, LibraryCore.yearFromFileName("Show.S01E02.2024.mkv"))
        assertNull(LibraryCore.yearFromFileName("1080p.mkv"))
        assertNull(LibraryCore.yearFromFileName("S01E02.mkv"))
    }

    @Test fun cleansFolderNamesWithoutEatingRealWords() {
        assertEquals("The Matrix", LibraryCore.titleFromFolder("The Matrix (1999)"))
        assertEquals("", LibraryCore.titleFromFolder("Season 1")) // pure season folders are never titles; callers walk up past them
        assertEquals("", LibraryCore.titleFromFolder("Season 2"))
        assertEquals("Blade Runner 2049", LibraryCore.titleFromFolder("Blade Runner 2049 [1080p]"))
        assertEquals("Nature Docs", LibraryCore.titleFromFolder("Nature Docs 1080p"))
    }

    @Test fun opaqueIdsAreStableAndDifferent() {
        assertEquals(LibraryCore.opaqueId("file:/sdcard/a.mkv"), LibraryCore.opaqueId("file:/sdcard/a.mkv"))
        assertEquals(24, LibraryCore.opaqueId("file:/sdcard/a.mkv").length)
        assertTrue(LibraryCore.opaqueId("file:/sdcard/a.mkv").all { it in "0123456789abcdef" })
        assertFalse(LibraryCore.opaqueId("file:/sdcard/a.mkv") == LibraryCore.opaqueId("file:/sdcard/b.mkv"))
        assertTrue(LibraryCore.validPosterName(LibraryCore.posterName("movie:603")))
        assertFalse(LibraryCore.validPosterName("../poster.jpg"))
        assertFalse(LibraryCore.validPosterName("abc.jpg"))
    }

    @Test fun parsesEveryHttpRangeForm() {
        assertEquals(LibraryCore.ByteRange(0, 99), LibraryCore.range("bytes=0-99", 1000))
        assertEquals(LibraryCore.ByteRange(900, 999), LibraryCore.range("bytes=900-", 1000))
        assertEquals(LibraryCore.ByteRange(900, 999), LibraryCore.range("bytes=-100", 1000))
        assertEquals(LibraryCore.ByteRange(0, 999), LibraryCore.range("bytes=-5000", 1000))
        assertEquals(LibraryCore.ByteRange(10, 999), LibraryCore.range("bytes=10-5000", 1000))
        assertNull(LibraryCore.range(null, 1000))
        assertNull(LibraryCore.range("bytes=1000-", 1000))
        assertNull(LibraryCore.range("bytes=20-10", 1000))
        assertNull(LibraryCore.range("bytes=-0", 1000))
        assertNull(LibraryCore.range("bytes=0-", 0))
        assertNull(LibraryCore.range("items=0-1", 1000))
    }

    @Test fun signaturesAcceptOnlyTheirOwnValue() {
        val secret = "library-secret".toByteArray()
        val value = "abc123:1700000000"
        val signature = LibraryCore.sign(secret, value)
        assertEquals(64, signature.length)
        assertTrue(LibraryCore.verify(secret, value, signature))
        assertTrue(LibraryCore.verify(secret, value, signature.uppercase()))
        assertFalse(LibraryCore.verify(secret, value + "x", signature))
        assertFalse(LibraryCore.verify("other".toByteArray(), value, signature))
        assertFalse(LibraryCore.verify(secret, value, "not-a-signature"))
        assertFalse(LibraryCore.verify(secret, value, "z".repeat(64)))
    }

    @Test fun acceptsTmdbKeysWithoutWhitespace() {
        assertTrue(LibraryCore.validTmdbKey("a".repeat(32)))
        assertTrue(LibraryCore.validTmdbKey("eyJhbGciOiJIUzI1NiJ9." + "x".repeat(200)))
        assertFalse(LibraryCore.validTmdbKey("short"))
        assertFalse(LibraryCore.validTmdbKey("has a space " + "a".repeat(32)))
    }

    @Test fun tellsV4AccessTokensFromV3Keys() {
        assertTrue(LibraryCore.isAccessToken("eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiJhYmMifQ.signature"))
        assertFalse(LibraryCore.isAccessToken("a".repeat(32)))
        assertFalse(LibraryCore.isAccessToken("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(LibraryCore.isAccessToken("eyJhbGciOiJIUzI1NiJ9.only-one-dot"))
        assertFalse(LibraryCore.isAccessToken(""))
    }
}
