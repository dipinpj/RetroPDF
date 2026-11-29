package org.example.project.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun SecurityControls(
    options: SecurityOptions, pages: Int, enabled: Boolean, imageName: String?, certificate: String?, web: Boolean,
    pickImage: () -> Unit, pickCertificate: () -> Unit, preview: (OrganizedPage) -> PdfFilePreview?,
    update: (SecurityOptions) -> Unit, command: (SplitSelection) -> Unit, apply: () -> Unit,
) {
    var picker by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val action = options.action
    OutlinedButton({ picker = !picker }, enabled = enabled) { Text(action.label + if (picker) " ▴" else " ▾") }
    if (picker) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecurityAction.entries.forEach { next ->
            FilterChip(next == action, {
                picker = false
                if (next != action) update(options.copy(action = next, areas = emptyList(), image = false))
            }, enabled = enabled, label = { Text(next.label) })
        }
    }
    if (action == SecurityAction.Sign) {
        if (web) {
            Text("Signing with a certificate is available in the Android app.")
        } else {
            var password by remember { mutableStateOf("") }
            Button(pickCertificate, enabled = enabled) { Text(if (certificate == null) "Choose PKCS#12 file" else "Replace certificate") }
            certificate?.let { Text(it) }
            OutlinedTextField(password, { password = it.take(127) }, Modifier.fillMaxWidth(),
                label = { Text("Certificate password") }, enabled = enabled, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
            Text("Use a PKCS#12 file containing one private key and its certificate. The key stays on this device.")
            Button({ confirm = true }, enabled = enabled && certificate != null) { Text("Review digital signing") }
            if (confirm) SecurityConfirm("Sign this PDF?",
                "Use the selected certificate and private key to sign a copy of this document.",
                { confirm = false }) {
                confirm = false
                val request = SplitSelection.Sign(password)
                password = ""
                command(request)
            }
        }
        return
    }
    if (action == SecurityAction.Verify) {
        Text("Check signed bytes, certificate trust, and timestamp separately. Verification runs offline.")
        Button(apply, enabled = enabled) { Text("Verify signatures") }
        return
    }
    if (action == SecurityAction.Sanitize) {
        SecurityCheck("Document metadata", options.metadata, enabled && !options.layers) { update(options.copy(metadata = it)) }
        SecurityCheck("Attachments and file associations", options.attachments, enabled && !options.layers) { update(options.copy(attachments = it)) }
        SecurityCheck("Document and annotation actions", options.actions, enabled && !options.layers) { update(options.copy(actions = it)) }
        SecurityCheck("Hidden layers and other non-rendered data", options.layers, enabled) { update(options.copy(layers = it)) }
        Text(if (options.layers) "Rebuilds every page as an image using the default layer view. All original metadata, attachments, and interactive objects are discarded."
            else "Removes selected PDF structures. Visible text and images may still contain sensitive information.")
    }
    if (action == SecurityAction.Redact || action == SecurityAction.Visible) {
        if (action == SecurityAction.Visible) {
            SecurityCheck("Use a PNG or JPEG signature", options.image, enabled) { update(options.copy(image = it, areas = emptyList())) }
            if (options.image) {
                OutlinedButton(pickImage, enabled = enabled) { Text(if (imageName == null) "Choose signature image" else "Replace signature image") }
                imageName?.let { Text(it) }
            }
            Text("This adds a visible mark. Certificate signing is a separate action.")
        } else Text("Drag boxes over sensitive content. The new PDF uses page images. Searchable text, links, forms, and original hidden data are discarded.")
        SecurityAreaEditor(options, pages, enabled, preview, update)
    }
    val issue = securityIssue(options, pages)
    if (issue == SplitValidation.Issue.SecurityRasterLimit) Text(SplitValidation.Invalid(issue).message(pages), color = MaterialTheme.colorScheme.error)
    val description = when {
        action == SecurityAction.Redact -> "Permanently cover ${options.areas.size} ${if (options.areas.size == 1) "marked area" else "marked areas"} on page(s) " +
            options.areas.map { it.page }.distinct().sorted().joinToString() +
            ". All $pages pages will be rebuilt as images. Review the areas before applying."
        options.usesRaster() -> "Build an image-only copy of all $pages pages. Hidden layers and other non-rendered data will be removed."
        action == SecurityAction.Sanitize -> "Remove the selected structures from a new copy. Visible text and images will remain."
        else -> "Add your visible signature to the marked page locations. Confirm that you want to apply this mark."
    }
    Button({ confirm = true }, enabled = enabled && issue == null &&
        (action != SecurityAction.Visible || !options.image || imageName != null)) { Text("Review changes") }
    if (confirm) SecurityConfirm(action.label, description, { confirm = false }) {
        confirm = false
        apply()
    }
}

