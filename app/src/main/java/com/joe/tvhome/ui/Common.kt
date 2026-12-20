package com.joe.tvhome.ui

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.joe.tvhome.Apps
import com.joe.tvhome.Config
import com.joe.tvhome.Store
import com.joe.tvhome.Tile
import com.joe.tvhome.TileType
import kotlinx.coroutines.delay

fun parseColor(s: String?, fallback: Color): Color = try {
    if (s.isNullOrBlank()) fallback else Color(android.graphics.Color.parseColor(s.trim()))
} catch (e: Exception) { fallback }

val Config.accentColor get() = parseColor(accent, Color(0xFF3B82F6))
val Config.textCol get() = parseColor(textColor, Color(0xFFE5E7EB))

fun fontFor(name: String): FontFamily = when (name) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    "cursive" -> FontFamily.Cursive
    else -> FontFamily.SansSerif
}

fun tileDims(size: String): Pair<Dp, Dp> = when (size) {
    "S" -> 160.dp to 90.dp
    "L" -> 267.dp to 150.dp
    "XL" -> 320.dp to 180.dp
    else -> 213.dp to 120.dp
}

val ACCENTS = listOf(
    "Blue" to "#3B82F6", "Sky" to "#0EA5E9", "Teal" to "#14B8A6", "Green" to "#22C55E",
    "Yellow" to "#EAB308", "Orange" to "#F97316", "Red" to "#EF4444", "Pink" to "#EC4899",
    "Purple" to "#8B5CF6", "White" to "#F9FAFB",
)
val BACKGROUNDS = listOf(
    "Near black" to "#0B0F14", "Black" to "#000000", "Charcoal" to "#111827", "Slate" to "#1E293B",
    "Navy" to "#0B1B3A", "Forest" to "#052E16", "Plum" to "#2E1065", "Wine" to "#3F0D12",
)

fun <T> cycle(list: List<T>, current: T): T {
    val i = list.indexOf(current)
    return list[(i + 1).mod(list.size)]
}

/**
 * Remote handling for a focusable item: OK opens it, holding OK or pressing ☰ opens its menu.
 * A release is only acted on if the press started here, so a long press that opens a dialog
 * doesn't also "click" the dialog's first button.
 */
fun Modifier.tvClick(onClick: () -> Unit, onMenu: (() -> Unit)? = null): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent
        when (k.keyCode) {
            NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER, NativeKeyEvent.KEYCODE_NUMPAD_ENTER,
            NativeKeyEvent.KEYCODE_BUTTON_A -> {
                when (k.action) {
                    NativeKeyEvent.ACTION_DOWN -> {
                        if (k.repeatCount == 0) { down = true; longFired = false }
                        else if (k.repeatCount == 3 && onMenu != null && down && !longFired) { longFired = true; onMenu() }
                    }
                    NativeKeyEvent.ACTION_UP -> {
                        if (down && !longFired) onClick()
                        down = false; longFired = false
                    }
                }
                true
            }
            NativeKeyEvent.KEYCODE_MENU -> {
                if (onMenu == null) false
                else { if (k.action == NativeKeyEvent.ACTION_UP) onMenu(); true }
            }
            else -> false
        }
    }
}

/** A focusable box that grows and gets an accent outline when selected. */
@Composable
fun FocusBox(
    modifier: Modifier = Modifier,
    accent: Color,
    corner: Dp = 12.dp,
    grow: Float = 1.08f,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit,
    onMenu: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) grow else 1f, label = "scale")
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvClick(onClick, onMenu)
            .focusable()
            .clip(shape)
            .border(if (focused) 3.dp else 0.dp, if (focused) accent else Color.Transparent, shape),
    ) { content(focused) }
}

/** The picture inside a tile: uploaded picture, solid colour with the name, or the app's banner. */
@Composable
fun TileFace(tile: Tile, installedPkg: String?, corner: Dp) {
    val ctx = LocalContext.current
    val image = remember(tile.image) { Store.bitmap(tile.image) }
    val textColor = parseColor(tile.textColor, Color.White)
    when {
        image != null -> Image(image.asImageBitmap(), tile.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        tile.color.isNotBlank() || tile.type != TileType.APP -> Box(
            Modifier.fillMaxSize().background(parseColor(tile.color, Color(0xFF1F2937))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                tile.label, color = textColor, fontWeight = FontWeight.Bold, fontSize = 26.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(8.dp),
            )
        }
        installedPkg != null -> AppFace(installedPkg, tile.label.ifBlank { Apps.label(ctx, installedPkg) ?: "" })
        else -> Box(Modifier.fillMaxSize().background(Color(0xFF1F2937)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tile.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("Not installed", color = Color(0xFF9CA3AF), fontSize = 13.sp)
            }
        }
    }
}

/** An app's TV banner, or its icon and name on a dark card when it has no banner. */
@Composable
fun AppFace(pkg: String, label: String) {
    val ctx = LocalContext.current
    val banner = remember(pkg) { Apps.banner(ctx, pkg) }
    if (banner != null) {
        Image(banner.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return
    }
    val icon = remember(pkg) { Apps.icon(ctx, pkg) }
    Box(Modifier.fillMaxSize().background(Color(0xFF1F2937)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(52.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

/** A rounded text button for the TV. */
@Composable
fun Pill(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    FocusBox(modifier, accent = accent, corner = 24.dp, grow = 1.05f, focusRequester = focusRequester, onClick = onClick) { f ->
        Box(
            Modifier.background(if (f) accent else Color(0x33FFFFFF)).padding(horizontal = 22.dp, vertical = 10.dp),
        ) { Text(text, color = if (f) Color.Black else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
    }
}

/** A dialog listing choices, operated with the remote. */
@Composable
fun ChoiceDialog(title: String, accent: Color, options: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(460.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF111827)).padding(20.dp),
        ) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            LazyColumn {
                itemsIndexed(options) { i, (label, action) ->
                    FocusBox(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        accent = accent, grow = 1.02f, corner = 10.dp,
                        focusRequester = if (i == 0) first else null,
                        onClick = { onDismiss(); action() },
                    ) { f ->
                        Text(
                            label, color = if (f) Color.Black else Color.White, fontSize = 18.sp,
                            modifier = Modifier.fillMaxWidth().background(if (f) accent else Color(0x22FFFFFF))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** Asks for some text using the TV's on-screen keyboard. */
@Composable
fun TextDialog(title: String, initial: String, accent: Color, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(560.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF111827)).padding(20.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = value, onValueChange = { value = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDismiss(); onDone(value) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = accent, cursorColor = accent,
                ),
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Save", accent) { onDismiss(); onDone(value) }
                Pill("Cancel", accent) { onDismiss() }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { field.requestFocus() } }
}
