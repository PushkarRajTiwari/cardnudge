package com.cardnudge

import com.cardnudge.domain.CardCatalog
import com.cardnudge.platform.CardArtImages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CardArtTest {
    @Test
    fun cacheKeyIsStableAndDistinct() {
        val a = CardArtImages.keyFor("https://example.com/a.png")
        assertEquals(a, CardArtImages.keyFor("https://example.com/a.png"))
        assertNotEquals(a, CardArtImages.keyFor("https://example.com/b.png"))
        assertTrue(a.matches(Regex("[0-9a-f]{16}\\.png")))
        // FNV-1a 64 of the empty string is the offset basis.
        assertEquals("cbf29ce484222325.png", CardArtImages.keyFor(""))
    }

    @Test
    fun catalogImageLinksAreHttpsAndUnique() {
        val urls = CardCatalog.cards.flatMap { it.variants }.mapNotNull { it.imageUrl }
        assertTrue(urls.isNotEmpty())
        assertTrue(urls.all { it.startsWith("https://") })
        assertEquals(urls.size, urls.toSet().size)
    }
}
