package io.legado.app.help.tts

import io.legado.app.model.PositionOrigin
import io.legado.app.service.ReadAloudChapterDataPort
import io.legado.app.service.ReadAloudChapterNavigationPort
import io.legado.app.service.ReadAloudChapterPlan
import io.legado.app.service.ReadAloudControllerShared
import io.legado.app.service.ReadAloudPlanBuilder
import io.legado.app.service.ReadAloudPlaybackPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读位置跟随与等章答复的判定金样。
 *
 * 谁写的位置决定要不要跟着走: 朗读自己推进不该触发跟随, 用户翻页/翻章必须跟。等章时
 * 请求装载、答复到手才续读、没有阅读页立即上报 —— 这些都不该靠真机听感判断。
 */
class ReadAloudChapterCoordinatorTest {

    private class FakePorts(
        val source: FakeChapterData,
    ) : ReadAloudHostPorts {

        override val chapterData = object : ReadAloudChapterDataHostPort {
            override val chapterCount: Int get() = source.chapterCount
            override fun chapterText(chapterIndex: Int): String? = source.textOf(chapterIndex)
        }
        val signals = MutableSharedFlow<ReadAloudChapterSignal>(extraBufferCapacity = 8)
        val updates = MutableSharedFlow<ReadAloudChapterUpdate>(extraBufferCapacity = 8)
        val prefetched = mutableListOf<Int>()
        val published = mutableListOf<Int>()
        var sourceAvailable = true
        var position: ReadAloudPosition? = null
        var readyChapters: MutableSet<Int> = mutableSetOf()

        override val chapterNavigation = ReadAloudChapterNavigationPort { }
        override val positionPublisher = object : ReadAloudPositionPublisher {
            override fun publishPosition(chapterPosition: Int) {
                published += chapterPosition
            }
            override fun publishState(state: Int) = Unit
            override fun publishTimer(minute: Int) = Unit
        }
        override val mediaControl = object : ReadAloudMediaControlPort {
            override fun sync(isPlaying: Boolean) = Unit
            override fun release() = Unit
        }
        override val currentPosition: ReadAloudPosition? get() = position
        override val positionUpdates: Flow<ReadAloudPosition> get() = emptyFlow()
        override val chapterUpdates: Flow<ReadAloudChapterUpdate> get() = updates
        override val chapterSourceAvailable: Boolean get() = sourceAvailable
        override val chapterSignals: Flow<ReadAloudChapterSignal> get() = signals
        override fun prefetchChapter(chapterIndex: Int) {
            prefetched += chapterIndex
        }
        override fun isChapterTextReady(chapterIndex: Int): Boolean =
            chapterIndex in readyChapters

        /** 每页字数; 0 = 整章一页。 */
        var pageLength = 0
        override fun isSamePage(chapterIndex: Int, firstPosition: Int, secondPosition: Int): Boolean =
            pageLength == 0 || firstPosition / pageLength == secondPosition / pageLength
    }

    private class FakeChapterData(
        override val chapterCount: Int,
        texts: Map<Int, String>,
    ) : ReadAloudChapterDataPort {

        val texts: MutableMap<Int, String> = texts.toMutableMap()
        private val builder = ReadAloudPlanBuilder()
        override fun loadChapterPlan(
            chapterIndex: Int,
            chapterPosition: Int,
            fromLastSpeakable: Boolean,
        ): ReadAloudChapterPlan? {
            val text = texts[chapterIndex] ?: return null
            return builder.buildPlan(text, chapterPosition, fromLastSpeakable)
        }
        override fun isChapterPaged(chapterIndex: Int) = chapterIndex in texts.keys

        fun textOf(chapterIndex: Int): String? = texts[chapterIndex]
    }

    private class FakePlayback : ReadAloudPlaybackPort {
        override fun onPlay(text: String, paragraphIndex: Int, playbackToken: Long) = Unit
        override fun onStop() = Unit
        override fun onPause() = Unit
        override fun onResume() = true
    }

    private fun controller(ports: FakePorts) = ReadAloudControllerShared(
        chapterData = ports.source,
        chapterNavigation = ports.chapterNavigation,
        playbackPort = FakePlayback(),
    )

