package org.example.project.pdf

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.*
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AndroidPublishing(workspace: AndroidPdfWorkspace, model: PublishingModel = koinViewModel()) {
    val context = LocalContext.current
    val current = workspace.selected
    val state by model.state.collectAsState()
    LaunchedEffect(current?.id) { current?.let { model.open(it.handle, it.name, workspace = true) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.open(uri.toString()) } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(if (state.result?.pdf == false) "application/json" else "application/pdf")) {
        it?.let { uri -> model.save(uri.toString()) }
    }
    AndroidResultControls(workspace) { show, use ->
        PublishingScreen(model, { picker.launch(arrayOf("application/pdf")) }, { saver.launch(it.name) },
            { androidFilePreview(context, it.handle, it.name, open = show) },
            { androidFilePreview(context, it.handle, it.name, key = it.name, open = show) },
            { result -> result.handle?.let { use(it, result.name) } })
    }
}

internal class AndroidPublishingPort(private val context: Context) : PublishingPort {
    private val input = AndroidInspectionPort(context)
    private var staged: File? = null

    override suspend fun open(handle: String, name: String, workspace: Boolean) = input.open(0, handle, name, workspace)
    override suspend fun inspect(source: InspectSource): PublishingInventory = withContext(Dispatchers.IO) {
        viewerDocument(File(source.handle)).use { publishingInventory(it) { ensureActive() } }
    }

    override suspend fun edit(source: InspectSource, change: PublishingEdit): ByteArray = withContext(Dispatchers.IO) {
        viewerDocument(File(source.handle)).use { doc ->
            changePublishing(doc, change) { ensureActive() }
            val output = ByteArrayOutputStream()
            doc.save(output)
            if (output.size() > 32 * 1024 * 1024) throw InspectionProblem("The result exceeds 32 MiB.")
            output.toByteArray()
        }
    }

    override suspend fun archivePage(source: InspectSource, page: Int): ArchivePage {
        val rendered = input.raster(source, page, ARCHIVE_EDGE)
        return withContext(Dispatchers.Default) {
            val raster = rendered.raster
            val bitmap = scanRasterToBitmap(raster)
            try {
                val bytes = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, bytes)) throw InspectionProblem("Could not encode the archive page.")
                ArchivePage(bytes.toByteArray(), raster.width, raster.height, rendered.widthPoints, rendered.heightPoints)
            } finally { bitmap.recycle() }
        }
    }

    override suspend fun stage(bytes: ByteArray): String {
        val file = File.createTempFile("publishing-", ".stage", context.cacheDir)
        try {
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
            clear()
            staged = file
            return file.absolutePath
        } catch (error: Exception) { file.delete(); throw error }
    }

    override suspend fun save(destination: String, result: Published): Unit = withContext(Dispatchers.IO) {
        val file = staged ?: throw InspectionProblem("Prepare a result first.")
        context.contentResolver.openOutputStream(android.net.Uri.parse(destination), "wt")?.use { sink ->
            file.inputStream().use { it.copyTo(sink) }
        } ?: throw InspectionProblem("Could not save the file.")
    }
    override fun clear() { staged?.delete(); staged = null }
    override fun close() { clear(); input.close() }
}

private fun pk(key: String) = COSName.getPDFName(key)
private fun COSDictionary.dict(key: String) = getDictionaryObject(pk(key)) as? COSDictionary
private fun COSDictionary.array(key: String) = getDictionaryObject(pk(key)) as? COSArray
private fun COSDictionary.name(key: String) = getNameAsString(pk(key)).orEmpty()

private data class NativeTag(val item: COSDictionary, val siblings: COSArray?, val position: Int, val depth: Int)
private fun nativeTags(root: COSDictionary?): List<NativeTag> {
    val seen = mutableSetOf<COSDictionary>()
    val result = mutableListOf<NativeTag>()
    fun visit(element: COSBase?, siblings: COSArray?, position: Int, depth: Int) {
        val node = element as? COSDictionary ?: return
        if (depth > 24 || result.size >= 200 || !seen.add(node) || node.name("S").isBlank()) return
        result += NativeTag(node, siblings, position, depth)
        val array = node.array("K")
        if (array != null) for (index in 0 until array.size().coerceAtMost(600)) visit(array.getObject(index), array, index, depth + 1)
        else visit(node.getDictionaryObject(pk("K")), null, 0, depth + 1)
    }
    if (root != null) {
        val array = root.array("K")
        if (array != null) for (index in 0 until array.size().coerceAtMost(600)) visit(array.getObject(index), array, index, 0)
        else visit(root.getDictionaryObject(pk("K")), null, 0, 0)
    }
    return result
}

