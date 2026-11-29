package org.example.project.pdf

import kotlin.test.*

class PdfFormsTest {
    @Test fun validatesTypesRequiredFieldsAndNewWidgets() {
        val required = field("customer", FormKind.Text).copy(required = true, maxLength = 8)
        assertFailsWith<FormProblem> { validateFormValue(required, "", requireFilled = true) }
        assertFailsWith<FormProblem> { validateFormValue(required, "123456789") }
        assertFailsWith<FormProblem> { validateFormValue(required, "one\ntwo") }
        assertFailsWith<FormProblem> { validateFormValue(field("region", FormKind.Dropdown), "Missing") }
        assertFailsWith<FormProblem> { validateFormValue(field("check", FormKind.Check).copy(required = true), "false", true) }

        val dropdown = FormDraft(FormKind.Dropdown, "region", "Region", 2, required = true, choices = "North\nSouth")
        val plan = validateFormDraft(dropdown, 2, emptySet())
        assertEquals(listOf("North", "South"), plan.choices)
        assertTrue(plan.required)
        assertFailsWith<FormProblem> { validateFormDraft(dropdown, 2, setOf("region.district")) }
        assertFailsWith<FormProblem> { validateFormDraft(dropdown.copy(choices = "North\nNorth"), 2, emptySet()) }
        assertFailsWith<FormProblem> { validateFormDraft(dropdown.copy(rect = FormRect(left = 95)), 2, emptySet()) }
    }

    @Test fun dataRoundTripsUnicodeAndMapsExactTypesWithoutReadingXml() {
        val inputs = listOf(field("record.name", FormKind.Text), field("region", FormKind.Dropdown),
            field("hidden", FormKind.Text).copy(exportable = false), field("readonly", FormKind.Text).copy(readOnly = true),
            field("check", FormKind.Check))
        val bytes = encodeFormData(inputs, mapOf("record.name" to "Café\tGarcía", "region" to "North", "check" to "true"))
        val data = decodeFormData(bytes)
        assertEquals(setOf("record.name", "region", "check"), data.keys)
        assertEquals("Café\tGarcía", data["record.name"]?.value)
        val review = reviewFormData(data + ("missing" to FormDataValue(FormKind.Text, "x")),
            inputs.map { if (it.name == "region") it.copy(kind = FormKind.Text) else it })
        assertEquals(mapOf("record.name" to "Café\tGarcía", "check" to "true"), review.accepted)
        assertEquals(listOf("region", "missing"), review.ignored)
        assertFailsWith<FormProblem> {
            decodeFormData("""<!DOCTYPE form [<!ENTITY secret SYSTEM "file:///private/example">]><form>&secret;</form>""".encodeToByteArray())
        }
        val line = bytes.decodeToString().lineSequence().elementAt(1)
        assertFailsWith<FormProblem> { decodeFormData(("$FORM_DATA_HEADER\n$line\n$line").encodeToByteArray()) }
    }

    @Test fun mapsPagePreviewPercentagesToCroppedRotatedWidgets() {
        val box = formWidget(FormRect(10, 15, 40, 8), 20.0, 30.0, 350.0, 550.0, 90)
        assertEquals(72.5, box.x, .01)
        assertEquals(85.0, box.y, .01)
        assertEquals(28.0, box.width, .01)
        assertEquals(220.0, box.height, .01)
        assertEquals(220.0, box.displayedWidth, .01)
        assertEquals(28.0, box.displayedHeight, .01)
        assertFailsWith<FormProblem> { formWidget(FormRect(), 0.0, 0.0, 12.0, 24.0, 20) }
    }

    private fun field(name: String, kind: FormKind) = FormField(name, name, kind, false, false, false,
        100, if (kind == FormKind.Dropdown) listOf("North", "South") else emptyList(), if (kind == FormKind.Check) "false" else "")
}
