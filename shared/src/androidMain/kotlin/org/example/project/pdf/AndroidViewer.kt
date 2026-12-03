package org.example.project.pdf

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun AndroidPdfPreview(path: String, name: String, firstPage: Int = 0, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember(path) { mutableStateOf<Result<ViewerSource>?>(null) }
    var temp by remember(path) { mutableStateOf<File?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember(path, firstPage) { mutableIntStateOf(firstPage + 1) }
    var pageInput by remember(page) { mutableStateOf(page.toString()) }
    var action by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var spread by remember { mutableStateOf(false) }
    var cover by remember { mutableStateOf(true) }
    var rtl by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    var external by remember { mutableStateOf<String?>(null) }
    var query by remember(path) { mutableStateOf("") }
    var search by remember(path) { mutableStateOf<ViewerSearch?>(null) }
    var matchIndex by remember(path) { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf<Job?>(null) }
    var busyOutput by remember { mutableStateOf(false) }
    val source = loaded?.getOrNull()

    LaunchedEffect(path, retry) {
        loaded = null
        val file = File.createTempFile("pdf-viewer-", ".pdf", context.cacheDir)
        temp = file
        try {
            loaded = Result.success(openViewer(context, path, file))
            page = page.coerceIn(1, loaded?.getOrNull()?.count ?: 1)
        } catch (error: CancellationException) {
            file.delete()
            throw error
        } catch (error: Exception) {
            file.delete()
            loaded = Result.failure(error)
        }
    }
    DisposableEffect(path, temp) {
        val file = temp
        onDispose { file?.delete() }
    }

    fun navigate(target: ViewerTarget) {
        target.page?.let { page = it; panel = ""; action = null }
        target.url?.let { external = it; action = null }
    }

    fun match(index: Int) {
        val item = search?.matches?.getOrNull(index) ?: return
        matchIndex = index
        page = item.page
    }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name, modifier = Modifier.weight(1f).padding(6.dp), maxLines = 2, style = MaterialTheme.typography.titleMedium)
                    TextButton(dismiss) { Text("Close") }
                }
                action?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 4.dp)) }
                if (source == null) {
                    val error = loaded?.exceptionOrNull()
                    Text(when (error) {
                        null -> "Loading preview…"
                        is SecurityException, is com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException ->
                            "This PDF is protected. Unlock it before previewing."
                        is InspectionProblem -> error.message.orEmpty()
                        else -> "The preview could not open this PDF."
                    })
                    if (error != null) TextButton({ retry++ }) { Text("Retry") }
                } else BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth
                    val twoPages = spread && wide >= 620.dp
                    val rows = remember(source.count, twoPages, cover) {
                        buildList {
                            var number = 1
                            while (number <= source.count) {
                                val row = viewerSpread(number, source.count, twoPages, cover)
                                add(row)
                                number = row.last() + 1
                            }
                        }
                    }
                    val list = rememberLazyListState()
                    val horizontal = rememberScrollState()
                    val visiblePage = rows.getOrNull(list.firstVisibleItemIndex)?.first() ?: page
                    LaunchedEffect(page, rows, panel) {
                        if (panel.isEmpty()) {
                            val target = rows.indexOfFirst { page in it }
                            if (target >= 0 && target != list.firstVisibleItemIndex) list.scrollToItem(target)
                        }
                    }
                    val panelLinks by produceState<List<ViewerLink>>(emptyList(), source, page, panel) {
                        value = emptyList()
                        if (panel == "Links") value = try { viewerLinks(source.file, page) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                    }
                    val pageText by produceState<String?>(null, source, page, panel) {
                        value = null
                        if (panel == "Selectable page text") value = try { viewerSelectableText(source, page) }
                        catch (e: CancellationException) { throw e }
                        catch (error: Exception) { error.message ?: "Could not read the page text." }
                    }
                    Column(Modifier.fillMaxSize()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            TextButton({
                                if (panel.isEmpty()) page = visiblePage
                                panel = if (panel == "More") "" else "More"
                            }) { Text("Viewer options") }
                        }
                        Text("Page ${if (panel.isEmpty()) visiblePage else page} of ${source.count}")
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (panel.isEmpty()) {
                                LazyColumn(
                                    Modifier.fillMaxSize().pointerInput(source) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            do {
                                                val event = awaitPointerEvent()
                                                if (event.changes.count { it.pressed && it.previousPressed } >= 2) {
                                                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 2.5f)
                                                    event.changes.forEach { it.consume() }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        }
                                    }.horizontalScroll(horizontal).width(wide * zoom),
                                    state = list,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(rows, key = { it.first() }) { row ->
                                        val order = if (rtl) row.reversed() else row
                                        val width = (wide * zoom - 8.dp * (order.size - 1)) / order.size
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            for (number in order) key(source.file, number) {
                                                val hit = search?.matches?.getOrNull(matchIndex)?.takeIf { it.page == number }?.boxes.orEmpty()
                                                ViewerCanvas(source, number, width, 1.8f, hit, ::navigate)
                                            }
                                        }
                                    }
                                }
                            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                when (panel) {
                                    "More" -> {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            for (option in listOf("Find text", "Go to page", "Bookmarks", "Links", "Thumbnails", "Selectable page text")) {
                                                OutlinedButton({ panel = option }) { Text(option) }
                                            }
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(spread, { spread = !spread }, label = { Text("Two-page view") })
                                            if (spread) {
                                                FilterChip(cover, { cover = !cover }, label = { Text("Keep cover separate") })
                                                FilterChip(rtl, { rtl = !rtl }, label = { Text("Right-to-left") })
                                            }
                                        }
                                        if (spread && !twoPages) Text("Single-page view on this screen size.")
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton({
                                                busyOutput = true
                                                scope.launch {
                                                    try { printViewerFile(context, source, name) }
                                                    catch (e: CancellationException) { throw e }
                                                    catch (e: Exception) { action = e.message ?: "System printing is unavailable." }
                                                    finally { busyOutput = false }
                                                }
                                            }, enabled = !busyOutput) { Text("Print PDF") }
                                            OutlinedButton({
                                                busyOutput = true
                                                scope.launch {
                                                    try { shareViewerFile(context, source, name) }
                                                    catch (e: CancellationException) { throw e }
                                                    catch (_: Exception) { action = "Sharing is unavailable on this device." }
                                                    finally { busyOutput = false }
                                                }
                                            }, enabled = !busyOutput) { Text("Share PDF") }
                                        }
                                    }
                                    "Find text" -> {
                                        OutlinedTextField(query, { query = it.take(140); search = null; searching?.cancel(); searching = null },
                                            modifier = Modifier.fillMaxWidth(), label = { Text("Search selectable text") }, singleLine = true)
                                        FlowRow {
                                            Button({
                                                searching = scope.launch {
                                                    try {
                                                        val found = searchViewer(source, query)
                                                        search = found
                                                        matchIndex = 0
                                                        if (found.matches.isNotEmpty()) page = found.matches.first().page
                                                    } catch (e: CancellationException) { throw e }
                                                    catch (_: Exception) { action = "Could not search this PDF." }
                                                    finally { searching = null }
                                                }
                                            }, enabled = query.isNotBlank() && searching == null) { Text("Find") }
                                            if (searching != null) TextButton({ searching?.cancel(); searching = null }) { Text("Cancel search") }
                                        }
                                        search?.let { found ->
                                            val count = found.matches.size
                                            Text(when {
                                                count > 0 -> "Match ${matchIndex + 1} of $count" + if (found.limited) " (search limit reached)" else ""
                                                !found.hasText -> "No selectable text in the searched pages. Scans may need OCR."
                                                found.limited -> "No matches within the search limit."
                                                else -> "No matches."
                                            })
                                            found.matches.getOrNull(matchIndex)?.let { hit ->
                                                SelectionContainer { Text("Page ${hit.page} · ${hit.excerpt}") }
                                                FlowRow {
                                                    TextButton({ match((matchIndex - 1 + count) % count) }) { Text("Previous match") }
                                                    TextButton({ match((matchIndex + 1) % count) }) { Text("Next match") }
                                                    TextButton({ panel = "" }) { Text("Show highlighted page") }
                                                }
                                            }
                                        }
                                    }
                                    "Go to page" -> {
                                        OutlinedTextField(pageInput, { pageInput = it.filter(Char::isDigit).take(7) },
                                            label = { Text("Page number") }, singleLine = true)
                                        Button({
                                            val n = pageInput.toIntOrNull()
                                            if (n != null && n in 1..source.count) navigate(ViewerTarget(page = n))
                                            else action = "Enter a page from 1 to ${source.count}."
                                        }) { Text("Go") }
                                    }
                                    "Bookmarks" -> {
                                        if (source.bookmarks.isEmpty()) Text("No usable bookmarks.")
                                        for (bookmark in source.bookmarks) TextButton({ navigate(bookmark.target) }) { Text(bookmark.label) }
                                    }
                                    "Links" -> {
                                        if (panelLinks.isEmpty()) Text("No supported links on this page.")
                                        for (link in panelLinks) TextButton({ navigate(link.target) }) { Text(link.label) }
                                    }
                                    "Selectable page text" -> SelectionContainer {
                                        Text(pageText?.ifBlank { "No selectable text on this page." } ?: "Loading text…")
                                    }
                                    "Thumbnails" -> {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            for (number in maxOf(1, page - 2)..minOf(source.count, page + 2)) {
                                                OutlinedButton({ navigate(ViewerTarget(page = number)) }) {
                                                    Column {
                                                        ViewerCanvas(source, number, 80.dp, .2f, emptyList(), null)
                                                        Text("Page $number")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                TextButton({ panel = ""; action = null }) { Text("Back to pages") }
                            }
                        }
                    }
                }
                external?.let { address ->
                    AlertDialog(onDismissRequest = { external = null }, title = { Text("Open external link?") },
                        text = { Text(address) }, confirmButton = { Button({
                            external = null
                            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                            catch (_: Exception) { action = "No browser is available." }
                        }) { Text("Open link") } }, dismissButton = { TextButton({ external = null }) { Text("Cancel") } })
                }
            }
        }
    }
}

