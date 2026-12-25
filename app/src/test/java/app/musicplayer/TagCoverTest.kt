package app.musicplayer

import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.id3.ID3v24Tag
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TagCoverTest {
    // Only the start of a JPEG: a tag that tried to decode it, which Android can't, would fail here too.
    private val cover = byteArrayOf(-1, -40, -1, -32, 1, 2, 3)

    @Test fun everyKindOfFileTakesACoverWithoutDecodingIt() {
        for (tag in listOf(FlacTag(), ID3v24Tag(), Mp4Tag())) {
            TagEditor.setCover(tag, cover, 300, 200)
            assertArrayEquals(tag.javaClass.simpleName, cover, tag.firstArtwork.binaryData)
        }
    }

    @Test fun aFlacCoverReplacesTheOneThere() {
        val tag = FlacTag()
        TagEditor.setCover(tag, byteArrayOf(9), 1, 1)
        TagEditor.setCover(tag, cover, 300, 200)
        assertEquals(1, tag.artworkList.size)
        assertArrayEquals(cover, tag.firstArtwork.binaryData)
        assertEquals("image/jpeg", tag.firstArtwork.mimeType)
        assertEquals(3, tag.firstArtwork.pictureType)
        assertEquals(300, tag.firstArtwork.width)
        assertEquals(200, tag.firstArtwork.height)
    }
}
