package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.AiSubtitleSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_ai_subtitles_description
import nuvio.composeapp.generated.resources.settings_ai_subtitles_gemini_key
import nuvio.composeapp.generated.resources.settings_ai_subtitles_groq_key
import nuvio.composeapp.generated.resources.settings_ai_subtitles_get_groq_key
import nuvio.composeapp.generated.resources.settings_ai_subtitles_get_key
import nuvio.composeapp.generated.resources.settings_ai_subtitles_title
import nuvio.composeapp.generated.resources.settings_ai_subtitles_warning
import nuvio.composeapp.generated.resources.action_save
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AiSubtitleSettings(isTablet: Boolean) {
    val profileId = ProfileRepository.activeProfileId
    val storedGeminiKey = remember(profileId) { AiSubtitleSettingsRepository.geminiApiKey().orEmpty() }
    val storedGroqKey = remember(profileId) { AiSubtitleSettingsRepository.groqApiKey().orEmpty() }
    var savedGeminiKey by rememberSaveable(profileId) { mutableStateOf(storedGeminiKey) }
    var geminiDraft by rememberSaveable(profileId) { mutableStateOf(storedGeminiKey) }
    var savedGroqKey by rememberSaveable(profileId) { mutableStateOf(storedGroqKey) }
    var groqDraft by rememberSaveable(profileId) { mutableStateOf(storedGroqKey) }
    val uriHandler = LocalUriHandler.current

    SettingsSection(
        title = stringResource(Res.string.settings_ai_subtitles_title),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(Res.string.settings_ai_subtitles_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsSecretTextField(
                    value = geminiDraft,
                    onValueChange = { geminiDraft = it },
                    label = stringResource(Res.string.settings_ai_subtitles_gemini_key),
                    modifier = Modifier.fillMaxWidth(),
                )
                SettingsSecretTextField(
                    value = groqDraft,
                    onValueChange = { groqDraft = it },
                    label = stringResource(Res.string.settings_ai_subtitles_groq_key),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { uriHandler.openUri("https://aistudio.google.com/app/apikey") }) {
                        Text(stringResource(Res.string.settings_ai_subtitles_get_key))
                    }
                    TextButton(onClick = { uriHandler.openUri("https://console.groq.com/keys") }) {
                        Text(stringResource(Res.string.settings_ai_subtitles_get_groq_key))
                    }
                    Button(
                        onClick = {
                            val normalizedGemini = geminiDraft.trim()
                            val normalizedGroq = groqDraft.trim()
                            AiSubtitleSettingsRepository.setGeminiApiKey(normalizedGemini)
                            AiSubtitleSettingsRepository.setGroqApiKey(normalizedGroq)
                            savedGeminiKey = normalizedGemini
                            savedGroqKey = normalizedGroq
                            geminiDraft = normalizedGemini
                            groqDraft = normalizedGroq
                        },
                        enabled = geminiDraft.trim() != savedGeminiKey || groqDraft.trim() != savedGroqKey,
                    ) {
                        Text(stringResource(Res.string.action_save))
                    }
                }
                Text(
                    text = stringResource(Res.string.settings_ai_subtitles_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
