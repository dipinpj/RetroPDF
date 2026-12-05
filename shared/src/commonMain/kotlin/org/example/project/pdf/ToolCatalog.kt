package org.example.project.pdf

import androidx.compose.ui.graphics.vector.ImageVector

/** A screen on Home. Each tool owns several actions, which are searchable on their own. */
internal enum class PdfTool(val title: String, val description: String, val category: ToolCategory) {
    Merge("Merge PDF", "Combine files into one", ToolCategory.Organize),
    Split("Split PDF", "Separate pages or ranges", ToolCategory.Organize),
    Extract("Extract pages", "Keep only the pages you need", ToolCategory.Organize),
    Organize("Organize pages", "Reorder, delete, or insert", ToolCategory.Organize),
    Rotate("Rotate PDF", "Turn pages upright", ToolCategory.Organize),
    Layout("Page layout", "Crop, resize, or print layouts", ToolCategory.Organize),

    Stamps("Stamps & annotations", "Numbers, stamps, and markup", ToolCategory.Edit),
    Watermark("Watermark", "Add text across pages", ToolCategory.Edit),
    Forms("PDF forms", "Fill, create, or flatten fields", ToolCategory.Edit),

    Images("Image to PDF", "Turn photos into a PDF", ToolCategory.Convert),
    Scan("Scan & OCR", "Clean scans and read text", ToolCategory.Convert),
    Convert("Convert to PDF", "Word, Excel, slides, text, ebooks", ToolCategory.Convert),
    Export("Convert from PDF", "Images, Word, slides, tables", ToolCategory.Convert),

    Protect("Protect PDF", "Lock with a password", ToolCategory.Protect),
    Security("Redact & sign", "Hide content, sign, or verify", ToolCategory.Protect),

    Compress("Compress PDF", "Make the file smaller", ToolCategory.Optimize),
    Optimize("Optimize & inspect", "Clean up, repair, inspect", ToolCategory.Optimize),
    Inspect("Extract & compare", "Pull out data or compare versions", ToolCategory.Optimize),
    Publishing("Accessibility & publishing", "Tags, PDF/A and print checks", ToolCategory.Optimize),
}

internal val PdfTool.icon: ImageVector
    get() = when (this) {
        PdfTool.Merge -> ToolkitIcons.Merge
        PdfTool.Split -> ToolkitIcons.Split
        PdfTool.Extract -> ToolkitIcons.Extract
        PdfTool.Organize -> ToolkitIcons.Organize
        PdfTool.Rotate -> ToolkitIcons.Rotate
        PdfTool.Layout -> ToolkitIcons.Layout
        PdfTool.Stamps -> ToolkitIcons.Stamp
        PdfTool.Watermark -> ToolkitIcons.Watermark
        PdfTool.Forms -> ToolkitIcons.Form
        PdfTool.Images -> ToolkitIcons.Image
        PdfTool.Scan -> ToolkitIcons.Scan
        PdfTool.Convert -> ToolkitIcons.ConvertIn
        PdfTool.Export -> ToolkitIcons.ConvertOut
        PdfTool.Protect -> ToolkitIcons.Lock
        PdfTool.Security -> ToolkitIcons.Signature
        PdfTool.Compress -> ToolkitIcons.Compress
        PdfTool.Optimize -> ToolkitIcons.Optimize
        PdfTool.Inspect -> ToolkitIcons.Compare
        PdfTool.Publishing -> ToolkitIcons.Accessibility
    }

/**
 * Something a person can search for. [destination] is a [PdfTool] name or another
 * shell destination such as "link".
 */
internal data class CatalogAction(
    val title: String,
    val destination: String,
    val category: ToolCategory,
    val icon: ImageVector,
    val keywords: String = "",
) {
    val id: String get() = "$destination/$title"
}

private fun PdfTool.action(title: String, keywords: String = "") =
    CatalogAction(title, name, category, icon, keywords)

/** Link import lives in the catalog rather than on Home. */
internal val OpenFromLink = CatalogAction(
    "Open PDF from link", "link", ToolCategory.Convert, ToolkitIcons.Globe, "url web download https address internet",
)

