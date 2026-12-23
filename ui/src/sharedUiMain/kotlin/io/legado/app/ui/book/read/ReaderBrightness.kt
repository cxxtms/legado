package io.legado.app.ui.book.read

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.help.config.currentNightTheme
import io.legado.app.ui.compose.component.AppSlider
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.ui.root.PlatformCapabilityProviders
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.adjust_pos
import legado.ui.generated.resources.brightness_auto
import legado.ui.generated.resources.ic_brightness_auto
import legado.ui.generated.resources.ic_swap_horiz
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val MAX_BRIGHTNESS = 255
private const val DEFAULT_BRIGHTNESS = 100

/**
 * 阅读页亮度 (对照原版 ReadMenu 的亮度条): 日间、夜间各存一份, 偏好键与原版一致, 旧备份可直接沿用。
 * 亮度条关掉时一律跟随系统。
 */
class ReaderBrightness {
    private val preferences = PreferenceProviders.get()
    private var isNight = false

    /** 拖动中还没落定的值, null = 没在拖动 */
    private var previewLevel by mutableStateOf<Int?>(null)

    var isBarShown by mutableStateOf(false)
        private set
    var isAuto by mutableStateOf(true)
        private set
    var level by mutableIntStateOf(DEFAULT_BRIGHTNESS)
        private set
    var isBarOnRight by mutableStateOf(false)
        private set

    /** 阅读窗口该用的亮度 1..255, null = 跟随系统 */
    val windowLevel: Int?
        get() = if (isAuto || !isBarShown) null else (previewLevel ?: level).coerceIn(1, MAX_BRIGHTNESS)

    init {
        reload()
    }

    /** 设置、日夜主题变化后重读偏好 */
    fun reload() {
        isNight = currentNightTheme()
        isBarShown = PlatformCapabilityProviders.getOrNull()?.hasReaderBrightness() == true &&
            preferences.getBoolean(PreferKey.showBrightnessView, true)
        isAuto = preferences.getBoolean(PreferKey.brightnessAuto, true)
        level = preferences.getInt(levelKey, DEFAULT_BRIGHTNESS)
        isBarOnRight = preferences.getBoolean(PreferKey.brightnessVwPos, false)
    }

    fun toggleAuto() {
        isAuto = !isAuto
        previewLevel = null
        preferences.putBoolean(PreferKey.brightnessAuto, isAuto)
    }

    /** 拖动中即时预览, null = 放弃预览 */
    fun preview(value: Int?) {
        previewLevel = value
    }

    fun changeLevel(value: Int) {
        level = value
        previewLevel = null
        preferences.putInt(levelKey, value)
    }

    fun switchSide() {
        isBarOnRight = !isBarOnRight
        preferences.putBoolean(PreferKey.brightnessVwPos, isBarOnRight)
    }

    private val levelKey get() = if (isNight) PreferKey.nightBrightness else PreferKey.brightness
}

/** 把 [brightness] 作用到阅读窗口, 离开组合 (退出阅读页或被别的页盖住) 即还原成系统亮度。 */
@Composable
internal fun ReaderBrightnessEffect(
    provider: ReaderPlatformProvider,
    screenModel: ReaderScreenModel,
    brightness: ReaderBrightness,
) {
    val level = brightness.windowLevel
    DisposableEffect(provider, screenModel) {
        onDispose { provider.releaseScreenBrightness(screenModel) }
    }
    LaunchedEffect(provider, screenModel, level) {
        provider.setScreenBrightness(screenModel, level)
    }
}

/** 菜单侧边的竖向亮度条: 自动亮度 / 滑块 / 换到另一侧 (对照原版 ll_brightness)。 */
@Composable
internal fun ReaderBrightnessBar(
    brightness: ReaderBrightness,
    palette: ReadMenuPalette,
    modifier: Modifier = Modifier,
) {
    // 拖到一半菜单收起时滑块不会回报落定, 预览值在这里作废
    DisposableEffect(brightness) {
        onDispose { brightness.preview(null) }
    }
    Column(
        modifier
            .clip(DesignTokens.shapeDefault)
            // 原版半透明 50%, 图标会和底下的正文叠在一起看不清
            .background(if (LocalEInk.current) palette.surface else palette.surface.copy(alpha = 0.9f))
            // 点在条上的空白处不收起菜单
            .pointerInput(Unit) { detectTapGestures {} },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BarButton(
            icon = Res.drawable.ic_brightness_auto,
            description = stringResource(Res.string.brightness_auto),
            tint = if (brightness.isAuto) AppTheme.colors.accent else palette.onSurface.copy(alpha = 0.4f),
            onClick = brightness::toggleAuto,
        )
        Box(Modifier.weight(1f)) {
            AppSlider(
                value = brightness.level,
                max = MAX_BRIGHTNESS,
                enabled = !brightness.isAuto,
                onValueChange = brightness::preview,
                onValueChangeFinished = brightness::changeLevel,
                modifier = Modifier.fillMaxHeight().rotateToVertical(),
            )
        }
        BarButton(
            icon = Res.drawable.ic_swap_horiz,
            description = stringResource(Res.string.adjust_pos),
            tint = palette.onSurface,
            onClick = brightness::switchSide,
        )
    }
}

@Composable
private fun BarButton(
    icon: DrawableResource,
    description: String,
    tint: Color,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** 横向滑条转成竖向, 最小值在下: 布局时交换宽高, 触摸坐标由图层变换换算回横向。 */
private fun Modifier.rotateToVertical(): Modifier = this
    .graphicsLayer {
        rotationZ = -90f
        transformOrigin = TransformOrigin(0f, 0f)
    }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints(
                minWidth = constraints.minHeight,
                maxWidth = constraints.maxHeight,
                minHeight = constraints.minWidth,
                maxHeight = constraints.maxWidth,
            )
        )
        layout(placeable.height, placeable.width) { placeable.place(-placeable.width, 0) }
    }
