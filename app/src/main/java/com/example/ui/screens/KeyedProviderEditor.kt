package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * Редактор провайдера с ключом пользователя: модель, ключ (шифруется Android Keystore), проверка.
 */
@Composable
fun KeyedProviderEditor(
    tagPrefix: String,
    savedModel: String,
    modelHint: String,
    hasKey: Boolean,
    maskedKey: String,
    keyHelp: String,
    testStatus: String?,
    onSave: (model: String, newKey: String?) -> Unit,
    onTest: (model: String, typedKey: String) -> Unit
) {
    var model by remember(savedModel) { mutableStateOf(savedModel) }
    var keyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Модель") },
            placeholder = { Text(modelHint) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_model")
        )
        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            label = {
                Text(if (hasKey) "Новый ключ (сейчас: $maskedKey)" else "API-ключ (шифруется в Android Keystore)")
            },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Показать или скрыть ключ"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_key")
        )
        Text(keyHelp, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onSave(model, keyInput.takeIf { it.isNotBlank() })
                    keyInput = ""
                },
                modifier = Modifier.weight(1f).testTag("${tagPrefix}_save")
            ) {
                Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Сохранить")
            }
            OutlinedButton(
                onClick = { onTest(model, keyInput) },
                enabled = hasKey || keyInput.isNotBlank(),
                modifier = Modifier.testTag("${tagPrefix}_test")
            ) {
                Text("Проверить")
            }
        }
        if (hasKey) {
            TextButton(onClick = { onSave(model, "") }) {
                Text("Удалить сохранённый ключ", color = MaterialTheme.colorScheme.error)
            }
        }
        testStatus?.let { status ->
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (status.startsWith("Подключено")) MaterialTheme.colorScheme.secondary
                else if (status.startsWith("Ошибка")) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
