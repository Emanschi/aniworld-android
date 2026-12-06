package io.github.emanschi.aniworldandroid.core.parse

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// Portiert aus `HomeParserTests` (ParserTests.swift).
class HomeParserTest {
    @Test
    fun parsesRows() {
        val html = """
            <div class="pageTitle15 controls"><h2>Beliebt</h2></div>
            <div class="previews"><div class="preview rows">
              <div class="coverListItem"><a href="/anime/stream/foo"><div><img data-src="/public/img/cover/foo.png" src="data:image/png;base64,AAAA"></div><h3> Foo </h3><small>Action</small></a></div>
              <div class="coverListItem"><a href="/anime/stream/foo"><h3>Foo again</h3></a></div>
              <div class="coverListItem"><a href="/anime/stream/bar"><h3>Bar</h3></a></div>
            </div></div>
            <div class="pageTitle15"><h2>Leer</h2></div><div class="previews"></div>
            <div class="pageTitle15"><h2>Genres</h2></div><div>no previews</div>
        """.trimIndent()
        val sections = HomeParser.parse(html)
        assertEquals(listOf("Beliebt"), sections.map { it.title })
        assertEquals(listOf("foo", "bar"), sections[0].items.map { it.slug })
        assertEquals("Foo", sections[0].items[0].title)
        assertEquals("Action", sections[0].items[0].description)
        assertEquals("https://aniworld.to/public/img/cover/foo.png", sections[0].items[0].coverUrl)
        assertEquals("https://aniworld.to/anime/stream/foo", sections[0].items[0].url)
        assertNull(sections[0].items[1].coverUrl)
    }

    @Test
    fun garbageYieldsEmpty() {
        assertEquals(emptyList<Any>(), HomeParser.parse("<html><body>hi</body></html>"))
        assertEquals(emptyList<Any>(), HomeParser.parse(""))
    }

    @Test
    fun parsesV2Sections() {
        val html = """
            <div class="v2">
              <section class="v2-section">
                <h2 class="v2-head__title">Angesagt</h2>
                <div class="tab-content">
                  <div class="tab-pane active" id="v2-rank-now">
                    <a href="/anime/overgeared" class="v2-poster">
                      <img src="/media/images/channel/mobile/overgeared?format=jpg" alt="">
                      <span class="v2-poster__title" title="Overgeared"><span class="visually-hidden">1. </span>Overgeared</span>
                      <span class="v2-poster__sub">Fighting-Shounen</span>
                    </a>
                    <a href="/anime/overgeared/staffel-1/episode-1" class="v2-poster">
                      <span class="v2-poster__title" title="Skip Episode">Skip Episode</span>
                    </a>
                  </div>
                  <div class="tab-pane" id="v2-rank-today">
                    <a href="/anime/ignored-tab" class="v2-poster"><span class="v2-poster__title" title="Ignored">Ignored</span></a>
                  </div>
                </div>
              </section>
              <section class="v2-section">
                <h2 class="v2-head__title">Entdecken</h2>
                <div class="v2-listcard">
                  <h3 class="v2-listcard__title">Die Beliebtesten</h3>
                  <ol><li>
                    <a href="/anime/one-piece" class="v2-row">
                      <img src="/media/images/channel/thumb/one-piece" alt="">
                      <span class="v2-row__title">One Piece</span>
                      <span class="v2-row__meta">Fighting-Shounen</span>
                    </a>
                  </li></ol>
                </div>
              </section>
            </div>
        """.trimIndent()
        val sections = HomeParser.parse(html)
        assertEquals(listOf("Angesagt", "Die Beliebtesten"), sections.map { it.title })
        assertEquals(listOf("overgeared"), sections[0].items.map { it.slug })
        assertEquals("Overgeared", sections[0].items[0].title)
        assertEquals("Fighting-Shounen", sections[0].items[0].description)
        assertEquals("https://aniworld.to/anime/overgeared", sections[0].items[0].url)
        assertEquals("https://aniworld.to/media/images/channel/mobile/overgeared?format=jpg", sections[0].items[0].coverUrl)
        assertEquals(listOf("one-piece"), sections[1].items.map { it.slug })
        assertEquals("Fighting-Shounen", sections[1].items[0].description)
        assertEquals("https://aniworld.to/media/images/channel/thumb/one-piece?format=jpg", sections[1].items[0].coverUrl)
    }
}