private fun canPublish(doc: PDDocument): Boolean = !doc.isEncrypted && doc.signatureDictionaries.isEmpty() &&
    doc.documentCatalog.cosObject.dict("Perms")?.containsKey(pk("DocMDP")) != true

internal fun publishingInventory(doc: PDDocument, check: () -> Unit = {}): PublishingInventory {
    val catalog = doc.documentCatalog.cosObject
    val root = catalog.dict("StructTreeRoot")
    val nodes = nativeTags(root)
    val rows = mutableListOf<InspectRow>()
    fun add(mode: PublishingMode, label: String, result: String) { rows += InspectRow(mode.label, null, label, result) }
    add(PublishingMode.Accessibility, "Document title", if (doc.documentInformation.title.isNullOrBlank()) "Missing" else "Present")
    val lang = doc.documentCatalog.language.orEmpty()
    add(PublishingMode.Accessibility, "Document language", if (lang.isEmpty()) "Missing" else if (publishingLanguageAllowed(lang)) "Present: $lang" else "Unrecognized language tag")
    add(PublishingMode.Accessibility, "Structure and parent tree", if (root == null) "No tree found"
        else if (root.dict("ParentTree") == null) "Parent tree missing" else "Both present. Verify associations and reading order.")
    val flags = catalog.dict("MarkInfo")
    add(PublishingMode.Accessibility, "Marked flag", if (flags?.getBoolean(pk("Marked"), false) == true) "Present" else "Missing")
    val figures = nodes.filter { it.item.name("S") == "Figure" }
    add(PublishingMode.Accessibility, "Figure descriptions", "${figures.count { it.item.getString(pk("Alt")).isNullOrBlank() }} missing out of ${figures.size} Figure tags inspected")
    add(PublishingMode.Accessibility, "Manual review", "Check reading order, meaningful descriptions, artifacts, links, table headers, language changes, and keyboard and screen reader behavior.")
    val intents = catalog.array("OutputIntents")
    val profile = intents?.let { values -> (0 until minOf(values.size(), 20)).any {
        val intent = values.getObject(it) as? COSDictionary
        intent?.name("S") == "GTS_PDFX" && intent.getDictionaryObject(pk("DestOutputProfile")) is COSStream
    } } == true
    add(PublishingMode.Print, "Embedded PDF/X output intent", if (profile) "Present. Confirm the profile with the print provider." else "Missing")
    add(PublishingMode.Print, "Source restrictions", if (canPublish(doc)) "No encryption or signatures detected" else "Encrypted or signed input")
    var boxes = 0
    var nonembedded = 0
    var visitedCount = 0
    val visited = hashSetOf<COSDictionary>()
    fun fonts(resources: PDResources?, depth: Int) {
        if (resources == null || depth > 12 || visitedCount >= 1500 || !visited.add(resources.cosObject)) return
        for (name in resources.fontNames) {
            check()
            if (visitedCount++ >= 1500) return
            val font = resources.getFont(name)
            if (font != null && !font.isEmbedded) nonembedded++
        }
        for (name in resources.xObjectNames) {
            if (visitedCount++ >= 1500) return
            (resources.getXObject(name) as? PDFormXObject)?.let { fonts(it.resources, depth + 1) }
        }
    }
    val cap = minOf(doc.numberOfPages, 100)
    for (index in 0 until cap) {
        check()
        val page = doc.getPage(index)
        val raw = page.cosObject
        if (raw.containsKey(pk("TrimBox")) == raw.containsKey(pk("ArtBox"))) boxes++
        fonts(page.resources, 0)
    }
    add(PublishingMode.Print, "Page boxes", "$boxes of $cap inspected pages have both or neither of TrimBox and ArtBox.")
    add(PublishingMode.Print, "Font resources", "$nonembedded unembedded font resources found on inspected pages and form objects.")
    add(PublishingMode.Print, "Scope", "Inspection stops at 100 pages, 1,500 resource visits and 12 levels. Resource checks do not prove that a font is used. Verify containment, ink and printer conditions externally.")
    return PublishingInventory(nodes.mapIndexed { index, node ->
        PublishingTag(index, "  ".repeat(node.depth) + node.item.name("S"), node.item.getString(pk("Alt")).orEmpty().take(500))
    }, rows, canPublish(doc), root != null)
}

private fun COSArray.items() = (0 until size()).map { get(it) }