@Composable
private fun SecurityAreaEditor(options: SecurityOptions, count: Int, enabled: Boolean,
                               preview: (OrganizedPage) -> PdfFilePreview?, update: (SecurityOptions) -> Unit) {
    var pageText by remember { mutableStateOf("1") }
    var coordinates by remember { mutableStateOf(false) }
    var values by remember { mutableStateOf(listOf("15", "15", "60", "35")) }
    var live by remember { mutableStateOf(emptyList<StampPoint>()) }
    val page = pageText.toIntOrNull()?.takeIf { it in 1..count }
    val type = if (options.action == SecurityAction.Visible && !options.image) StampAction.Ink else StampAction.Square
    val add: (List<StampPoint>) -> Unit = { points ->
        if (enabled && page != null && options.areas.size < 100 && points.size >= 2 &&
            (type == StampAction.Ink || points[0].x != points[1].x && points[0].y != points[1].y)) {
            update(options.copy(areas = options.areas + StampMark(type, page, points, 2)))
        }
    }
    OutlinedTextField(pageText, { pageText = it.take(5) }, Modifier.fillMaxWidth(),
        label = { Text("Page (1–$count)") }, singleLine = true, enabled = enabled)
    if (page != null) MarkCanvas(preview(OrganizedPage(page, 0, page)), options.areas.filter { it.page == page },
        type, 2, live, { live = it }, enabled && options.areas.size < 100,
        exactBounds = type == StampAction.Square, finish = add)
    if (type == StampAction.Square) {
        TextButton({ coordinates = !coordinates }, enabled = enabled) { Text(if (coordinates) "Hide coordinates" else "Enter coordinates") }
        if (coordinates) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Start X (%)", "Start Y (%)", "End X (%)", "End Y (%)").forEachIndexed { index, label ->
                    OutlinedTextField(values[index], { text ->
                        values = values.toMutableList().apply { set(index, text.take(8)) }
                    }, Modifier.width(130.dp), label = { Text(label) }, enabled = enabled, singleLine = true)
                }
            }
            val parsed = values.map { it.toFloatOrNull()?.takeIf { n -> n in 0f..100f } }
            TextButton({
                add(parsed.chunked(2).map { StampPoint(it[0]!! / 100, it[1]!! / 100) })
            }, enabled = enabled && page != null && parsed.all { it != null }) { Text("Mark area") }
        }
    } else Text("Draw your signature on the page. Use the image option for keyboard placement.")
    if (options.areas.isNotEmpty()) {
        Text("${options.areas.size} marked areas")
        TextButton({ update(options.copy(areas = options.areas.dropLast(1))) }, enabled = enabled) { Text("Undo last mark") }
        options.areas.takeLast(10).forEachIndexed { offset, mark ->
            val index = options.areas.size - minOf(10, options.areas.size) + offset
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Page ${mark.page}")
                TextButton({
                    update(options.copy(areas = options.areas.filterIndexed { i, _ -> i != index }))
                }, enabled = enabled) { Text("Remove mark") }
            }
        }
    }
}

@Composable
private fun SecurityCheck(label: String, checked: Boolean, enabled: Boolean, update: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, update, enabled = enabled)
        Text(label)
    }
}

@Composable
private fun SecurityConfirm(title: String, description: String, dismiss: () -> Unit, apply: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(description) },
        confirmButton = { Button(apply) { Text("Confirm and apply") } },
        dismissButton = { TextButton(dismiss) { Text("Go back") } })
}
