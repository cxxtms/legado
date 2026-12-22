package io.legado.app.help.tts

import kotlin.test.Test
import kotlin.test.assertEquals

class UpcomingPreDownloadsTest {

    private fun upcoming(paragraphs: List<String>, nowSpeak: Int, limit: Int) = upcomingPreDownloads(
        playback = ReadAloudQueue.Snapshot(contentList = paragraphs, nowSpeak = nowSpeak),
        chapterTitle = "第一章",
        nextChapterTitle = "第二章",
        nextChapterParagraphs = sequenceOf("下章一", "下章二"),
        limit = limit,
    ).map { it.chapterTitle to it.content }

    @Test
    fun `先下本章余下的段 再接下一章 各用自己的标题`() {
        assertEquals(
            listOf("第一章" to "丙", "第二章" to "下章一"),
            upcoming(listOf("甲", "乙", "……", "丙"), nowSpeak = 1, limit = 2),
        )
    }

    @Test
    fun `本章段落够用时不碰下一章`() {
        assertEquals(
            listOf("第一章" to "乙", "第一章" to "丙"),
            upcoming(listOf("甲", "乙", "丙", "丁"), nowSpeak = 0, limit = 2),
        )
    }
}
