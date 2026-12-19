package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.GlassCard
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.OfficialGold
import com.example.ui.theme.SoftViolet
import com.example.ui.theme.TextOnAccent
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VerifiedGreen
import com.example.ui.theme.VerifiedGreenBg
import com.example.util.CompressedMediaResult
import com.example.util.DeviceImageCompressor
import com.example.util.ImageResizeMode
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class CompressorInputMode(val label: String) {
    SINGLE_PHOTO_JPG("Photo -> JPG KB"),
    MULTI_PHOTO_PDF("Photos -> PDF"),
    EXISTING_PDF("Compress PDF")
}

private data class CompressorPreset(
    val label: String,
    val targetKb: Int
)

private val PHOTO_KB_PRESETS = listOf(
    CompressorPreset("Signature (18 KB)", 18),
    CompressorPreset("Passport (45 KB)", 45),
    CompressorPreset("ID Doc (95 KB)", 95),
    CompressorPreset("High (200 KB)", 200)
)

private val PDF_KB_PRESETS = listOf(
    CompressorPreset("Strict (100 KB)", 100),
    CompressorPreset("Form (180 KB)", 180),
    CompressorPreset("Doc (300 KB)", 300),
    CompressorPreset("HD (500 KB)", 500)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaCompressorToolSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var inputMode by rememberSaveable { mutableStateOf(CompressorInputMode.SINGLE_PHOTO_JPG) }
    var resizeMode by rememberSaveable { mutableStateOf(ImageResizeMode.ORIGINAL) }
    var selectedImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var selectedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var targetKbSlider by rememberSaveable { mutableFloatStateOf(45f) }
    var isProcessing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CompressedMediaResult?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedImageUris = listOf(uri)
            selectedPdfUri = null
            statusMessage = null
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedImageUris = uris
            selectedPdfUri = null
            statusMessage = null
        }
    }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedPdfUri = uri
            selectedImageUris = emptyList()
            statusMessage = null
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val data = result?.compressedBytes
        if (destUri != null && data != null) {
            scope.launch {
                runCatching {
                    DeviceImageCompressor.writeBytesToUri(context, destUri, data)
                }.onSuccess {
                    statusMessage = "Saved directly to your selected folder."
                }.onFailure { err ->
                    statusMessage = err.message ?: "Save failed."
                }
            }
        }
    }

    LaunchedEffect(inputMode, resizeMode, selectedImageUris, selectedPdfUri, targetKbSlider) {
        val hasInput = when (inputMode) {
            CompressorInputMode.EXISTING_PDF -> selectedPdfUri != null
            else -> selectedImageUris.isNotEmpty()
        }
        if (!hasInput) {
            result = null
            return@LaunchedEffect
        }

        isProcessing = true
        statusMessage = null
        runCatching {
            val kb = targetKbSlider.roundToInt().coerceIn(10, 600)
            when (inputMode) {
                CompressorInputMode.SINGLE_PHOTO_JPG -> {
                    DeviceImageCompressor.compressImageToTargetKb(
                        context = context,
                        sourceUri = selectedImageUris.first(),
                        targetKb = kb,
                        resizeMode = resizeMode
                    )
                }

                CompressorInputMode.MULTI_PHOTO_PDF -> {
                    DeviceImageCompressor.createPdfFromMultipleImageUris(
                        context = context,
                        sourceUris = selectedImageUris,
                        targetKb = kb
                    )
                }

                CompressorInputMode.EXISTING_PDF -> {
                    DeviceImageCompressor.compressExistingPdfToTargetKb(
                        context = context,
                        pdfUri = selectedPdfUri!!,
                        targetKb = kb
                    )
                }
            }
        }.onSuccess { res ->
            result = res
        }.onFailure { err ->
            result = null
            statusMessage = err.message ?: "Unable to process selected file."
        }
        isProcessing = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(borderColor = SoftViolet.copy(alpha = 0.4f)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SoftViolet.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compress,
                            contentDescription = null,
                            tint = SoftViolet
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Real Photo & PDF KB Compressor",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Resize JPG, Passport/Signature photos, merge photos into PDF, or shrink existing PDFs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompressorInputMode.entries.forEach { mode ->
                        val active = inputMode == mode
                        FilterChip(
                            selected = active,
                            onClick = {
                                inputMode = mode
                                result = null
                                statusMessage = null
                                targetKbSlider = if (mode == CompressorInputMode.SINGLE_PHOTO_JPG) 45f else 180f
                            },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftViolet.copy(alpha = 0.22f),
                                selectedLabelColor = SoftViolet,
                                containerColor = MidnightSurfaceHigh,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                Button(
                    onClick = {
                        when (inputMode) {
                            CompressorInputMode.SINGLE_PHOTO_JPG -> {
                                singlePhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            CompressorInputMode.MULTI_PHOTO_PDF -> {
                                multiPhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            CompressorInputMode.EXISTING_PDF -> {
                                pdfPicker.launch(arrayOf("application/pdf"))
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SoftViolet,
                        contentColor = TextOnAccent
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("pick_photo_for_compress")
                ) {
                    Icon(
                        imageVector = when (inputMode) {
                            CompressorInputMode.SINGLE_PHOTO_JPG -> Icons.Rounded.AddPhotoAlternate
                            CompressorInputMode.MULTI_PHOTO_PDF -> Icons.Rounded.Collections
                            CompressorInputMode.EXISTING_PDF -> Icons.Rounded.PictureAsPdf
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val btnLabel = when (inputMode) {
                        CompressorInputMode.SINGLE_PHOTO_JPG -> if (selectedImageUris.isEmpty()) "Select Photo / Signature" else "Change Photo"
                        CompressorInputMode.MULTI_PHOTO_PDF -> if (selectedImageUris.isEmpty()) "Select 1-10 Photos for PDF" else "Selected ${selectedImageUris.size} Photo(s) • Change"
                        CompressorInputMode.EXISTING_PDF -> if (selectedPdfUri == null) "Select PDF File to Compress" else "Change PDF File"
                    }
                    Text(
                        text = btnLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }

                if (inputMode == CompressorInputMode.SINGLE_PHOTO_JPG) {
                    Text(
                        text = "Dimensions / Crop Mode",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImageResizeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = resizeMode == mode,
                                onClick = {
                                    resizeMode = mode
                                    if (mode == ImageResizeMode.SIGNATURE_3X1) targetKbSlider = 18f
                                    if (mode == ImageResizeMode.PASSPORT_35X45) targetKbSlider = 45f
                                },
                                label = { Text(mode.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.18f),
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = MidnightSurfaceHigh,
                                    labelColor = TextSecondary
                                )
                            )
                        }
                    }
                }

                val presets = if (inputMode == CompressorInputMode.SINGLE_PHOTO_JPG) PHOTO_KB_PRESETS else PDF_KB_PRESETS
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        val isActive = targetKbSlider.roundToInt() == preset.targetKb
                        FilterChip(
                            selected = isActive,
                            onClick = { targetKbSlider = preset.targetKb.toFloat() },
                            label = { Text(preset.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftViolet.copy(alpha = 0.2f),
                                selectedLabelColor = SoftViolet,
                                containerColor = MidnightSurfaceHigh,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Target Max File Size",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        val outType = if (inputMode == CompressorInputMode.SINGLE_PHOTO_JPG) "JPG" else "PDF"
                        Text(
                            text = "${targetKbSlider.roundToInt()} KB ($outType)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = SoftViolet
                        )
                    }
                    Slider(
                        value = targetKbSlider,
                        onValueChange = { targetKbSlider = it },
                        valueRange = if (inputMode == CompressorInputMode.SINGLE_PHOTO_JPG) 10f..350f else 40f..600f,
                        colors = SliderDefaults.colors(
                            thumbColor = SoftViolet,
                            activeTrackColor = SoftViolet
                        )
                    )
                }
            }
        }

        if (isProcessing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MidnightSurfaceHigh)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    color = SoftViolet,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (inputMode == CompressorInputMode.EXISTING_PDF) "Rendering & compressing PDF pages..." else "Processing on device...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
            }
        } else {
            result?.let { out ->
                val previewBitmap = remember(out.compressedBytes, out.isPdf) {
                    if (out.isPdf) null
                    else BitmapFactory.decodeByteArray(out.compressedBytes, 0, out.compressedBytes.size)?.asImageBitmap()
                }

                GlassCard(borderColor = VerifiedGreen.copy(alpha = 0.45f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (out.isPdf) {
                                        "Compressed PDF (${out.pageCount} page${if (out.pageCount > 1) "s" else ""})"
                                    } else {
                                        "Compressed JPG Ready"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = VerifiedGreen
                                )
                                Text(
                                    text = buildString {
                                        if (out.originalKb > 0) append("${out.originalKb} KB -> ")
                                        append("${out.compressedKb} KB • ${out.width}×${out.height}px")
                                        if (out.savedPercent > 0) append(" (-${out.savedPercent}%)")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = VerifiedGreenBg
                            ) {
                                Text(
                                    text = "${out.compressedKb} KB",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = VerifiedGreen,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "Compressed photo preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MidnightSurfaceHigh)
                            )
                        } else if (out.isPdf) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MidnightSurfaceHigh)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = OfficialGold,
                                    modifier = Modifier.size(34.dp)
                                )
                                Column {
                                    Text(
                                        text = "${out.pageCount}-Page Compressed PDF",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Ready to save or upload (${out.compressedKb} KB)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val ext = if (out.isPdf) "pdf" else "jpg"
                                    val fileName = "WebNexus_${out.compressedKb}KB_${System.currentTimeMillis()}.$ext"
                                    scope.launch {
                                        runCatching {
                                            DeviceImageCompressor.saveToDeviceMediaStoreIfSupported(
                                                context = context,
                                                bytes = out.compressedBytes,
                                                fileName = fileName,
                                                isPdf = out.isPdf
                                            )
                                        }.onSuccess { savedUri ->
                                            if (savedUri != null) {
                                                val folder = if (out.isPdf) "Downloads/WebNexus" else "Pictures/WebNexus"
                                                statusMessage = "Saved to $folder/$fileName"
                                            } else {
                                                createDocLauncher.launch(fileName)
                                            }
                                        }.onFailure { err ->
                                            statusMessage = err.message ?: "Failed to save file."
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VerifiedGreen,
                                    contentColor = TextOnAccent
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_compressed_file_button")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (out.isPdf) "Save PDF" else "Save JPG",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    val ext = if (out.isPdf) "pdf" else "jpg"
                                    val mime = if (out.isPdf) "application/pdf" else "image/jpeg"
                                    val fileName = "WebNexus_${out.compressedKb}KB.$ext"
                                    scope.launch {
                                        runCatching {
                                            val uri = DeviceImageCompressor.createShareableCacheUri(
                                                context = context,
                                                bytes = out.compressedBytes,
                                                fileName = fileName
                                            )
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = mime
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(send, "Share $fileName"))
                                        }.onFailure { err ->
                                            statusMessage = err.message ?: "Unable to share file."
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("share_compressed_file_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share / Send", color = ElectricCyan, fontWeight = FontWeight.Bold)
                            }
                        }

                        statusMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }

        if (result == null && statusMessage != null && !isProcessing) {
            Text(
                text = statusMessage!!,
                style = MaterialTheme.typography.bodySmall,
                color = OfficialGold
            )
        }
    }
}