@Composable
private fun ViewerCanvas(
    source: ViewerSource, page: Int, width: Dp, zoom: Float, matches: List<ViewerBox>, navigate: ((ViewerTarget) -> Unit)?,
) {
    val context = LocalContext.current
    var image by remember(source, page, zoom) { mutableStateOf<Bitmap?>(null) }
    var error by remember(source, page, zoom) { mutableStateOf(false) }
    val links by produceState<List<ViewerLink>>(emptyList(), source, page, navigate == null) {
        if (navigate != null) value = try { viewerLinks(source.file, page) }
        catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    LaunchedEffect(source, page, zoom) {
        try { image = renderPdfPage(context, source.file.absolutePath, page - 1,
            if (zoom < .25f) 170 else (950 * zoom).toInt().coerceIn(760, 1750)).first }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val bitmap = image
    val latestNavigate by rememberUpdatedState(navigate)
    DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
    if (bitmap == null) {
        Box(Modifier.width(width).aspectRatio(.707f), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(if (error) "Page $page could not be displayed." else "Loading page $page…")
        }
        return
    }
    Box(Modifier.width(width).aspectRatio(bitmap.width.toFloat() / bitmap.height).then(
        if (navigate == null || links.isEmpty()) Modifier else Modifier.pointerInput(links) {
            detectTapGestures { point ->
                val x = point.x / size.width
                val y = point.y / size.height
                links.firstOrNull { link -> link.box?.let { x in it.x..it.x + it.width && y in it.y..it.y + it.height } == true }
                    ?.target?.let { latestNavigate?.invoke(it) }
            }
        }
    )) {
        Image(bitmap.asImageBitmap(), "Page $page preview", Modifier.fillMaxSize())
        if (matches.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            for (box in matches) drawRect(Color(0x80F2B300),
                Offset(box.x * size.width, box.y * size.height), Size(box.width * size.width, box.height * size.height))
        }
    }
}
