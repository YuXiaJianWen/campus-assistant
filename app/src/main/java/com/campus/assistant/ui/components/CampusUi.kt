package com.campus.assistant.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** iOS 风格的全局动效参数。 */
object Motion {
    val smoothSpring = spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
    val bouncySpring = spring<Float>(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)
}

/** 页面背景：浅色为 iOS 分组背景 + 顶部柔和蓝调，深色为纯黑渐变。 */
@Composable
fun CampusBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val brush = if (dark) {
        Brush.verticalGradient(listOf(Color(0xFF0B0E14), Color(0xFF12141A), scheme.background))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFF9FAFD), scheme.background, Color(0xFFEDF1FA)))
    }
    Box(modifier.fillMaxSize().background(brush), content = content)
}

/** 按下缩放反馈。先于 clickable 使用，并共享同一个 interactionSource。 */
@Composable
fun Modifier.scaleOnPress(
    source: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "pressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** 半透明玻璃卡片：圆角 24dp、柔和阴影、顶部高光描边。 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val fill = containerColor ?: if (dark) Color(0xFF1C1C1E).copy(alpha = 0.84f) else Color.White.copy(alpha = 0.88f)
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.20f else 0.95f),
            Color.White.copy(alpha = 0.02f)
        )
    )
    val source = remember { MutableInteractionSource() }
    val base = modifier
        .shadow(
            elevation = if (dark) 0.dp else 8.dp,
            shape = shape,
            clip = false,
            ambientColor = Color(0x12000000),
            spotColor = Color(0x14000000)
        )
        .clip(shape)
        .background(fill)
        .border(0.8.dp, borderBrush, shape)
    val decorated = if (onClick != null) {
        base.scaleOnPress(source).clickable(source, indication = null, onClick = onClick)
    } else {
        base
    }
    Column(decorated.then(Modifier.padding(contentPadding)), content = content)
}

/** 胶囊主按钮，支持加载态与图标。 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = Color.White,
    icon: ImageVector? = null,
    loading: Boolean = false,
    height: Dp = 52.dp
) {
    val source = remember { MutableInteractionSource() }
    val active = enabled && !loading
    Box(
        modifier
            .height(height)
            .scaleOnPress(source)
            .clip(CircleShape)
            .background(color.copy(alpha = if (active) 1f else 0.4f))
            .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(source, indication = null, enabled = active, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = contentColor)
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
            }
            Text(
                text,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1
            )
        }
    }
}

/** 圆形玻璃图标按钮。 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    Box(
        modifier
            .size(42.dp)
            .scaleOnPress(source, 0.9f)
            .clip(CircleShape)
            .background(
                if (dark) Color(0xFF2C2C2E).copy(alpha = 0.78f) else Color.White.copy(alpha = 0.86f)
            )
            .border(0.8.dp, Color.White.copy(alpha = if (dark) 0.16f else 0.95f), CircleShape)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(21.dp)
        )
    }
}

/** 小标题 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground
    )
}

/**
 * 四个主页面统一的页头：
 * 相同顶部间距（状态栏下方 10dp）、相同左右边距（16dp）、相同标题字号与右侧按钮位置。
 * 右侧操作按钮统一用 [actions] 传入，横向间距由页头统一控制。
 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions
        )
    }
}

data class GlassNavItem(val label: String, val icon: ImageVector)

/**
 * 底部悬浮“液态玻璃”导航栏（Compose 原生实现）。
 * 结构：半透明渐变胶囊底板 + 高光描边 + 阴影 + 水滴形选中指示器（弹簧滑动、按压放大、速度拉伸）。
 * 与文档中 Backdrop 库版本的差异：不做实时背景模糊/折射（需要该库与更高 Kotlin/Compose 版本），
 * 以半透明渐变 + 高光描边近似玻璃质感，其余交互（弹簧、按压、拖动选中）保持一致。
 */
@Composable
fun GlassBottomBar(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    require(items.size >= 2)
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val accent = Color(0xFF0A84FF)
    val containerTop = if (dark) Color(0xFF2C2C2E).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.88f)
    val containerBottom = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.78f)
    val capsule = RoundedCornerShape(50)
    val count = items.size
    val position = remember { Animatable(selectedIndex.toFloat()) }
    val press = remember { Animatable(0f) }
    val moveSpec = spring<Float>(dampingRatio = 0.78f, stiffness = 420f)
    val pressSpec = spring<Float>(dampingRatio = 0.58f, stiffness = 480f)

    LaunchedEffect(selectedIndex) {
        val target = selectedIndex.toFloat()
        if (position.value == target && press.targetValue == 0f) return@LaunchedEffect
        launch { press.animateTo(1f, pressSpec) }
        position.animateTo(target, moveSpec)
        press.animateTo(0f, pressSpec)
    }

    BoxWithConstraints(modifier.fillMaxWidth().height(68.dp)) {
        val innerWidth = maxWidth - 12.dp
        val tabWidth = innerWidth / count
        val tabWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { tabWidth.toPx() }

        // 玻璃底板
        Box(
            Modifier
                .matchParentSize()
                .shadow(
                    elevation = 18.dp,
                    shape = capsule,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.18f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.35f else 0.12f)
                )
                .clip(capsule)
                .background(Brush.verticalGradient(listOf(containerTop, containerBottom)))
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.30f else 0.95f),
                            Color.White.copy(alpha = if (dark) 0.04f else 0.35f)
                        )
                    ),
                    shape = capsule
                )
        )

        // 水滴形选中指示器
        Box(
            Modifier
                .padding(6.dp)
                .offset { IntOffset((position.value * tabWidthPx).roundToInt(), 0) }
                .width(tabWidth)
                .height(56.dp)
                .graphicsLayer {
                    val p = press.value.coerceIn(0f, 1f)
                    val v = position.velocity / (count * 8f)
                    scaleX = 1f + 0.07f * p - (v * 0.28f).coerceIn(-0.10f, 0.10f)
                    scaleY = 1f + 0.07f * p + (v * 0.06f).coerceIn(-0.05f, 0.05f)
                    transformOrigin = TransformOrigin.Center
                }
                .clip(capsule)
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.12f))
                    )
                )
                .border(0.9.dp, accent.copy(alpha = 0.30f), capsule)
        )

        // Tab 内容
        Row(Modifier.matchParentSize().padding(6.dp)) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val tint by animateColorAsState(
                    targetValue = if (selected) accent else scheme.onSurfaceVariant,
                    animationSpec = tween(220),
                    label = "navTint"
                )
                val source = remember { MutableInteractionSource() }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .scaleOnPress(source, 0.9f)
                        .clip(capsule)
                        .clickable(
                            interactionSource = source,
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(index) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f)) togetherWith
                                (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f))
                        },
                        label = "navIcon"
                    ) { sel ->
                        Icon(
                            item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(if (sel) 23.dp else 21.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        item.label,
                        color = tint,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
