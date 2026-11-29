package com.musicfree

import org.junit.Assert.assertEquals
import org.junit.Test

/** Real titles from the user's library. Run: ./gradlew testDebugUnitTest */
class CleanTitleTest {
    private fun check(rawTitle: String, rawArtist: String?, title: String, artist: String?) =
        assertEquals(title to artist, cleanTitle(rawTitle, rawArtist))

    @Test fun splitsArtistFromTitle() = check("Charlie Zaa - Flor Sin Retono (Video Oficial)", null, "Flor Sin Retono", "Charlie Zaa")
    @Test fun treatsUnknownAsMissing() = check("Mio - Ella Tiene", "<unknown>", "Ella Tiene", "Mio")
    @Test fun underscoresAndSiteTag() = check("Alvaro_HM_-_Bicho_raro[ListenVid.com]", null, "Bicho raro", "Alvaro HM")
    @Test fun youtubeIdRemoved() = check("Alanna Ubach, Antonio Sol - La Llorona (From _Coco__Sing-Along) [hAYUQ1ltJj0]", null, "La Llorona (From Coco Sing-Along)", "Alanna Ubach, Antonio Sol")
    @Test fun letraRemoved() = check("Beret - Vuelve (LETRA)", null, "Vuelve", "Beret")
    @Test fun keepsMeaningfulParens() = check("Sara Paula Gómez Arias - Cuán lejos voy (De Moana)", null, "Cuán lejos voy (De Moana)", "Sara Paula Gómez Arias")
    @Test fun stripsArtistPrefix() = check("Rio Roma Nuestra Noche", "Rio Roma", "Nuestra Noche", "Rio Roma")
    @Test fun leavesGoodTagsAlone() = check("Impossible", "James Arthur", "Impossible", "James Arthur")
    @Test fun titleWithoutArtist() = check("Dinosaurio Anacleto", null, "Dinosaurio Anacleto", null)
    @Test fun htmlEntities() = check("Dezear Rp Este Cuento 2 -( Audio &amp; Lyrics ) (1)", null, "Dezear Rp Este Cuento 2", null)
}
