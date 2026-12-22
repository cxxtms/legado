package io.legado.app.model.anime

import eu.kanade.tachiyomi.animesource.model.SAnime
import io.legado.app.data.entities.Book
import org.junit.Assert.assertEquals
import org.junit.Test

class AnimeSourceMapperTest {

    @Test
    fun `详情没带的字段保留列表页已有的值`() {
        val book = Book(
            name = "列表页番名", author = "列表页作者", kind = "热血",
            coverUrl = "https://img.example.com/list.jpg", intro = "列表页简介",
        )
        // 很多扩展的详情页不填标题, 此时读 title 会抛 UninitializedPropertyAccessException
        AnimeSourceMapper.applyTo(book, SAnime.create().apply { description = "详情简介" }, true)

        assertEquals("列表页番名", book.name)
        assertEquals("列表页作者", book.author)
        assertEquals("热血", book.kind)
        assertEquals("https://img.example.com/list.jpg", book.coverUrl)
        assertEquals("详情简介", book.intro)
    }
}