internal fun changePublishing(doc: PDDocument, change: PublishingEdit, check: () -> Unit = {}) {
    if (!canPublish(doc)) throw InspectionProblem("Choose an unsigned and unlocked PDF.")
    val catalog = doc.documentCatalog.cosObject
    if (change.operation != "tag") {
        val tag = nativeTags(catalog.dict("StructTreeRoot")).getOrNull(change.id) ?: throw InspectionProblem("The selected tag is unavailable.")
        if (change.operation == "alt") {
            if (tag.item.name("S") != "Figure" || !publishingAltAllowed(change.value)) throw InspectionProblem("Choose a Figure tag and enter plain alternative text.")
            if (change.value.isBlank()) tag.item.removeItem(pk("Alt")) else tag.item.setString(pk("Alt"), change.value)
        } else {
            val siblings = tag.siblings ?: throw InspectionProblem("This tag has no movable siblings.")
            val target = tag.position + when (change.operation) { "up" -> -1; "down" -> 1; else -> throw InspectionProblem("Unknown tag edit.") }
            val sibling = target.takeIf { it in 0 until siblings.size() }?.let { siblings.getObject(it) as? COSDictionary }
            if (sibling == null || sibling.name("S").isBlank()) throw InspectionProblem("There is no neighboring tag at that position.")
            val current = siblings.get(tag.position)
            siblings.set(tag.position, siblings.get(target))
            siblings.set(target, current)
        }
        return
    }
    if (catalog.dict("StructTreeRoot") != null || catalog.dict("MarkInfo")?.getBoolean(pk("Marked"), false) == true ||
        doc.numberOfPages !in 1..100) throw InspectionProblem("Page-level tagging requires a simple untagged PDF of up to 100 pages.")
    val tree = COSDictionary().apply { setName(pk("Type"), "StructTreeRoot") }
    val documentTag = COSDictionary().apply { setName(pk("Type"), "StructElem"); setName(pk("S"), "Document"); setItem(pk("P"), tree) }
    val sections = COSArray()
    val numbers = COSArray()
    val token = Regex("(?:^|\\s)(?:BMC|BDC|EMC)(?:\\s|$)")
    fun marker(raw: String): COSStream = doc.document.createCOSStream().apply {
        createOutputStream().use { it.write(raw.encodeToByteArray()) }
    }
    for ((index, page) in doc.pages.withIndex()) {
        check()
        val raw = page.cosObject
        if (page.annotations.isNotEmpty() || raw.containsKey(pk("StructParents")) ||
            page.resources?.xObjectNames?.any { page.resources.getXObject(it) is PDFormXObject } == true)
            throw InspectionProblem("Page-level tagging cannot wrap annotations, Form XObjects, or already tagged content.")
        val contents = raw.getDictionaryObject(pk("Contents"))
        val entries = if (contents is COSArray) contents.items() else listOfNotNull(raw.getItem(pk("Contents")))
        if (entries.size > 60) throw InspectionProblem("Page content has too many streams.")
        var total = 0
        for (entry in entries) {
            val stream = (if (entry is COSObject) entry.getObject() else entry) as? COSStream ?: throw InspectionProblem("Unsupported content stream.")
            if (stream.getDictionaryObject(pk("DecodeParms")) != null)
                throw InspectionProblem("Unsupported decode parameters.")
            val filter = stream.getDictionaryObject(pk("Filter"))
            val rawInput = stream.createRawInputStream()
            val data = when (filter) {
                null -> rawInput
                pk("FlateDecode") -> InflaterInputStream(rawInput)
                else -> { rawInput.close(); throw InspectionProblem("Page content uses an unsupported encoding.") }
            }
            data.use {
                val bytes = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    check()
                    val count = it.read(chunk)
                    if (count < 0) break
                    total += count
                    if (total > 2 * 1024 * 1024) throw InspectionProblem("Decoded page content exceeds 2 MiB.")
                    bytes.write(chunk, 0, count)
                }
                if (token.containsMatchIn(bytes.toByteArray().decodeToString())) throw InspectionProblem("Existing marked content needs manual tagging.")
            }
        }
        val section = COSDictionary().apply {
            setName(pk("Type"), "StructElem"); setName(pk("S"), "Sect")
            setItem(pk("P"), documentTag); setItem(pk("Pg"), raw); setInt(pk("K"), 0)
        }
        raw.setItem(pk("Contents"), COSArray().apply {
            add(marker("/Sect <</MCID 0>> BDC\n"))
            entries.forEach { add(it) }
            add(marker("\nEMC\n"))
        })
        raw.setInt(pk("StructParents"), index)
        sections.add(section)
        numbers.add(COSInteger.get(index.toLong()))
        numbers.add(COSArray().apply { add(section) })
    }
    documentTag.setItem(pk("K"), sections)
    tree.setItem(pk("K"), documentTag)
    tree.setItem(pk("ParentTree"), COSDictionary().apply { setItem(pk("Nums"), numbers) })
    tree.setInt(pk("ParentTreeNextKey"), doc.numberOfPages)
    catalog.setItem(pk("StructTreeRoot"), tree)
    val mark = catalog.dict("MarkInfo") ?: COSDictionary().also { catalog.setItem(pk("MarkInfo"), it) }
    mark.setBoolean(pk("Marked"), true)
}
