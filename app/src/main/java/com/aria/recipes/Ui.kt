package com.aria.recipes

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ---------- Palette (iOS system colors) ----------

/** Follows the system theme; set by MainActivity, which is recreated when the theme flips. */
object C {
    var dark = false
    private fun pick(light: Long, dark: Long) = Color(if (this.dark) dark else light)

    val bg get() = pick(0xFFF2F2F7, 0xFF000000)
    val plain get() = pick(0xFFFFFFFF, 0xFF000000)
    val card get() = pick(0xFFFFFFFF, 0xFF1C1C1E)
    val raised get() = pick(0xFFFFFFFF, 0xFF636366) // selected segment
    val placeholder get() = pick(0xFFE5E5EA, 0xFF2C2C2E)
    val bar get() = pick(0xF7F9F9F9, 0xF0161618)
    val label get() = pick(0xFF000000, 0xFFFFFFFF)
    val secondary get() = pick(0x993C3C43, 0x99EBEBF5)
    val tertiary get() = pick(0x4D3C3C43, 0x4DEBEBF5)
    val separator get() = pick(0x4A3C3C43, 0x99545458)
    val fill get() = pick(0x1F767680, 0x3D767680)
    val tint get() = pick(0xFFFF9500, 0xFFFF9F0A) // system orange
    val red get() = pick(0xFFFF3B30, 0xFFFF453A)
    val highlight get() = pick(0x24FF9500, 0x33FF9F0A)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = (if (C.dark) androidx.compose.material3.darkColorScheme() else lightColorScheme()).copy(
        primary = C.tint, background = C.bg, surface = C.card, onSurface = C.label, onSurfaceVariant = C.secondary,
        surfaceContainer = C.card, surfaceContainerLow = C.card, surfaceContainerHigh = C.card, secondaryContainer = C.fill,
    ),
) {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides C.label, content = content)
}

fun toast(msg: String) = Toast.makeText(App.context, msg, Toast.LENGTH_SHORT).show()

/** iOS-style push/pop between nesting levels. [content] gets the depth to draw. */
@Composable
fun Stack(depth: Int, content: @Composable (Int) -> Unit) = AnimatedContent(
    depth,
    transitionSpec = {
        if (targetState > initialState) {
            (slideInHorizontally(tween(300)) { it } + fadeIn(tween(180))) togetherWith
                (slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(220)))
        } else {
            (slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(180))) togetherWith
                (slideOutHorizontally(tween(300)) { it } + fadeOut(tween(220)))
        }
    },
    label = "stack",
) { content(it) }

/** Keeps the last non-null value so a screen can still draw while animating out after its id was cleared. */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val holder = remember { mutableStateOf(value) }
    if (value != null) holder.value = value
    return holder.value
}

// ---------- Building blocks ----------

@Composable
fun NavBar(onBack: (() -> Unit)? = null, backLabel: String = "Back", actions: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.ChevronLeft, null, tint = C.tint, modifier = Modifier.size(30.dp))
                Text(backLabel, color = C.tint, fontSize = 17.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        actions()
    }

@Composable
fun TextAction(text: String, bold: Boolean = false, color: Color = C.tint, onClick: () -> Unit) = Text(
    text, color = color, fontSize = 17.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
)

@Composable
fun IconAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (enabled) C.tint else C.tertiary, modifier = Modifier.size(26.dp)) }

@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    backLabel: String = "Back",
    actions: @Composable RowScope.() -> Unit = {},
    /** Pinned between the bar and the list, like the photos you're typing a recipe from. */
    top: @Composable ColumnScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) = Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
    NavBar(onBack, backLabel, actions)
    top()
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item("title") {
            Text(title, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = C.label, lineHeight = 39.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        }
        content()
    }
}

@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.card), content = content)

@Composable
fun SectionHeader(text: String) = Text(
    text.uppercase(), fontSize = 13.sp, color = C.secondary, letterSpacing = 0.3.sp,
    modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 7.dp),
)

@Composable
fun Footnote(text: String) =
    Text(text, fontSize = 13.sp, color = C.secondary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp))

@Composable
fun Hairline(inset: Dp = 16.dp) = Box(Modifier.padding(start = inset).fillMaxWidth().height(0.5.dp).background(C.separator))

@Composable
fun Cell(title: String, value: String? = null, color: Color = C.label, chevron: Boolean = false, subtitle: String? = null, onClick: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (subtitle == null) Text(title, fontSize = 17.sp, color = color, modifier = Modifier.weight(1f))
    else Column(Modifier.weight(1f)) {
        Text(title, fontSize = 17.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, fontSize = 14.sp, color = C.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (value != null) Text(value, fontSize = 17.sp, color = C.secondary, textAlign = TextAlign.End)
    if (chevron) Icon(Icons.Filled.ChevronRight, null, tint = C.tertiary)
}

/** Label on the left, borderless input on the right, like an iOS settings row. */
@Composable
fun FieldCell(label: String, value: String, placeholder: String = "", onChange: (String) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, fontSize = 17.sp, color = C.label)
    Spacer(Modifier.width(16.dp))
    BasicTextField(
        value, onChange, singleLine = true, modifier = Modifier.weight(1f),
        textStyle = TextStyle(fontSize = 17.sp, color = C.secondary, textAlign = TextAlign.End), cursorBrush = SolidColor(C.tint),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterEnd) {
                if (value.isEmpty()) Text(placeholder, fontSize = 17.sp, color = C.tertiary, maxLines = 1)
                inner()
            }
        },
    )
}

