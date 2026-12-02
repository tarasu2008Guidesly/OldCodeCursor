package com.bhashalens.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bhashalens.app.speech.SPEECH_RATES
import com.bhashalens.app.speech.rateLabel
import com.bhashalens.app.translate.TargetLanguage

@Composable
fun BhashaLensScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onImage(uri)
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        viewModel.onCameraResult(saved)
    }
    val idle = state.busy == null

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("BhashaLens", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Read Hindi from a screenshot or photo. Then, if you need it, translate it to English or Tamil.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = idle,
                    modifier = Modifier.weight(1f),
                ) { Text("Pick screenshot") }
                OutlinedButton(
                    onClick = {
                        try {
                            takePhoto.launch(viewModel.newCameraUri())
                        } catch (_: ActivityNotFoundException) {
                            viewModel.showMessage("No camera app was found on this phone. Pick a screenshot instead.")
                        }
                    },
                    enabled = idle,
                    modifier = Modifier.weight(1f),
                ) { Text("Take photo") }
            }
            Text(
                "Tip: in Gallery or right after taking a screenshot, tap Share → BhashaLens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.preview?.let { bitmap ->
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = "Selected image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .clip(MaterialTheme.shapes.medium),
                )
            }

            state.busy?.let { label ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            state.error?.let { MessageCard(it, isError = true, onDismiss = viewModel::dismissMessages) }
            state.info?.let { MessageCard(it, isError = false, onDismiss = viewModel::dismissMessages) }

            if (state.hasRead) {
                HorizontalDivider()
                Text("1. Hindi text", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = state.hindi,
                    onValueChange = viewModel::onHindiEdited,
                    label = { Text("Read from the image — you can correct it") },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { copy(context, "Hindi", state.hindi) },
                        enabled = state.hindi.isNotBlank(),
                    ) { Text("Copy") }
                    TextButton(
                        onClick = viewModel::speakHindi,
                        enabled = state.hindi.isNotBlank(),
                    ) { Text("Listen") }
                    TextButton(onClick = viewModel::readAgain, enabled = idle) { Text("Read again") }
                }
                SpeedBar(
                    rate = state.speechRate,
                    onRate = viewModel::setSpeechRate,
                    onStop = viewModel::stopSpeaking,
                )

                HorizontalDivider()
                Text("2. Translate (optional)", style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Line by line", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Turn on for lists, menus and signs. Leave off for sentences and paragraphs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = state.lineByLine, onCheckedChange = viewModel::setLineByLine, enabled = idle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetLanguage.entries.forEach { target ->
                        FilledTonalButton(
                            onClick = { viewModel.translate(target) },
                            enabled = idle && state.hindi.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text("To ${target.label}") }
                    }
                }

                TargetLanguage.entries.forEach { target ->
                    state.translations[target]?.let { text ->
                        TranslationCard(
                            language = target.label,
                            text = text,
                            onCopy = { copy(context, target.label, text) },
                            onListen = { viewModel.speakTranslation(target) },
                        )
                    }
                }
            }
        }
    }
}

/** YouTube-style playback speed for Listen. Applies to Hindi and translations. */
@Composable
private fun SpeedBar(rate: Float, onRate: (Float) -> Unit, onStop: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Listen speed: ${rateLabel(rate)}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onStop) { Text("Stop") }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            SPEECH_RATES.forEach { option ->
                FilterChip(
                    selected = option == rate,
                    onClick = { onRate(option) },
                    label = { Text(rateLabel(option)) },
                )
            }
        }
    }
}

@Composable
private fun TranslationCard(
    language: String,
    text: String,
    onCopy: () -> Unit,
    onListen: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(language, style = MaterialTheme.typography.titleMedium)
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCopy) { Text("Copy") }
                TextButton(onClick = onListen) { Text("Listen") }
            }
        }
    }
}

@Composable
private fun MessageCard(message: String, isError: Boolean, onDismiss: () -> Unit) {
    val colors = if (isError) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = colors) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("OK") }
        }
    }
}

private fun copy(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ shows its own "Copied" confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
}
