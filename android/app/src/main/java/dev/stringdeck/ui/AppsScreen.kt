package dev.stringdeck.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ContentPasteGo
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.foundation.layout.imePadding
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Clip
import dev.stringdeck.data.InstalledApp
import dev.stringdeck.data.KEY_NAMES
import dev.stringdeck.data.KeyPage
import dev.stringdeck.data.LauncherItem
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** Icon for a built-in key or for an item without an app icon. */
fun keyIcon(item: LauncherItem): ImageVector = item.glyph?.let { GLYPHS[it] } ?: when (item.action) {
    "screen_record" -> Icons.Outlined.RadioButtonChecked
    "snip" -> Icons.Outlined.ContentCut
    "screenshot" -> Icons.Outlined.Screenshot
    "show_desktop" -> Icons.Outlined.DesktopWindows
    "task_view" -> Icons.Outlined.ViewCarousel
    "game_bar" -> Icons.Outlined.SportsEsports
    "clipboard_history" -> Icons.Outlined.ContentPasteGo
    "emoji" -> Icons.Outlined.EmojiEmotions
    "copy" -> Icons.Outlined.ContentCopy
    "paste" -> Icons.Outlined.ContentPaste
    "undo" -> Icons.AutoMirrored.Outlined.Undo
    "save" -> Icons.Outlined.Save
    else -> when (item.kind) {
        "folder" -> Icons.Outlined.Folder
        "link" -> Icons.Outlined.Language
        "run" -> Icons.Outlined.FolderOpen
        "own" -> item.own?.steps?.firstOrNull()?.let(::stepIcon) ?: Icons.Outlined.Bolt
        else -> Icons.Outlined.Apps
    }
}