/** Multi-line borderless text area inside a Group. */
@Composable
fun TextArea(value: String, placeholder: String, minHeight: Dp = 88.dp, onChange: (String) -> Unit) = BasicTextField(
    value, onChange,
    modifier = Modifier.fillMaxWidth().heightIn(min = minHeight).padding(16.dp),
    textStyle = TextStyle(fontSize = 17.sp, color = C.label, lineHeight = 22.sp), cursorBrush = SolidColor(C.tint),
    decorationBox = { inner ->
        Box {
            if (value.isEmpty()) Text(placeholder, fontSize = 17.sp, color = C.tertiary)
            inner()
        }
    },
)

/** Rounded gray search/address pill. [display] is shown instead of [value] while it isn't focused. */
@Composable
fun SearchField(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.Search,
    ime: ImeAction = ImeAction.Search,
    display: String? = null,
    onSubmit: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp)).background(C.fill).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.secondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        val shown = if (!focused && display != null) display else value
        BasicTextField(
            shown, onChange, singleLine = true,
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
            textStyle = TextStyle(fontSize = 17.sp, color = C.label), cursorBrush = SolidColor(C.tint),
            keyboardOptions = KeyboardOptions(imeAction = ime),
            keyboardActions = KeyboardActions(onAny = { onSubmit(); focus.clearFocus() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (shown.isEmpty()) Text(placeholder, fontSize = 17.sp, color = C.secondary, maxLines = 1)
                    inner()
                }
            },
        )
        if (value.isNotEmpty() && focused) {
            Icon(Icons.Filled.Cancel, "Clear", tint = C.tertiary, modifier = Modifier.size(18.dp).clickable { onChange("") })
        }
    }
}

@Composable
fun Button(text: String, modifier: Modifier = Modifier, filled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (filled) C.tint else C.fill)
        .clickable(onClick = onClick).padding(horizontal = 18.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (filled) Color.White else C.tint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) = Text(
    text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (selected) Color.White else C.label, maxLines = 1,
    modifier = Modifier.clip(CircleShape).background(if (selected) C.tint else C.fill).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 7.dp),
)

@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(C.fill).padding(2.dp),
) {
    options.forEachIndexed { i, o ->
        Box(
            Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(7.dp))
                .background(if (i == selected) C.raised else Color.Transparent).clickable { onSelect(i) },
            contentAlignment = Alignment.Center,
        ) {
            Text(o, fontSize = 14.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium, color = C.label)
        }
    }
}

/** Five stars; with [onRate], tapping sets the rating and tapping the current one clears it. */
@Composable
fun Stars(rating: Int, size: Dp = 13.dp, onRate: ((Int) -> Unit)? = null) = Row(horizontalArrangement = Arrangement.spacedBy(if (onRate != null) 6.dp else 1.dp)) {
    for (i in 1..5) Icon(
        if (i <= rating) Icons.Filled.Star else Icons.Filled.StarBorder, null,
        tint = if (i <= rating) C.tint else C.tertiary,
        modifier = Modifier.size(size).then(if (onRate != null) Modifier.clip(CircleShape).clickable { onRate(if (i == rating) 0 else i) } else Modifier),
    )
}

// ---------- Images ----------

/** Sized by memory: one full-screen photo is ~17 MB, a list thumbnail ~0.2 MB. */
private val thumbs = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Async, cached, downsampled image from a local file. */
@Composable
fun Thumb(file: File, modifier: Modifier = Modifier, size: Int = 240, scale: ContentScale = ContentScale.Crop) {
    val key = "${file.path}@$size"
    var bmp by remember(key) { mutableStateOf(thumbs[key]) }
    LaunchedEffect(key) {
        if (bmp == null) bmp = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
                    val s = minOf(1f, size.toFloat() / minOf(info.size.width, info.size.height))
                    d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }.asImageBitmap()
            }.getOrNull()?.also { thumbs.put(key, it) }
        }
    }
    Box(modifier.background(if (scale == ContentScale.Crop) C.placeholder else Color.Transparent)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = scale) }
    }
}

@Composable
fun PhotoOverlay(file: File) = Box(Modifier.fillMaxSize().background(Color.Black)) {
    ZoomImage(file, Modifier.fillMaxSize())
    Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)
        .clip(CircleShape).clickable { Nav.photo = null }.padding(8.dp).size(28.dp))
}