    @Test
    fun `朗读自己写入的位置不触发跟随`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一", 1 to "乙一")))
        val controller = controller(ports)
        controller.start(0)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        var followed = 0
        coordinator.onPosition(
            position = ReadAloudPosition(0, 5, PositionOrigin.ReadAloud),
            paragraphRange = { IntRange.EMPTY },
            onFollow = { followed++ },
            onPauseMove = { },
        )

        assertEquals("朗读自己推进的位置不该被当成用户翻页", 0, followed)
    }

    @Test
    fun `用户翻到别的章时跟随过去`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一", 1 to "乙一")))
        val controller = controller(ports)
        controller.start(0)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        var followedTo: ReadAloudPosition? = null
        coordinator.onPosition(
            position = ReadAloudPosition(2, 10, PositionOrigin.User),
            paragraphRange = { IntRange.EMPTY },
            onFollow = { followedTo = it },
            onPauseMove = { },
        )

        assertEquals(2, followedTo?.chapterIndex)
    }

    @Test
    fun `用户在同一段同一页内挪动位置不重开`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一", 1 to "乙一")))
        val controller = controller(ports)
        controller.start(0)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        var followed = 0
        coordinator.onPosition(
            position = ReadAloudPosition(0, 3, PositionOrigin.User),
            paragraphRange = { 2 until 12 },
            onFollow = { followed++ },
            onPauseMove = { },
        )

        assertEquals(0, followed)
    }

    @Test
    fun `同一段跨页时用户翻页要跟过去`() {
        val ports = FakePorts(FakeChapterData(1, mapOf(0 to "长".repeat(30)))).apply { pageLength = 10 }
        val controller = controller(ports)
        controller.start(0, 12)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        // 正念到第 2 页: 往后翻、往前翻都要跟, 仍在第 2 页则不动
        val followed = listOf(20, 0, 10).mapNotNull { pageStart ->
            var follow: ReadAloudPosition? = null
            coordinator.onPosition(
                position = ReadAloudPosition(0, pageStart, PositionOrigin.User),
                paragraphRange = { 0 until 31 },
                onFollow = { follow = it },
                onPauseMove = { },
            )
            follow?.chapterPosition
        }

        assertEquals(listOf(20, 0), followed)
    }

    @Test
    fun `暂停后同一段里翻页从最后停留的那一页念`() {
        val ports = FakePorts(FakeChapterData(1, mapOf(0 to "长".repeat(30)))).apply { pageLength = 10 }
        val controller = controller(ports)
        controller.start(0, 12)
        controller.pause()
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        var pending: Int? = null
        fun turnTo(pageStart: Int) = coordinator.onPosition(
            position = ReadAloudPosition(0, pageStart, PositionOrigin.User),
            paragraphRange = { 0 until 31 },
            onFollow = { },
            onPauseMove = { pending = it.chapterPosition },
        )

        turnTo(20)
        assertEquals("翻到下一页应从新页念", 20, pending)
        turnTo(10)
        assertEquals("翻回来后不能还从中途那一页念", 10, pending)
    }

    @Test
    fun `暂停态下位置被挪走时交给调用方暂存`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一", 1 to "乙一")))
        val controller = controller(ports)
        controller.start(0)
        controller.pause()
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        var paused: ReadAloudPosition? = null
        coordinator.onPosition(
            position = ReadAloudPosition(1, 7, PositionOrigin.User),
            paragraphRange = { 0 until 5 },
            onFollow = { },
            onPauseMove = { paused = it },
        )

        assertEquals(1, paused?.chapterIndex)
    }

    @Test
    fun `等章时请求装载而不是空等`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一")))
        val controller = controller(ports)
        controller.start(1)
        assertEquals(ReadAloudControllerShared.ReadAloudState.WAITING, controller.state.value)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        coordinator.onWaiting()

        assertTrue("进入等待应请求装载该章", ports.prefetched.contains(1))
    }

    @Test
    fun `没有阅读页时等章直接上报而不是静默等待`() {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一")))
        ports.sourceAvailable = false
        val controller = controller(ports)
        controller.start(1)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }

        coordinator.onWaiting()

        assertEquals(
            ReadAloudControllerShared.ReadAloudState.ERROR,
            controller.state.value,
        )
    }

    @Test
    fun `装载答复到达且正文就绪时续读`() {
        val source = FakeChapterData(3, mapOf(0 to "甲一"))
        val ports = FakePorts(source)
        val controller = controller(ports)
        controller.start(1)
        assertEquals(ReadAloudControllerShared.ReadAloudState.WAITING, controller.state.value)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        source.texts[1] = "乙一"
        ports.readyChapters += 1

        coordinator.onWaiting()

        assertEquals(
            ReadAloudControllerShared.ReadAloudState.PLAYING,
            controller.state.value,
        )
    }

    @Test
    fun `等章经装载答复信号走通续读链路`() = runBlocking {
        val source = FakeChapterData(3, mapOf(0 to "甲一"))
        val ports = FakePorts(source)
        val controller = controller(ports)
        controller.start(1)
        assertEquals(ReadAloudControllerShared.ReadAloudState.WAITING, controller.state.value)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        val watch = launch { coordinator.startWatch() }
        try {
            // 先让监听真正挂上订阅
            repeat(4) { yield() }
            source.texts[1] = "乙一"
            assertTrue(ports.signals.tryEmit(ReadAloudChapterSignal.Settled(1)))
            repeat(16) { yield() }
            assertEquals(
                "装载答复到达且正文就绪时应续读",
                ReadAloudControllerShared.ReadAloudState.PLAYING,
                controller.state.value,
            )
        } finally {
            watch.cancel()
        }
    }

    @Test
    fun `装载答复属于别的章时被忽略`() = runBlocking {
        val ports = FakePorts(FakeChapterData(3, mapOf(0 to "甲一")))
        val controller = controller(ports)
        controller.start(1)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        val watch = launch { coordinator.startWatch() }
        try {
            repeat(4) { yield() }
            assertTrue(ports.signals.tryEmit(ReadAloudChapterSignal.Settled(0)))
            repeat(16) { yield() }
            assertEquals(
                "异章答复不得驱动续读或误报",
                ReadAloudControllerShared.ReadAloudState.WAITING,
                controller.state.value,
            )
            assertEquals(1, controller.chapterIndex.value)
        } finally {
            watch.cancel()
        }
    }

    @Test
    fun `用户已翻到别的章时收到答复不续读也不误报`() = runBlocking {
        val source = FakeChapterData(3, mapOf(0 to "甲一"))
        val ports = FakePorts(source)
        val controller = controller(ports)
        controller.start(1)
        // 阅读页已被用户翻到第 3 章: 续读会把阅读页拽回原章
        ports.position = ReadAloudPosition(2, 0, PositionOrigin.User)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        val watch = launch { coordinator.startWatch() }
        try {
            repeat(4) { yield() }
            source.texts[1] = "乙一"
            assertTrue(ports.signals.tryEmit(ReadAloudChapterSignal.Settled(1)))
            repeat(16) { yield() }
            assertEquals(
                "用户已翻走时不续读也不判读不了",
                ReadAloudControllerShared.ReadAloudState.WAITING,
                controller.state.value,
            )
            assertEquals(1, controller.chapterIndex.value)
        } finally {
            watch.cancel()
        }
    }

    @Test
    fun `滑动停下的那一行就算在同一段也要跟`() {
        val ports = FakePorts(FakeChapterData(1, mapOf(0 to "甲一二三四五六七八九")))
        val controller = controller(ports)
        controller.start(0)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        val followed = mutableListOf<Int>()
        val paused = mutableListOf<Int>()
        fun scrollTo(position: Int) = coordinator.onPosition(
            position = ReadAloudPosition(0, position, PositionOrigin.Scroll),
            paragraphRange = { 0..10 },
            onFollow = { followed += it.chapterPosition },
            onPauseMove = { paused += it.chapterPosition },
        )

        scrollTo(5)
        controller.pause()
        scrollTo(3)

        assertEquals(listOf(5), followed)
        assertEquals("暂停时先记着, 继续时从那里念", listOf(3), paused)
    }

    @Test
    fun `用户刚翻页还没跟上时旧进度不报, 跟上后补报`() {
        val ports = FakePorts(FakeChapterData(1, mapOf(0 to "甲一二三四五六七八九"))).apply { pageLength = 5 }
        val controller = controller(ports)
        controller.start(0, 6)
        val coordinator = ReadAloudChapterCoordinator(ports) { controller }
        fun arrive(position: ReadAloudPosition) {
            ports.position = position
            coordinator.onPosition(
                position = position,
                paragraphRange = { 0..10 },
                onFollow = { controller.seekTo(it.chapterPosition, it.chapterIndex) },
                onPauseMove = { },
            )
        }
        arrive(ReadAloudPosition(0, 6, PositionOrigin.ReadAloud))

        // 往回翻到第 1 页, 监听还没轮到
        ports.position = ReadAloudPosition(0, 0, PositionOrigin.User)
        coordinator.syncSpeakPosition(7)
        assertEquals("旧进度会把页翻回去", emptyList<Int>(), ports.published)

        arrive(ReadAloudPosition(0, 0, PositionOrigin.User))
        assertEquals(listOf(0), ports.published)
    }

    /** 停在第 2 章等正文; 正文装好了, 但那时阅读页还停在第 1 章 (用户正在滑)。 */
    private fun waitingWhileScrolling(): Pair<FakePorts, ReadAloudControllerShared> {
        val ports = FakePorts(FakeChapterData(2, mapOf(0 to "甲一"))).apply {
            position = ReadAloudPosition(0, 0, PositionOrigin.ReadAloud)
        }
        val controller = controller(ports)
        controller.start(1)
        assertEquals(ReadAloudControllerShared.ReadAloudState.WAITING, controller.state.value)
        ports.source.texts[1] = "乙一二三\n乙四五六"
        ports.readyChapters += 1
        return ports to controller
    }

    private fun arrive(ports: FakePorts, controller: ReadAloudControllerShared, position: ReadAloudPosition) {
        ports.position = position
        ReadAloudChapterCoordinator(ports) { controller }.onPosition(
            position = position,
            paragraphRange = { IntRange.EMPTY },
            onFollow = { controller.seekTo(it.chapterPosition, it.chapterIndex) },
            onPauseMove = { },
        )
    }

    @Test
    fun `等的章在滑动期间装好, 阅读页换过去后接着念`() {
        val (ports, controller) = waitingWhileScrolling()

        arrive(ports, controller, ReadAloudPosition(1, 0, PositionOrigin.ReadAloud))

        assertEquals(ReadAloudControllerShared.ReadAloudState.PLAYING, controller.state.value)
        assertEquals(0, controller.speakPosition.value)
    }

    @Test
    fun `滑到正在等的章里停下, 从停下的那一行念`() {
        val (ports, controller) = waitingWhileScrolling()

        arrive(ports, controller, ReadAloudPosition(1, 5, PositionOrigin.Scroll))

        assertEquals(ReadAloudControllerShared.ReadAloudState.PLAYING, controller.state.value)
        assertEquals(5, controller.speakPosition.value)
    }

    @Test
    fun `阅读页装好正在念的章时补报进度`() = runBlocking {
        val ports = FakePorts(FakeChapterData(2, mapOf(0 to "甲一", 1 to "乙一"))).apply {
            position = ReadAloudPosition(1, 0, PositionOrigin.ReadAloud)
        }
        val controller = controller(ports)
        controller.start(1)
        val watch = launch(Dispatchers.Unconfined) {
            ReadAloudChapterCoordinator(ports) { controller }.startWatch()
        }

        ports.updates.emit(ReadAloudChapterUpdate(0, true, null))
        assertEquals("别的章装好与正在念的无关", emptyList<Int>(), ports.published)
        ports.updates.emit(ReadAloudChapterUpdate(1, true, null))
        assertEquals(listOf(0), ports.published)
        watch.cancel()
    }
}
