package com.bhashalens.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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

    Scaffold(
        bottomBar = {
            // Always visible while reading aloud, wherever you have scrolled.
            if (state.speaking) {
                Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                    StopReadingButton(
                        onStop = viewModel::stopSpeaking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "BhashaLens",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::openSettings) { Text("⚙ Settings") }
            }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = viewModel::openCrop, enabled = idle) {
                        Text(if (state.cropped) "✂ Crop again" else "✂ Crop to the writing")
                    }
                    if (state.cropped) {
                        TextButton(onClick = viewModel::resetCrop, enabled = idle) { Text("Undo crop") }
                    }
                }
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
                if (state.readBy.isNotBlank()) {
                    Text(
                        if (state.readBy.startsWith("Gemini")) {
                            "Read by ${state.readBy} from the image."
                        } else {
                            "Read by the phone. For handwriting or notebook pages, use Read with Gemini below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                        onClick = { if (state.speaking) viewModel.stopSpeaking() else viewModel.speakHindi() },
                        enabled = state.hindi.isNotBlank() || state.speaking,
                    ) { Text(if (state.speaking) "■ Stop" else "Listen") }
                    TextButton(onClick = viewModel::readAgain, enabled = idle) { Text("Read again") }
                }
                if (state.spellingNotes.isNotBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Spelling check", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "The box shows the standard words. These were written differently on the page:",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            SelectionContainer { Text(state.spellingNotes, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
                FilledTonalButton(
                    onClick = viewModel::readWithGemini,
                    enabled = idle && state.preview != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("✨ Read with Gemini (handwriting / notebook)") }
                SpeedBar(
                    rate = state.speechRate,
                    speaking = state.speaking,
                    onRate = viewModel::setSpeechRate,
                    onStop = viewModel::stopSpeaking,
                )

                HorizontalDivider()
                Text("2. Translate (optional)", style = MaterialTheme.typography.titleLarge)

                Text("Smart translate (best)", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (state.hasApiKey) {
                        "Gemini reads the screenshot, fixes reading mistakes and translates naturally. Needs internet."
                    } else {
                        "Needs your free Gemini API key. Tap a button below or ⚙ Settings to add it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetLanguage.entries.forEach { target ->
                        Button(
                            onClick = { viewModel.smartTranslate(target) },
                            enabled = idle,
                            modifier = Modifier.weight(1f),
                        ) { Text("Smart → ${target.label}") }
                    }
                }

                Text("Offline translate (basic)", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Line by line (for lists, menus, signs)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = state.lineByLine, onCheckedChange = viewModel::setLineByLine, enabled = idle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetLanguage.entries.forEach { target ->
                        FilledTonalButton(
                            onClick = { viewModel.offlineTranslate(target) },
                            enabled = idle && state.hindi.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text("Offline → ${target.label}") }
                    }
                }
                OutlinedButton(
                    onClick = { openGoogleTranslate(context, state.hindi) },
                    enabled = state.hindi.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open in Google Translate app") }

                TargetLanguage.entries.forEach { target ->
                    state.translations[target]?.let { result ->
                        TranslationCard(
                            result = result,
                            onCopy = {
                                val text = listOf(result.text, result.meaning).filter { it.isNotBlank() }.joinToString("\n\n")
                                copy(context, target.label, text)
                            },
                            speaking = state.speaking,
                            onListen = { viewModel.speakTranslation(target) },
                            onStop = viewModel::stopSpeaking,
                            onUseCorrected = { viewModel.useCorrectedHindi(target) },
                        )
                    }
                }
            }
        }
    }

    val cropSource = state.preview
    if (state.showCrop && cropSource != null) {
        CropDialog(
            bitmap = cropSource,
            onCancel = viewModel::closeCrop,
            onCrop = viewModel::applyCrop,
        )
    }

    if (state.showSettings) {
        SettingsDialog(
            currentKey = viewModel.apiKey(),
            autoRead = state.autoGeminiRead,
            onAutoRead = viewModel::setAutoGeminiRead,
            hindiOnly = state.hindiOnly,
            onHindiOnly = viewModel::setHindiOnly,
            onSave = viewModel::saveApiKey,
            onRemove = viewModel::removeApiKey,
            onDismiss = viewModel::closeSettings,
            onGetKey = { openUrl(context, "https://aistudio.google.com/apikey") },
        )
    }
}

/** YouTube-style playback speed for Listen. Applies to Hindi and translations. */
@Composable
private fun SpeedBar(rate: Float, speaking: Boolean, onRate: (Float) -> Unit, onStop: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (speaking) "Reading at ${rateLabel(rate)} — tap a speed to change it" else "Listen speed: ${rateLabel(rate)}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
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
    result: TranslationResult,
    speaking: Boolean,
    onCopy: () -> Unit,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onUseCorrected: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${result.target.label} · ${result.engine.label}", style = MaterialTheme.typography.titleMedium)
            SelectionContainer {
                Text(result.text, style = MaterialTheme.typography.bodyLarge)
            }
            if (result.meaning.isNotBlank()) {
                Text("What it means", style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Text(result.meaning, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (result.correctedHindi.isNotBlank()) {
                Text("Gemini read the Hindi a little differently:", style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Text(result.correctedHindi, style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = onUseCorrected) { Text("Use this Hindi") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCopy) { Text("Copy") }
                TextButton(onClick = if (speaking) onStop else onListen) {
                    Text(if (speaking) "■ Stop" else "Listen")
                }
            }
        }
    }
}

@Composable
private fun StopReadingButton(onStop: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onStop,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        modifier = modifier.height(52.dp),
    ) {
        Text("■  Stop reading", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SettingsDialog(
    currentKey: String,
    autoRead: Boolean,
    onAutoRead: (Boolean) -> Unit,
    hindiOnly: Boolean,
    onHindiOnly: (Boolean) -> Unit,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    onGetKey: () -> Unit,
) {
    var key by rememberSaveable { mutableStateOf(currentKey) }
    var visible by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gemini API key") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Smart translate and Read with Gemini use Google Gemini's free tier. Get a free key at aistudio.google.com/apikey, " +
                        "then paste it here. The key is saved only on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Free tier note: Google may use what you send to improve its products, so avoid private documents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    label = { Text("API key (starts with AIza…)") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide key" else "Show key") }
                    TextButton(onClick = onGetKey) { Text("Get a free key") }
                }
                if (currentKey.isNotBlank()) {
                    TextButton(onClick = onRemove) { Text("Remove saved key") }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Always read Hindi with Gemini", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Best for handwriting and notebook pages. Uses internet and your free daily limit. " +
                                "If Gemini can't be reached, the phone's reader is used instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = autoRead, onCheckedChange = onAutoRead)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hindi only", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Keep only Hindi words: remove numbers (31, ३१), English and other languages, phone/app text and stray marks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = hindiOnly, onCheckedChange = onHindiOnly)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(key) }, enabled = key.isNotBlank()) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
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

/** Hands the Hindi to the Google Translate app, or the website if the app is not installed. */
private fun openGoogleTranslate(context: Context, hindi: String) {
    val app = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, hindi)
        setPackage("com.google.android.apps.translate")
    }
    try {
        context.startActivity(app)
    } catch (_: ActivityNotFoundException) {
        val web = Uri.parse("https://translate.google.com/").buildUpon()
            .appendQueryParameter("sl", "hi")
            .appendQueryParameter("tl", "en")
            .appendQueryParameter("op", "translate")
            .appendQueryParameter("text", hindi.take(4000))
            .build()
        openUrl(context, web.toString())
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser found to open $url", Toast.LENGTH_LONG).show()
    }
}