internal val catalogActions: List<CatalogAction> = buildList {
    with(PdfTool.Merge) { add(action("Merge PDFs", "combine join append concatenate")); add(action("Interleave two PDFs", "alternate front back duplex")) }
    with(PdfTool.Split) {
        add(action("Split PDF", "separate divide cut break")); add(action("Split into single pages", "every page individual each"))
        add(action("Split into equal groups", "fixed size chunks"))
    }
    with(PdfTool.Extract) { add(action("Extract pages", "select keep save pages")); add(action("Extract odd or even pages", "alternate")) }
    with(PdfTool.Organize) {
        add(action("Reorder pages", "move drag sort arrange")); add(action("Delete pages", "remove"))
        add(action("Duplicate pages", "copy")); add(action("Insert pages", "add another pdf"))
        add(action("Replace pages", "swap substitute")); add(action("Add blank pages", "empty insert"))
        add(action("Reverse page order", "backwards flip order"))
    }
    with(PdfTool.Rotate) { add(action("Rotate pages", "turn orientation landscape portrait upside")) }
    with(PdfTool.Layout) {
        add(action("Crop pages", "cut margin trim")); add(action("Trim white borders", "auto crop whitespace"))
        add(action("Resize to A4 or Letter", "page size paper scale")); add(action("Scale content", "zoom shrink enlarge"))
        add(action("Add margins", "padding border space")); add(action("Make page sizes consistent", "uniform same size"))
        add(action("Several pages per sheet", "n-up 2-up 4-up print")); add(action("Split a two-page spread", "spread half book scan"))
        add(action("Booklet printing order", "imposition fold saddle"))
    }
    with(PdfTool.Stamps) {
        add(action("Page numbers", "number paginate pagination")); add(action("Headers and footers", "header footer text"))
        add(action("Dates, stamps and labels", "approved draft confidential date label")); add(action("Barcodes", "barcode code128 qr"))
        add(action("Bates numbering", "legal discovery")); add(action("Highlight, underline, strike", "markup annotate"))
        add(action("Draw and add shapes", "ink freehand rectangle circle arrow")); add(action("Comments", "note sticky annotate"))
        add(action("Image watermark", "logo picture overlay"))
    }
    with(PdfTool.Watermark) { add(action("Text watermark", "stamp confidential draft overlay")) }
    with(PdfTool.Forms) {
        add(action("Fill a form", "acroform fields fill in")); add(action("Create form fields", "text field checkbox dropdown"))
        add(action("Import or export form data", "fdf json xfdf data")); add(action("Flatten a form", "lock fields static"))
    }
    with(PdfTool.Images) { add(action("Images to PDF", "jpg jpeg png photo picture camera gallery")) }
    with(PdfTool.Scan) {
        add(action("Scan documents", "camera scanner photo document")); add(action("Straighten and fix perspective", "deskew edges crop"))
        add(action("Improve contrast", "enhance clean")); add(action("Recognize text (OCR)", "ocr searchable text recognition"))
    }
    with(PdfTool.Convert) {
        add(action("Word to PDF", "docx doc microsoft")); add(action("Excel to PDF", "xlsx spreadsheet"))
        add(action("PowerPoint to PDF", "pptx slides presentation")); add(action("Text to PDF", "txt plain"))
        add(action("Markdown or HTML to PDF", "md html web")); add(action("EPUB to PDF", "ebook book"))
    }
    with(PdfTool.Export) {
        add(action("PDF to JPG or PNG", "image picture export png jpeg webp tiff")); add(action("PDF to Word", "docx doc"))
        add(action("PDF to PowerPoint", "pptx slides")); add(action("PDF to text", "txt markdown html"))
        add(action("Extract tables to Excel or CSV", "xlsx spreadsheet table csv"))
    }
    with(PdfTool.Protect) { add(action("Add a password", "encrypt lock secure protect")); add(action("Set print and copy permissions", "restrict")) }
    with(PdfTool.Security) {
        add(action("Remove password", "unlock decrypt open")); add(action("Redact content", "black out hide censor"))
        add(action("Sign a PDF", "signature e-sign handwritten")); add(action("Sign with a certificate", "digital pkcs12 p12 pfx"))
        add(action("Verify signatures", "validate check digital")); add(action("Remove hidden data", "sanitize javascript clean"))
    }
    with(PdfTool.Compress) { add(action("Compress PDF", "reduce size smaller shrink optimize mb kb")) }
    with(PdfTool.Optimize) {
        add(action("Remove metadata", "privacy author info clean")); add(action("Convert to grayscale", "black white gray"))
        add(action("Repair a PDF", "fix broken corrupt recover")); add(action("Inspect fonts and images", "info details properties"))
        add(action("Downsample images", "resolution dpi")); add(action("Fast web view", "linearize"))
    }
    with(PdfTool.Inspect) {
        add(action("Extract images", "pictures photos export")); add(action("Extract attachments", "embedded files"))
        add(action("Compare two PDFs", "diff difference changes versions")); add(action("Extract links and bookmarks", "urls outline"))
    }
    with(PdfTool.Publishing) {
        add(action("Set title and language", "metadata accessibility")); add(action("Accessibility check", "pdf/ua tags screen reader"))
        add(action("Archive as PDF/A", "pdfa archive long term")); add(action("Print check (PDF/X)", "pdfx print prepress"))
    }
}

/** Ranks actions and tools for a free-text query. Every word must match somewhere. */
internal fun searchCatalog(query: String, extra: List<CatalogAction>): List<CatalogAction> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val toolEntries = PdfTool.entries.map { CatalogAction(it.title, it.name, it.category, it.icon, it.description) }
    val all = (toolEntries + extra + catalogActions).distinctBy { it.id }
    return all.mapNotNull { action ->
        val title = action.title.lowercase()
        val tool = PdfTool.entries.firstOrNull { it.name == action.destination }?.title?.lowercase().orEmpty()
        val haystack = "$title $tool ${action.keywords} ${action.category.label.lowercase()}"
        if (!words.all { haystack.contains(it) }) return@mapNotNull null
        val score = words.sumOf { word ->
            when {
                title.startsWith(word) -> 4
                title.split(' ').any { it.startsWith(word) } -> 3
                title.contains(word) -> 2
                else -> 1
            }.toInt()
        }
        action to score
    }.sortedByDescending { it.second }.take(30).map { it.first }
}
