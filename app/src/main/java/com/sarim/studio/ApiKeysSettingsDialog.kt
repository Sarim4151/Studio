package com.sarim.studio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sarim.studio.ai.AiProviderPresets
import com.sarim.studio.ai.CustomAiConfigStore
import com.sarim.studio.ai.SavedCustomAiConfig
import com.sarim.studio.data.AssetApiKeyStore

/**
 * Dedicated encrypted API Keys Vault accessible right from the Home / Create Project page.
 * Saves Gemini, OpenRouter/Groq/Custom LLM, Custom TTS, and Stock Media keys once in
 * Android Keystore (AES-256-GCM) so every project automatically uses them.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ApiKeysSettingsDialog(
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    val keyStore = remember(context) { AssetApiKeyStore(context) }
    val aiStore = remember(context) { CustomAiConfigStore(context) }
    val initial = remember(aiStore) { aiStore.load() }

    var geminiKey by remember { mutableStateOf(runCatching { keyStore.get("Gemini").orEmpty() }.getOrDefault("")) }
    var useCustomLlm by remember { mutableStateOf(initial.useCustomLlm) }
    var llmEndpoint by remember { mutableStateOf(initial.llmEndpoint) }
    var llmModel by remember { mutableStateOf(initial.llmModel) }
    var customLlmKey by remember { mutableStateOf(aiStore.getCustomLlmKey()) }

    var useCustomTts by remember { mutableStateOf(initial.useCustomTts) }
    var ttsEndpoint by remember { mutableStateOf(initial.ttsEndpoint) }
    var ttsModel by remember { mutableStateOf(initial.ttsModel) }
    var ttsVoice by remember { mutableStateOf(initial.voiceId) }
    var customTtsKey by remember { mutableStateOf(aiStore.getCustomTtsKey()) }

    var pexelsKey by remember { mutableStateOf(runCatching { keyStore.get("Pexels").orEmpty() }.getOrDefault("")) }
    var pixabayKey by remember { mutableStateOf(runCatching { keyStore.get("Pixabay").orEmpty() }.getOrDefault("")) }
    var freesoundKey by remember { mutableStateOf(runCatching { keyStore.get("Freesound").orEmpty() }.getOrDefault("")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("API Keys Vault", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Encrypted on-device · Auto-used across all projects",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("1. Google Gemini (Free LLM + Free TTS)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = { geminiKey = it },
                    label = { Text("Gemini API Key (AIza...)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("2. Custom Free AI LLM (OpenRouter / Groq / Any API)", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Use Custom LLM as Default", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = useCustomLlm, onCheckedChange = { useCustomLlm = it })
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProviderPresets.freeLlmPresets.forEach { preset ->
                        FilterChip(
                            selected = llmEndpoint == preset.endpointUrl,
                            onClick = {
                                useCustomLlm = true
                                llmEndpoint = preset.endpointUrl
                                llmModel = preset.defaultModel
                            },
                            label = { Text(preset.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = llmEndpoint,
                    onValueChange = { llmEndpoint = it },
                    label = { Text("LLM Endpoint URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = llmModel,
                        onValueChange = { llmModel = it },
                        label = { Text("Free Model ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customLlmKey,
                        onValueChange = { customLlmKey = it },
                        label = { Text("API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Text("3. Custom TTS API (Optional)", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Use Custom TTS API", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = useCustomTts, onCheckedChange = { useCustomTts = it })
                }
                if (useCustomTts) {
                    OutlinedTextField(value = ttsEndpoint, onValueChange = { ttsEndpoint = it }, label = { Text("TTS Endpoint") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = ttsModel, onValueChange = { ttsModel = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = ttsVoice, onValueChange = { ttsVoice = it }, label = { Text("Voice") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(
                        value = customTtsKey,
                        onValueChange = { customTtsKey = it },
                        label = { Text("TTS API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text("4. Stock Media Keys (Optional · Wikimedia is Free)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(value = pexelsKey, onValueChange = { pexelsKey = it }, label = { Text("Pexels Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pixabayKey, onValueChange = { pixabayKey = it }, label = { Text("Pixabay Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = freesoundKey, onValueChange = { freesoundKey = it }, label = { Text("Freesound Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    runCatching { keyStore.put("Gemini", geminiKey.trim()) }
                    runCatching { keyStore.put("Pexels", pexelsKey.trim()) }
                    runCatching { keyStore.put("Pixabay", pixabayKey.trim()) }
                    runCatching { keyStore.put("Freesound", freesoundKey.trim()) }
                    aiStore.save(
                        SavedCustomAiConfig(
                            useCustomLlm = useCustomLlm,
                            llmEndpoint = llmEndpoint.trim(),
                            llmModel = llmModel.trim().ifBlank { "openrouter/free" },
                            useCustomTts = useCustomTts,
                            ttsEndpoint = ttsEndpoint.trim(),
                            ttsModel = ttsModel.trim(),
                            voiceId = ttsVoice.trim().ifBlank { "Kore" },
                        ),
                    )
                    aiStore.saveCustomLlmKey(customLlmKey.trim())
                    aiStore.saveCustomTtsKey(customTtsKey.trim())
                    onSaved("All API keys encrypted and saved for all projects!")
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
            ) { Text("Save All Keys") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
