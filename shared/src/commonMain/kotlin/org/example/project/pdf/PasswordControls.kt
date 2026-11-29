package org.example.project.pdf

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

@Composable
internal fun PasswordControls(
    lockedInput: Boolean,
    enabled: Boolean,
    onProtect: (SplitSelection) -> Unit,
) {
    // Intentionally use transient composition memory, with no saveable state or ViewModel backing.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var unlock by remember { mutableStateOf(false) }
    var print by remember { mutableStateOf(true) }
    var copy by remember { mutableStateOf(true) }
    var visible by remember { mutableStateOf(false) }
    val transform = if (visible) VisualTransformation.None else PasswordVisualTransformation()
    val issue = passwordConfirmationIssue(password, confirmation)
    if (lockedInput) TextButton({
        unlock = !unlock
        password = ""
        confirmation = ""
        current = ""
    }, enabled = enabled) { Text(if (unlock) "Replace password instead" else "Remove password instead") }
    if (unlock) {
        PasswordField(current, { current = it.take(127) }, "Current PDF password", enabled, transform)
        Text("The exported copy will open without a password.")
        Button({
            val job = SplitSelection.Unlock(current)
            current = ""
            onProtect(job)
        }, enabled = enabled && current.isNotEmpty()) { Text("Export unencrypted copy") }
        return
    }
    if (lockedInput) {
        Text("Enter the current open password to replace the PDF’s protection.")
        PasswordField(current, { current = it }, "Current PDF password", enabled, transform)
    }
    PasswordField(password, { password = it }, "New password", enabled, transform,
        error = password.isNotEmpty() && newPasswordIssue(password) != null)
    PasswordField(confirmation, { confirmation = it }, "Confirm new password", enabled, transform,
        error = confirmation.isNotEmpty() && password != confirmation)
    TextButton(onClick = { visible = !visible }, enabled = enabled) {
        Text(if (visible) "Hide passwords" else "Show passwords")
    }
    if (issue != null && when (issue) {
            SplitValidation.Issue.PasswordMismatch -> confirmation.isNotEmpty()
            else -> password.isNotEmpty()
        }
    ) {
        Text(SplitValidation.Invalid(issue).message(0), color = MaterialTheme.colorScheme.error)
    }
    Row {
        Checkbox(print, { print = it }, enabled = enabled)
        Text("Allow printing")
    }
    Row {
        Checkbox(copy, { copy = it }, enabled = enabled)
        Text("Allow copying")
    }
    if (!print || !copy) Text("Restrictions rely on the PDF reader to enforce them.")
    Text("Use a long passphrase. A lost password cannot be recovered.")
    Text("Applying protection may invalidate digital signatures.")
    Button(
        onClick = {
            val job = SplitSelection.Protect(password, current.takeIf { lockedInput }, print, copy)
            password = ""
            confirmation = ""
            current = ""
            visible = false
            onProtect(job)
        },
        enabled = enabled && issue == null,
    ) {
        Text("Protect PDF")
    }
}

@Composable
private fun PasswordField(
    value: String,
    update: (String) -> Unit,
    label: String,
    enabled: Boolean,
    transform: VisualTransformation,
    error: Boolean = false,
) {
    OutlinedTextField(
        value, update,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        visualTransformation = transform,
    )
}
