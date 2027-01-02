// SPDX-License-Identifier: GPL-3.0-or-later
// Layout inspired by the account screen of Zalith Launcher 2+
package git.artdeell.mojo.fragments

import android.graphics.BitmapFactory
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import git.artdeell.mojo.R
import git.artdeell.mojo.authenticator.AuthType
import git.artdeell.mojo.authenticator.accounts.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AccountScreen(
    accounts: List<Account>, selected: Int, revision: Int, style: AccountStyle,
    onStyle: (AccountStyle) -> Unit, onPickBackground: () -> Unit, onAdd: () -> Unit,
    onSelect: (Account) -> Unit, onCopy: (Account) -> Unit, onWardrobe: (Account) -> Unit,
    onRefresh: (Account) -> Unit, onDelete: (Account) -> Unit, onMove: (Int, Int) -> Unit
) {
    var customize by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = scheme(style)) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                val image by produceState<ImageBitmap?>(null, style.background, style.backgroundVersion) {
                    value = withContext(Dispatchers.IO) { style.background?.let(::decodeBackground) }
                }
                image?.let {
                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = style.backgroundAlpha)
                }
                Column(Modifier.fillMaxSize().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.account_ui_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { customize = true }) { Text(stringResource(R.string.account_ui_customize)) }
                        Button(onClick = onAdd) { Text(stringResource(R.string.account_ui_add)) }
                    }
                    if (accounts.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.account_ui_empty)) }
                    } else {
                        LazyVerticalGrid(
                            columns = if (style.grid) GridCells.Adaptive(220.dp) else GridCells.Fixed(1),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(accounts, key = { i, a -> a.storageKey ?: i }) { i, account ->
                                AccountCard(account, i, accounts.size, i == selected, revision, style,
                                    onSelect, onCopy, onWardrobe, onRefresh, onDelete, onMove)
                            }
                        }
                    }
                }
            }
        }
        if (customize) CustomizeDialog(style, onStyle, onPickBackground) { customize = false }
    }
}

@Composable
private fun AccountCard(
    account: Account, index: Int, count: Int, active: Boolean, revision: Int, style: AccountStyle,
    onSelect: (Account) -> Unit, onCopy: (Account) -> Unit, onWardrobe: (Account) -> Unit,
    onRefresh: (Account) -> Unit, onDelete: (Account) -> Unit, onMove: (Int, Int) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val face by produceState<ImageBitmap?>(null, account.storageKey, revision) {
        value = withContext(Dispatchers.IO) { account.skinFace?.asImageBitmap() }
    }
    Card(
        onClick = { if (!active) onSelect(account) },
        shape = RoundedCornerShape(style.corner.dp),
        border = if (active) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f))
    ) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val avatar = Modifier.size(44.dp).clip(RoundedCornerShape((style.corner / 2).dp))
            val bitmap = face
            if (bitmap != null) Image(bitmap, null, avatar, filterQuality = FilterQuality.None)
            else Box(avatar.background(MaterialTheme.colorScheme.primary), Alignment.Center) {
                Text(account.username.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    account.username, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (style.chroma) chromaStyle() else TextStyle.Default.copy(color = MaterialTheme.colorScheme.onSurface),
                    fontWeight = FontWeight.Bold
                )
                Text(stringResource(typeLabel(account.authType)), style = MaterialTheme.typography.bodySmall)
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("⋮") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun item(text: Int, action: () -> Unit) =
                        DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = { menu = false; action() })
                    item(R.string.account_ui_wardrobe) { onWardrobe(account) }
                    item(R.string.account_ui_copy) { onCopy(account) }
                    if (account.authType.requiresLogin()) item(R.string.account_ui_refresh) { onRefresh(account) }
                    if (index > 0) item(R.string.account_ui_up) { onMove(index, index - 1) }
                    if (index < count - 1) item(R.string.account_ui_down) { onMove(index, index + 1) }
                    item(R.string.account_manager_delete) { onDelete(account) }
                }
            }
        }
    }
}

@Composable
private fun CustomizeDialog(style: AccountStyle, onStyle: (AccountStyle) -> Unit, onPickBackground: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(android.R.string.ok)) } },
        title = { Text(stringResource(R.string.account_ui_customize)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.account_ui_accent), color = MaterialTheme.colorScheme.primary)
                Slider(style.hue, { onStyle(style.copy(hue = it)) }, valueRange = 0f..360f)
                Row {
                    ThemeMode.values().forEach { mode ->
                        FilterChip(style.theme == mode, { onStyle(style.copy(theme = mode)) },
                            label = { Text(mode.name) }, modifier = Modifier.padding(end = 4.dp))
                    }
                }
                Text(stringResource(R.string.account_ui_corner))
                Slider(style.corner, { onStyle(style.copy(corner = it)) }, valueRange = 0f..32f)
                Toggle(R.string.account_ui_grid, style.grid) { onStyle(style.copy(grid = it)) }
                Toggle(R.string.account_ui_chroma, style.chroma) { onStyle(style.copy(chroma = it)) }
                TextButton(onClick = onPickBackground) { Text(stringResource(R.string.account_ui_background)) }
                if (style.background != null) {
                    Slider(style.backgroundAlpha, { onStyle(style.copy(backgroundAlpha = it)) }, valueRange = 0.05f..1f)
                    TextButton(onClick = { onStyle(style.copy(background = null)) }) {
                        Text(stringResource(R.string.account_ui_background_remove))
                    }
                }
                TextButton(onClick = { onStyle(AccountStyle()) }) { Text(stringResource(R.string.account_ui_reset)) }
            }
        }
    )
}

@Composable
private fun Toggle(label: Int, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(value, onChange)
    }
}

@Composable
private fun chromaStyle(): TextStyle {
    val shift by rememberInfiniteTransition(label = "chroma").animateFloat(
        0f, 600f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "shift"
    )
    val colors = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
    return TextStyle(brush = Brush.linearGradient(colors, Offset(shift, 0f), Offset(shift + 600f, 0f), TileMode.Repeated))
}

private fun scheme(style: AccountStyle): ColorScheme {
    val accent = Color.hsv(style.hue.coerceIn(0f, 360f), 0.9f, 0.82f)
    val onAccent = if (accent.luminance() > 0.4f) Color.Black else Color.White
    return when (style.theme) {
        ThemeMode.LIGHT -> lightColorScheme(primary = accent, onPrimary = onAccent, secondaryContainer = accent.copy(alpha = 0.25f))
        ThemeMode.DARK -> darkColorScheme(primary = accent, onPrimary = onAccent, secondaryContainer = accent.copy(alpha = 0.4f))
        ThemeMode.AMOLED -> darkColorScheme(primary = accent, onPrimary = onAccent, secondaryContainer = accent.copy(alpha = 0.4f),
            background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF101010))
    }
}

private fun typeLabel(type: AuthType) = when (type) {
    AuthType.MICROSOFT -> R.string.account_manager_type_microsoft
    AuthType.ELY_BY -> R.string.account_manager_type_elyby
    AuthType.AUTH_SERVER -> R.string.account_manager_type_auth_server
    else -> R.string.account_manager_type_local
}

/** Downsample so a large photo cannot exhaust memory on low-end phones. */
private fun decodeBackground(path: String): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}
