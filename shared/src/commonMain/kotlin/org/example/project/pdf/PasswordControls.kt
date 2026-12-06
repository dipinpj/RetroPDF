package org.example.project.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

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
    var unlock by remember { mutableStateOf(lockedInput) }
    var print by remember { mutableStateOf(true) }
    var copy by remember { mutableStateOf(true) }
    var visible by remember { mutableStateOf(false) }
    val transform = if (visible) VisualTransformation.None else PasswordVisualTransformation()
    val reveal: @Composable () -> Unit = {
        IconButton({ visible = !visible }) {
            Icon(ToolkitIcons.Eye, if (visible) "Hide passwords" else "Show passwords", Modifier.size(20.dp))
        }
    }
    val issue = passwordConfirmationIssue(password, confirmation)

    if (lockedInput) {
        SegmentedControl(listOf("Remove password", "Change password"), if (unlock) 0 else 1, {
            unlock = it == 0
            password = ""
            confirmation = ""
            current = ""
        }, enabled)
        PasswordField(current, { current = it.take(127) }, "Current password", enabled, transform, trailing = reveal)
    }
    if (lockedInput && unlock) {
        Button({
            val job = SplitSelection.Unlock(current)
            current = ""
            onProtect(job)
        }, Modifier.fillMaxWidth().height(56.dp), enabled = enabled && current.isNotEmpty()) {
            Text("Remove password", style = MaterialTheme.typography.titleMedium)
        }
        return
    }
    PasswordField(password, { password = it.take(127) }, "New password", enabled, transform,
        error = password.isNotEmpty() && newPasswordIssue(password) != null, trailing = reveal)
    PasswordField(confirmation, { confirmation = it.take(127) }, "Confirm password", enabled, transform,
        error = confirmation.isNotEmpty() && password != confirmation)
    if (issue != null && when (issue) {
            SplitValidation.Issue.PasswordMismatch -> confirmation.isNotEmpty()
            else -> password.isNotEmpty()
        }
    ) {
        Text(SplitValidation.Invalid(issue).message(0), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error)
    }
    SwitchRow("Allow printing", print, enabled) { print = it }
    SwitchRow("Allow copying text", copy, enabled) { copy = it }
    Text("A lost password can't be recovered.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(
        onClick = {
            val job = SplitSelection.Protect(password, current.takeIf { lockedInput }, print, copy)
            password = ""
            confirmation = ""
            current = ""
            visible = false
            onProtect(job)
        },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        enabled = enabled && issue == null && (!lockedInput || current.isNotEmpty()),
    ) {
        Text("Protect PDF", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    ToggleTile(label, checked, change, enabled = enabled, switch = true)
}

@Composable
private fun PasswordField(
    value: String,
    update: (String) -> Unit,
    label: String,
    enabled: Boolean,
    transform: VisualTransformation,
    error: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value, update,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = error,
        shape = MaterialTheme.shapes.medium,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        visualTransformation = transform,
    )
}