/** A photo you can pinch to zoom and drag around; double-tap zooms in there, or back out. */
@Composable
fun ZoomImage(file: File, modifier: Modifier = Modifier) {
    var scale by remember(file) { mutableFloatStateOf(1f) }
    var offset by remember(file) { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    fun set(s: Float, o: Offset) {
        scale = s
        offset = Offset(o.x.coerceIn(box.width * (1 - s), 0f), o.y.coerceIn(box.height * (1 - s), 0f))
    }
    Box(
        modifier.clipToBounds().onSizeChanged { box = it }
            .pointerInput(file) { detectTapGestures(onDoubleTap = { c -> if (scale > 1f) set(1f, Offset.Zero) else set(3f, c - c * 3f) }) }
            .pointerInput(file) {
                detectTransformGestures { c, pan, zoom, _ ->
                    val s = (scale * zoom).coerceIn(1f, 8f)
                    set(s, c - (c - offset) * (s / scale) + pan)
                }
            },
    ) {
        Thumb(file, Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            transformOrigin = TransformOrigin(0f, 0f)
        }, size = 2400, scale = ContentScale.Fit)
    }
}

/** Full screen: drag the box, or its corners, over [file]; [onCrop] gets the box as fractions of the photo. */
@Composable
fun CropDialog(file: File, start: List<Float>, onDismiss: () -> Unit, onCrop: (android.graphics.RectF) -> Unit) =
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val photo = remember(file) {
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
                .let { Size(it.outWidth.coerceAtLeast(1).toFloat(), it.outHeight.coerceAtLeast(1).toFloat()) }
        }
        var box by remember(file) { mutableStateOf(if (start.size == 4) Rect(start[0], start[1], start[2], start[3]) else Rect(0.1f, 0.1f, 0.9f, 0.9f)) }
        var area by remember { mutableStateOf(IntSize.Zero) }
        val s = minOf(area.width / photo.width, area.height / photo.height)
        val img = Rect(Offset((area.width - photo.width * s) / 2, (area.height - photo.height * s) / 2), Size(photo.width * s, photo.height * s))
        fun onScreen() = Rect(img.left + box.left * img.width, img.top + box.top * img.height, img.left + box.right * img.width, img.top + box.bottom * img.height)
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction("Cancel", color = Color.White, onClick = onDismiss)
                Spacer(Modifier.weight(1f))
                TextAction("Whole Photo", color = Color.White) { box = Rect(0f, 0f, 1f, 1f) }
                Spacer(Modifier.weight(1f))
                TextAction("Use", bold = true) { onCrop(android.graphics.RectF(box.left, box.top, box.right, box.bottom)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp).onSizeChanged { area = it }.pointerInput(img) {
                var grab = -1 // corner 0..3 (TL, TR, BL, BR), 4 moves the whole box
                val min = 0.05f
                detectDragGestures(onDragStart = { p ->
                    val px = onScreen()
                    val near = listOf(px.topLeft, px.topRight, px.bottomLeft, px.bottomRight).withIndex().minBy { (it.value - p).getDistance() }
                    grab = if ((near.value - p).getDistance() < 40.dp.toPx()) near.index else if (px.contains(p)) 4 else -1
                }) { change, d ->
                    change.consume()
                    val dx = d.x / img.width; val dy = d.y / img.height
                    val b = box
                    box = when (grab) {
                        0 -> b.copy(left = (b.left + dx).coerceIn(0f, b.right - min), top = (b.top + dy).coerceIn(0f, b.bottom - min))
                        1 -> b.copy(right = (b.right + dx).coerceIn(b.left + min, 1f), top = (b.top + dy).coerceIn(0f, b.bottom - min))
                        2 -> b.copy(left = (b.left + dx).coerceIn(0f, b.right - min), bottom = (b.bottom + dy).coerceIn(b.top + min, 1f))
                        3 -> b.copy(right = (b.right + dx).coerceIn(b.left + min, 1f), bottom = (b.bottom + dy).coerceIn(b.top + min, 1f))
                        4 -> b.translate(dx.coerceIn(-b.left, 1 - b.right), dy.coerceIn(-b.top, 1 - b.bottom))
                        else -> b
                    }
                }
            }) {
                Thumb(file, Modifier.fillMaxSize(), size = 1600, scale = ContentScale.Fit)
                Canvas(Modifier.fillMaxSize()) {
                    val px = onScreen()
                    drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(img); addRect(px) }, Color.Black.copy(alpha = 0.6f))
                    drawRect(Color.White, px.topLeft, px.size, style = Stroke(2.dp.toPx()))
                    listOf(px.topLeft, px.topRight, px.bottomLeft, px.bottomRight).forEach { drawCircle(Color.White, 7.dp.toPx(), it) }
                }
            }
        }
    }

@Composable
fun ConfirmDialog(title: String, action: String, text: String? = null, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            androidx.compose.material3.TextButton({ onDismiss(); onConfirm() }) { Text(action, color = C.red, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text("Cancel", color = C.tint) } },
        containerColor = C.card,
    )