/**
 * One key, like a Stream Deck key: the app's own icon (from the PC) over a short label.
 * Long press opens the edit menu. [plain] draws it without the key cap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppKey(
    item: LauncherItem,
    icon: ImageBitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onDouble: (() -> Unit)? = null,
    iconSize: Dp = 40.dp,
    plain: Boolean = Dock.config.layout.keyStyle == "plain",
    showLabel: Boolean = true,
    labelLines: Int = 1,
    /** Drawn in place of the icon. */
    face: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    // A key with a colour is tinted with it; an on/off key fills up with it (or the accent) while on.
    val own = keyColor(item.color)
    val lit = if (item.on == true) own ?: C.accent else null
    val fill by animateColorAsState(
        when {
            lit != null -> if (pressed) lit.copy(alpha = 0.8f) else lit
            pressed -> C.pressed
            own != null -> own.copy(alpha = 0.18f).compositeOver(C.surface)
            plain -> Color.Transparent
            else -> C.card
        }, tween(110), label = "key",
    )
    Column(
        modifier
            .clip(shape)
            .background(fill)
            .then(if (own != null) Modifier.border(1.dp, own.copy(alpha = 0.55f), shape) else if (!plain) Modifier.border(1.dp, C.line, shape) else Modifier)
            .semantics { item.on?.let { stateDescription = if (it) "On" else "Off" } }
            .combinedClickable(
                interactionSource = interaction, indication = null, role = Role.Button,
                // Only on a key that has one: with it, a single tap has to wait and see if a second one comes.
                onDoubleClick = onDouble?.let { { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); it() } },
                onLongClick = onLongClick?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            ) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val scale = if (pressed) 0.92f else 1f
        Box(Modifier.size(iconSize * scale), contentAlignment = Alignment.Center) {
            if (face != null) face()
            else if (icon != null && item.pic != null) {
                KeyPicture(item.icon!!, icon, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
            } else if (icon != null && item.glyph == null) {
                Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                val tint = lit?.let(::inkOn) ?: own ?: if (item.action == "screen_record" && item.glyph == null) C.hot else C.textHi
                Icon(keyIcon(item), contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize(0.72f))
            }
        }
        if (showLabel) {
            Spacer(Modifier.height(6.dp))
            Text(item.name, style = T.label, color = lit?.let(::inkOn) ?: C.textHi, maxLines = labelLines, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** A folder shows what is in it, unless it has an icon or picture of its own. */
@Composable
private fun FolderFace(inside: List<LauncherItem>, icons: Map<String, ImageBitmap>) {
    val s = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxSize().clip(s).background(C.textHi.copy(alpha = 0.10f)).padding(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (row in 0..1) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (col in 0..1) Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                inside.getOrNull(row * 2 + col)?.let { x ->
                    val pic = x.icon?.let { icons[it] }?.takeIf { x.glyph == null }
                    if (pic != null) Image(pic, null, Modifier.fillMaxSize()) else Icon(keyIcon(x), null, tint = keyColor(x.color) ?: C.textMid, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** The "+" key at the end of the grid. */
@Composable
private fun AddKey(onClick: () -> Unit, modifier: Modifier) {
    val dashed = C.line
    Column(
        modifier.clip(shape).border(1.dp, dashed, shape).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Add, contentDescription = null, tint = C.textMid, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text("Add key", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** A place in the grid: the key at [index] among all keys, or the "Add key" place. */
private data class Slot(val key: String, val index: Int, val item: LauncherItem?)

@Composable
fun AppsScreen(
    items: List<LauncherItem>,
    icons: Map<String, ImageBitmap>,
    installed: List<InstalledApp>?,
    latestClip: Clip?,
    send: Send,
    requestIcon: (String) -> Unit,
    loadInstalled: (Boolean) -> Unit,
    copyToPhone: (String) -> Unit,
    openClipboard: () -> Unit,
    deck: KeyDeck = KeyDeck(null, null, { _, _, _ -> }, {}),
    /** The page that belongs to the app in front on the PC; it comes into view by itself. */
    follow: String? = null,
) {
    val m = deck.tools
    // Where the sliders are is asked for only while they can be seen.
    val watch = items.any { it.slider != null }
    LifecycleResumeEffect(watch, deck.can("sliders")) {
        if (watch) send("levels_watch", mapOf("on" to true))
        onPauseOrDispose { if (watch) send("levels_watch", mapOf("on" to false)) }
    }
    var sliding by remember { mutableStateOf<Int?>(null) }        // the slider being changed, or -1 for a new one
    var foldering by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var making by remember { mutableStateOf<Int?>(null) }         // the key in the editor, or -1 for a new one
    var naming by remember { mutableStateOf<KeyPage?>(null) }     // the page being named; a blank id is a new one
    var layouts by remember { mutableStateOf(false) }
    var packs by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf<Map<String, Any>?>(null) }  // the page or key shown as QR codes
    var scanning by remember { mutableStateOf(false) }
    val pages = deck.pages ?: listOf(KeyPage("main", "Keys"))
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val page = pages[pager.currentPage.coerceIn(0, pages.lastIndex)]
    // An open folder takes the place of its page's keys, until you go back or its page is left.
    val folder = m?.folder?.let { id -> items.firstOrNull { it.folder == id } }
    val here = folder?.folder ?: page.id
    fun closeFolder() { m?.folder = null }
    LaunchedEffect(folder?.page, m?.folder) {
        if (folder == null) { if (items.isNotEmpty()) closeFolder() } else pages.indexOfFirst { it.id == folder.page }.let { if (it >= 0 && it != pager.currentPage) pager.scrollToPage(it) }
    }
    BackHandler(folder != null || arranging || editing != null || adding) {
        when { editing != null -> editing = null; adding -> adding = false; arranging -> arranging = false; else -> closeFolder() }
    }
    // A page you just made comes into view.
    var known by remember { mutableIntStateOf(pages.size) }
    LaunchedEffect(pages.size) { if (pages.size > known && known > 0 && arranging) pager.animateScrollToPage(pages.lastIndex); known = pages.size }
    // The page for the app in front comes into view, and the one you were on comes back after it.
    var before by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = arranging || adding || making != null || naming != null || editing != null || layouts || sharing != null || scanning || sliding != null || foldering
    LaunchedEffect(follow, busy) {
        if (busy) return@LaunchedEffect
        val to = pages.indexOfFirst { it.id == (follow ?: before) }
        if (follow != null) { if (to >= 0 && to != pager.currentPage) { if (before == null) before = page.id; closeFolder(); pager.animateScrollToPage(to) } }
        else if (before != null) { before = null; if (to >= 0) pager.animateScrollToPage(to) }
    }
    val narrow = isNarrow()
    val cols = if (narrow) 4 else Dock.config.layout.appColumns
    val showClip = !narrow && "clipboard" in Dock.config.layout.pages && cols <= 6

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(S.pad), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
            if (folder != null) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back to ${pages.firstOrNull { it.id == folder.page }?.name ?: "the page"}", ::closeFolder)
                Text(folder.name, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(bottom = S.gap).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pages.forEachIndexed { n, p -> Choice(p.name, n == pager.currentPage, icon = if (p.app != null) Icons.Outlined.AutoAwesome else null) { scope.launch { pager.animateScrollToPage(n) } } }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
              HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !arranging && pages.size > 1 && folder == null, pageSpacing = S.gap, key = { pages.getOrNull(it)?.id ?: it }) { n ->
                val pageId = pages.getOrNull(n)?.id.let { if (it != null && it == folder?.page) here else it }
                // Every key gets a stable id (the same app twice gets #2), plus the fixed "Add app" key at the end.
                val seen = HashMap<String, Int>()
                val keys = items.withIndex().filter { it.value.page == pageId }.map { (i, it) ->
                    val base = it.own?.id ?: it.folder ?: it.slider?.id ?: "${it.name}|${it.icon}|${it.action}"
                    val c = (seen[base] ?: 0) + 1
                    seen[base] = c
                    Slot("$base#$c", i, it)
                } + Slot("+add", -1, null)
                // A slider takes two places. As many rows as that needs.
                val size: (Slot) -> Pair<Int, Int> = { s -> s.item?.slider?.let { if (it.tall) 1 to 2 else 2 to 1 } ?: (1 to 1) }
                val rows = (pack(keys.map(size), cols, keys.size * 2 + 2).maxOfOrNull { c -> c?.let { it.y + it.h } ?: 0 } ?: 1).coerceAtLeast(if (narrow) 6 else 3)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val keyH = (maxHeight - S.gap * (rows - 1)) / rows
                    DragGrid(
                        items = keys, keyOf = { it.key }, sizeOf = size, cols = cols, rows = rows,
                        editing = arranging, onStartEditing = { arranging = true },
                        onCommit = { now ->
                            val before = keys.map { it.key }
                            val after = now.map { it.key }
                            val moved = before.firstOrNull { k -> before.indexOf(k) != after.indexOf(k) && before.minus(k) == after.minus(k) }
                            if (moved != null) send("move_app", mapOf("index" to keys[before.indexOf(moved)].index, "to" to keys[after.indexOf(moved)].index))
                        },
                        modifier = Modifier.fillMaxSize(),
                        fixed = { it.index < 0 },
                        holds = { it.item?.own?.hold?.isNotEmpty() == true },
                    ) { (_, i, _), _, _, _ ->
                        if (i < 0) {
                            AddKey({ adding = true; loadInstalled(false) }, Modifier.fillMaxSize())
                        } else items.getOrNull(i)?.let { item ->
                            Box(Modifier.fillMaxSize()) {
                                if (item.slider != null) SliderKey(item, m?.levels?.get(item.slider.id), arranging, send, { editing = i }, Modifier.fillMaxSize())
                                else AppKey(item, item.icon?.let { icons[it] }, { if (arranging) editing = i else if (item.folder != null) m?.folder = item.folder else send("launch", mapOf("index" to i)) },
                                    Modifier.fillMaxSize(), onLongClick = if (!arranging && item.own?.hold?.isNotEmpty() == true) ({ send("launch", mapOf("index" to i, "hold" to true)) }) else null,
                                    onDouble = if (!arranging && item.own?.double?.isNotEmpty() == true) ({ send("launch", mapOf("index" to i, "how" to "double")) }) else null,
                                    iconSize = (keyH * 0.4f).coerceIn(28.dp, 56.dp), labelLines = if (keyH >= 92.dp) 2 else 1,
                                    face = if (item.folder != null && item.glyph == null && item.pic == null) ({ FolderFace(items.filter { it.page == item.folder && it.slider == null }, icons) }) else null)
                                if (arranging) Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(30.dp).clip(CircleShape).background(C.surface)
                                        .border(1.dp, C.line, CircleShape).clickable(role = Role.Button) { send("remove_app", mapOf("index" to i)) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Outlined.Close, "Remove ${item.name}", tint = C.textHi, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
              }
                if (arranging) Row(
                    Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(28.dp)).background(C.surface)
                        .border(1.dp, C.line, RoundedCornerShape(28.dp)).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (deck.pages == null) "Drag keys to reorder · tap one to edit" else "Drag to reorder, tap to edit", style = T.text, color = C.textMid,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 14.dp))
                    if (deck.can("share")) IconButton(Icons.Outlined.QrCode2, if (folder != null) "Share this folder" else "Share this page") {
                        sharing = if (folder != null) mapOf("index" to items.indexOf(folder)) else mapOf("page" to page.id)
                    }
                    if (deck.pages != null && folder == null) {
                        IconButton(Icons.Outlined.Edit, "Name this page") { naming = page }
                        IconButton(Icons.Outlined.CreateNewFolder, "New page") { naming = KeyPage("", "") }
                        IconButton(Icons.Outlined.Inventory2, "Save or load all keys") { layouts = true }
                    }
                    PrimaryButton("Done", { arranging = false }, Modifier.width(104.dp))
                }
            }
            }
            if (showClip) ClipPanel(latestClip, copyToPhone, openClipboard, Modifier.width(232.dp).fillMaxHeight())
        }
        editing?.let { i ->
            items.getOrNull(i)?.let { item ->
                val beside = items.indices.filter { items[it].page == item.page }
                EditKey(item, beside.indexOf(i), beside.size, item.icon?.let { icons[it] },
                    move = { to -> beside.getOrNull(to)?.let { send("move_app", mapOf("index" to i, "to" to it)); editing = it } },
                    change = if (deck.pages == null) null else ({ if (item.slider != null) sliding = i else making = i; editing = null }),
                    pages = pages.filter { it.id != item.page },
                    folders = if (item.folder != null) emptyList() else items.filter { it.folder != null && it.folder != item.page },
                    toPage = { p -> send("key_page", mapOf("index" to i, "page" to p)); editing = null },
                    share = if (deck.can("share")) ({ sharing = mapOf("index" to i); editing = null }) else null,
                    remove = { send("remove_app", mapOf("index" to i)); editing = null },
                    close = { editing = null })
            }
        }
        if (adding) AddSheet(installed, icons, requestIcon, { loadInstalled(true) }, { a, args -> send(a, if (deck.pages == null) args else args + ("page" to here)) },
            make = if (deck.pages == null) null else ({ adding = false; making = -1 }),
            folder = if (deck.can("folders") && folder == null) ({ adding = false; foldering = true }) else null,
            slider = if (deck.can("sliders")) ({ adding = false; sliding = -1 }) else null, arrange = { adding = false; arranging = true },
            pagesFor = if (deck.tools?.features?.contains("follow") == true) ({ adding = false; packs = true }) else null,
            scan = if (deck.can("share")) ({ adding = false; scanning = true }) else null, close = { adding = false })
        if (packs) PackSheet(deck, pages, { p -> packs = false; naming = p }) { packs = false }
        making?.let { i ->
            val item = items.getOrNull(i)
            KeyEditor(item, i.takeIf { it >= 0 }, item?.page ?: here, item?.icon?.let { icons[it] }, deck, installed, icons, requestIcon,
                { loadInstalled(false) }) { making = null }
        }
        sliding?.let { i -> SliderSheet(items.getOrNull(i), i.takeIf { it >= 0 }, items.getOrNull(i)?.page ?: here, deck) { sliding = null } }
        if (foldering) FolderSheet(page.id, deck) { foldering = false }
        naming?.let { p -> PageSheet(p.takeIf { it.id.isNotEmpty() }, items.none { it.page == p.id }, deck) { naming = null } }
        if (layouts) LayoutSheet(deck) { layouts = false }
        sharing?.let { ShareSheet(deck, it) { sharing = null } }
        if (scanning) ScanSheet(deck, here) { scanning = false }
    }
}

/** Latest clipboard entry beside the keys (from concept 1, "Key deck"). */
@Composable
private fun ClipPanel(clip: Clip?, copyToPhone: (String) -> Unit, openClipboard: () -> Unit, modifier: Modifier) {
    Card(modifier, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ContentPaste, null, tint = C.textMid, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Clipboard", style = T.section, color = C.textHi)
        }
        Spacer(Modifier.height(12.dp))
        if (clip == null) {
            Text("Copy something on your PC and it shows up here.", style = T.text, color = C.textMid)
        } else {
            Text(if (clip.fromPc) "Copied on PC" else "Sent from this phone", style = T.label, color = C.textMid)
            Spacer(Modifier.height(4.dp))
            Text(clip.text.trim(), style = T.text, color = C.textHi, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        if (clip != null) {
            ActionTile(Icons.Outlined.ContentCopy, "Copy here", { copyToPhone(clip.text) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        ActionTile(Icons.Outlined.ContentPasteGo, "Clipboard", openClipboard, Modifier.fillMaxWidth())
    }
}

/** Long-press menu for a key: move it or take it off. */
@Composable
private fun EditKey(item: LauncherItem, index: Int, count: Int, icon: ImageBitmap?, move: (Int) -> Unit, change: (() -> Unit)?, pages: List<KeyPage>, folders: List<LauncherItem>,
                    toPage: (String) -> Unit, share: (() -> Unit)?, remove: () -> Unit, close: () -> Unit) {
    Scrim(close) {
        Card(Modifier.width(360.dp).verticalScroll(rememberScrollState()), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.slider == null) AppKey(item, icon, {}, Modifier.size(72.dp), showLabel = false, iconSize = 40.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (item.folder != null) "Folder. Removing it puts its ${item.count} keys on the page" else "${if (item.slider != null) "Slider" else "Key"} ${index + 1} of $count", style = T.label, color = C.textMid)
                }
                IconButton(Icons.Outlined.Close, "Close", onClick = close)
            }
            Spacer(Modifier.height(16.dp))
            if (change != null) {
                ActionTile(Icons.Outlined.Edit, if (item.own != null || item.slider != null) "Edit what it does" else "Name, icon and colour", change, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            if (pages.isNotEmpty() || folders.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Move to", style = T.text, color = C.textMid)
                    folders.forEach { f -> Choice(f.name, false, icon = Icons.Outlined.Folder) { toPage(f.folder!!) } }
                    pages.forEach { p -> Choice(p.name, false) { toPage(p.id) } }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.AutoMirrored.Outlined.ArrowBack, "Earlier", { move(index - 1) }, Modifier.weight(1f), enabled = index > 0)
                ActionTile(Icons.AutoMirrored.Outlined.ArrowForward, "Later", { move(index + 1) }, Modifier.weight(1f), enabled = index < count - 1)
            }
            Spacer(Modifier.height(8.dp))
            // Share and Remove side by side, and Done as the X above: four full rows don't fit a phone on its side.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (share != null) ActionTile(Icons.Outlined.QrCode2, "Share", share, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Delete, "Remove", remove, Modifier.weight(1f))
            }
        }
    }
}

/** Pick any app installed on the PC (with its icon), or a built-in key. */
@Composable
private fun AddSheet(
    installed: List<InstalledApp>?,
    icons: Map<String, ImageBitmap>,
    requestIcon: (String) -> Unit,
    refresh: () -> Unit,
    send: Send,
    make: (() -> Unit)?,
    folder: (() -> Unit)?,
    slider: (() -> Unit)?,
    arrange: () -> Unit,
    pagesFor: (() -> Unit)?,
    scan: (() -> Unit)?,
    close: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    Scrim(close) {
        Card(Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.9f), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add to the dock", style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
                IconButton(Icons.Outlined.DashboardCustomize, "Arrange keys and pages", arrange)
                IconButton(Icons.Outlined.Refresh, "Reload the PC's apps", refresh)
                IconButton(Icons.Outlined.Close, "Close", close)
            }
            Spacer(Modifier.height(12.dp))
            Sides(0.55f, 0.45f, Modifier.weight(1f), 20.dp, false, { place ->
                Column(place) {
                    SearchField(query, { query = it }, "Search the PC's apps")
                    Spacer(Modifier.height(8.dp))
                    when {
                        installed == null -> Text("Loading the apps on your PC…", style = T.text, color = C.textMid, modifier = Modifier.padding(8.dp))
                        else -> {
                            val shown = installed.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                            if (shown.isEmpty()) Text("No app called \"$query\" on the PC.", style = T.text, color = C.textMid, modifier = Modifier.padding(8.dp))
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(shown, key = { it.id }) { app ->
                                    val key = "app:${app.id}"
                                    LaunchedEffect(key) { requestIcon(key) }
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(6.dp))
                                            .clickable { send("add_app", mapOf("id" to app.id, "name" to app.name)) }
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val bmp = icons[key]
                                        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                                            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize())
                                            else Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(C.line))
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(app.name, style = T.body, color = C.textHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Icon(Icons.Outlined.Add, "Add ${app.name}", tint = C.accent, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }, { place ->
                Column(place) {
                    if (make != null) {
                        PrimaryButton("Make your own key", make, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                    }
                    // Two beside each other, so the ready-made keys below keep their room.
                    listOf(listOfNotNull(slider?.let { Triple(Icons.Outlined.Tune, "Slider", it) }, folder?.let { Triple(Icons.Outlined.CreateNewFolder, "Folder", it) }),
                        listOfNotNull(pagesFor?.let { Triple(Icons.Outlined.AutoAwesome, "App pages", it) }, scan?.let { Triple(Icons.Outlined.QrCodeScanner, "Scan keys", it) }))
                        .filter { it.isNotEmpty() }.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { (i, name, go) -> ActionTile(i, name, go, Modifier.weight(1f)) } }
                            Spacer(Modifier.height(8.dp))
                        }
                    Text("Ready-made keys", style = T.section, color = C.textHi)
                    Text("Shortcuts the PC presses for you.", style = T.label, color = C.textMid)
                    Spacer(Modifier.height(8.dp))
                    LazyVerticalGrid(GridCells.Adaptive(116.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                        items(KEY_NAMES.entries.toList().size) { i ->
                            val (id, name) = KEY_NAMES.entries.toList()[i]
                            ActionTile(keyIcon(LauncherItem(name, "key", null, id)), name, { send("add_key", mapOf("action" to id)) },
                                Modifier.fillMaxWidth(), stacked = true)
                        }
                    }
                }
            })
        }
    }
}

/** Name a new folder. Its icon and colour come later, like any key's. */
@Composable
private fun FolderSheet(page: String, deck: KeyDeck, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().imePadding()) {
        Scrim(close) {
            Card(Modifier.padding(12.dp).width(420.dp), padding = 20.dp) {
                Text(error ?: "New folder", style = T.title, color = if (error != null) C.hot else C.textHi)
                Spacer(Modifier.height(10.dp))
                Field("Name", name, { name = it.take(40); error = null })
                Spacer(Modifier.height(8.dp))
                Text("Open it and add keys, or move keys into it from their menu.", style = T.text, color = C.textMid)
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Add", { deck.ask("folder_add", mapOf("name" to name.trim(), "page" to page)) { bad -> error = bad; if (bad == null) close() } }, Modifier.width(112.dp), enabled = name.isNotBlank())
            }
        }
    }
}

/** Pages of keys for one app: ready-made ones, or a page of your own that comes up with the app you choose. */
@Composable
private fun PackSheet(deck: KeyDeck, pages: List<KeyPage>, name: (KeyPage) -> Unit, close: () -> Unit) {
    val m = deck.tools ?: return
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { deck.ask("packs", emptyMap()) { error = it } }
    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error ?: "Pages for your apps", style = T.title, color = if (error != null) C.hot else C.textHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("A page comes up by itself while you use its app on the PC, and goes away after. Every key can be changed.", style = T.text, color = C.textMid)
            m.packs.forEach { p ->
                val have = pages.any { it.name == p.name }
                Line {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(p.name, style = T.section, color = C.textHi)
                        Text("${p.keys} shortcuts, for the app's standard keyboard settings", style = T.label, color = C.textMid)
                    }
                    if (have) Text("Added", style = T.text, color = C.textMid, modifier = Modifier.padding(end = 12.dp))
                    else Choice(if (busy == p.id) "Adding…" else "Add", false, icon = Icons.Outlined.Add, enabled = busy == null) {
                        busy = p.id
                        deck.ask("pack_add", mapOf("id" to p.id)) { busy = null; error = it }
                    }
                }
            }
            Line(onClick = { name(KeyPage("", "")) }) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("Another app", style = T.section, color = C.textHi)
                    Text("An empty page you fill with your own keys", style = T.label, color = C.textMid)
                }
                Icon(Icons.Outlined.Add, null, tint = C.textMid, modifier = Modifier.padding(end = 12.dp).size(20.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Also leave Home for the app's page", style = T.text, color = C.textHi, modifier = Modifier.weight(1f))
                OnOff(m.fromHome, "Also leave Home") { m.changeFromHome(it) }
            }
        }
    }
}

@Composable
fun IconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = C.textMid, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, icon: ImageVector = Icons.Outlined.Search, modifier: Modifier = Modifier) {
    val s = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(s).background(C.bg).border(1.dp, C.line, s).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.textMid, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = T.body, color = C.textLow)
            BasicTextField(value, onChange, singleLine = true, textStyle = T.body.copy(color = C.textHi), cursorBrush = SolidColor(C.accent),
                modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Dims the screen behind a centred panel; tapping outside closes it. */
@Composable
fun Scrim(close: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = close),
        contentAlignment = Alignment.Center,
    ) {
        // Solid under the panel, so what is behind it doesn't show through its text.
        Box(Modifier.clip(shape).background(C.surface).clickable(remember { MutableInteractionSource() }, indication = null) {}) { content() }
    }
}
