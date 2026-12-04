package com.recallos.ingestion

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.recallos.data.MemoryItem
import com.recallos.data.RecallOsDatabase
import com.recallos.data.SourceType
import com.recallos.llm.VisualCaptionEngine
import com.recallos.search.EmbeddingEngine
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ImageIngestionRepository(
    private val context: Context,
) {
    private val dao = RecallOsDatabase.getInstance(context).memoryItemDao()

    suspend fun saveImageForProcessing(sourceUri: Uri): Long = withContext(Dispatchers.IO) {
        val savedFile = copyToPrivateStorage(sourceUri)
        val savedUri = Uri.fromFile(savedFile).toString()
        val memoryId = dao.insert(
            MemoryItem(
                sourceUri = savedUri,
                rawOcrText = "PROCESSING",
            )
        )
        Log.i(TAG, "Inserted MemoryItem id=$memoryId sourceUri=$savedUri")
        memoryId
    }

    suspend fun savePdfForProcessing(sourceUri: Uri): Long = withContext(Dispatchers.IO) {
        val savedFile = copyToPrivateStorage(sourceUri, ".pdf")
        val memoryId = dao.insert(
            MemoryItem(
                sourceUri = Uri.fromFile(savedFile).toString(),
                sourceType = SourceType.PDF,
                rawOcrText = "PROCESSING",
                caption = savedFile.nameWithoutExtension,
            )
        )
        Log.i(TAG, "Inserted PDF MemoryItem id=$memoryId")
        memoryId
    }

    suspend fun saveTextMemory(text: String, sourceType: SourceType): Long =
        withContext(Dispatchers.IO) {
            require(sourceType == SourceType.NOTE || sourceType == SourceType.VOICE_TRANSCRIPT
            ) { "Only notes and voice transcripts can be saved as text memories." }
            val normalizedText = text.trim()
            require(normalizedText.isNotEmpty()) { "Memory text cannot be empty." }
            val caption = normalizedText.split(Regex("\\s+")).take(15).joinToString(" ")
            val memoryId = dao.insert(
                MemoryItem(
                    sourceUri = "",
                    sourceType = sourceType,
                    rawOcrText = normalizedText,
                    caption = caption,
                    visualCaption = "",
                    tags = ScreenshotClassifier.classify(normalizedText),
                )
            )
            val engine = EmbeddingEngine(context)
            try {
                runCatching {
                    dao.updateEmbedding(memoryId, EmbeddingEngine.serialize(engine.embed(normalizedText)))
                }.onFailure { Log.w(TAG, "Embedding unavailable for text memory id=$memoryId", it) }
            } finally {
                engine.close()
            }
            Log.i(TAG, "Saved ${sourceType.name} MemoryItem id=$memoryId")
            memoryId
        }

    suspend fun processMemoryItem(memoryId: Long) = withContext(Dispatchers.IO) {
        val item = dao.findProcessingItems().firstOrNull { it.id == memoryId } ?: return@withContext
        val ocrProcessor = OcrProcessor(context)
        val embeddingEngine = EmbeddingEngine(context)
        try {
            if (item.sourceType == SourceType.PDF) {
                updateWithPdfOcr(item, ocrProcessor, embeddingEngine)
            } else {
                updateWithOcrAndVisual(item, ocrProcessor, embeddingEngine)
            }
        } finally {
            ocrProcessor.close()
            embeddingEngine.close()
        }
        Log.i(TAG, "OCR complete for MemoryItem id=$memoryId")
    }

    suspend fun processPendingItems() = withContext(Dispatchers.IO) {
        val ocrProcessor = OcrProcessor(context)
        val embeddingEngine = EmbeddingEngine(context)
        try {
            dao.findProcessingItems().forEach { item ->
                runCatching {
                    if (item.sourceType == SourceType.PDF) {
                        updateWithPdfOcr(item, ocrProcessor, embeddingEngine)
                    } else {
                        updateWithOcrAndVisual(item, ocrProcessor, embeddingEngine)
                    }
                    Log.i(TAG, "OCR complete for pending MemoryItem id=${item.id}")
                }.onFailure { error ->
                    Log.e(TAG, "Failed to process pending MemoryItem id=${item.id}", error)
                }
            }
        } finally {
            ocrProcessor.close()
            embeddingEngine.close()
        }
    }

    suspend fun enqueuePendingItems() = withContext(Dispatchers.IO) {
        dao.findProcessingItems().forEach { item -> enqueueProcessing(item.id) }
    }

    suspend fun classifyExistingItems() = withContext(Dispatchers.IO) {
        dao.findUnclassified().forEach { item ->
            dao.updateTags(
                item.id,
                ScreenshotClassifier.classify(
                    "${item.rawOcrText} ${item.visualCaption.orEmpty()}"
                ),
            )
        }
    }

    fun enqueueProcessing(memoryId: Long) {
        val request = OneTimeWorkRequestBuilder<MemoryItemProcessingWorker>()
            .setInputData(Data.Builder().putLong(MemoryItemProcessingWorker.MEMORY_ID, memoryId).build())
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "memory-item-$memoryId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    suspend fun seedDemoImages(): Int = withContext(Dispatchers.IO) {
        val demoImages = context.assets.list(DEMO_ASSET_DIRECTORY).orEmpty()
            .filter { it.endsWith(".png", ignoreCase = true) }
        demoImages.forEach { assetName ->
            val savedFile = copyAssetToPrivateStorage("$DEMO_ASSET_DIRECTORY/$assetName")
            dao.insert(
                MemoryItem(
                    sourceUri = Uri.fromFile(savedFile).toString(),
                    rawOcrText = "PROCESSING",
                )
            )
        }
        processPendingItems()
        demoImages.size
    }

    private suspend fun updateWithOcrAndVisual(
        item: MemoryItem,
        ocrProcessor: OcrProcessor,
        embeddingEngine: EmbeddingEngine,
    ) {
        val imageUri = Uri.parse(item.sourceUri)
        val ocrText = ocrProcessor.process(imageUri)
        val caption = ocrText.trim().split(Regex("\\s+")).take(15).joinToString(" ")
        dao.updateOcrResult(item.id, ocrText, caption)
        dao.updateTags(item.id, ScreenshotClassifier.classify(ocrText))

        val visualCaption = generateVisualCaption(item, imageUri)
        dao.updateVisualCaption(item.id, visualCaption)
        dao.updateTags(item.id, ScreenshotClassifier.classify("$ocrText $visualCaption"))
        dao.updateEmbedding(
            item.id,
            EmbeddingEngine.serialize(embeddingEngine.embed("$ocrText $visualCaption")),
        )
    }

    private suspend fun updateWithPdfOcr(
        item: MemoryItem,
        ocrProcessor: OcrProcessor,
        embeddingEngine: EmbeddingEngine,
    ) {
        val file = File(Uri.parse(item.sourceUri).path ?: error("PDF path is missing"))
        val text = ocrProcessor.processPdf(file)
        val caption = text.lineSequence().firstOrNull {
            it.isNotBlank() && !it.trim().matches(Regex("Page \\d+:"))
        }
            ?.take(120)
            .orEmpty()
        dao.updateOcrResult(item.id, text, caption)
        dao.updateTags(item.id, ScreenshotClassifier.classify(text))
        dao.updateVisualCaption(item.id, "")
        if (text.isNotBlank()) {
            dao.updateEmbedding(item.id, EmbeddingEngine.serialize(embeddingEngine.embed(text)))
        }
    }

    private suspend fun generateVisualCaption(item: MemoryItem, imageUri: Uri): String {
        if (!ENABLE_VISUAL_CAPTIONING) return ""

        val visualCaptionEngine = VisualCaptionEngine(context)
        return try {
            runCatching { visualCaptionEngine.caption(imageUri) }
                .onFailure { error ->
                    Log.w(TAG, "Visual caption unavailable for MemoryItem id=${item.id}", error)
                }
                .getOrDefault("")
        } finally {
            visualCaptionEngine.close()
        }
    }

    private fun copyToPrivateStorage(sourceUri: Uri, forcedExtension: String? = null): File {
        val extension = forcedExtension ?: extensionFor(sourceUri)
        val targetDir = File(context.filesDir, "memory_images").apply {
            mkdirs()
        }
        val target = File(targetDir, "${System.currentTimeMillis()}-${UUID.randomUUID()}$extension")

        context.contentResolver.openInputStream(sourceUri).use { input ->
            requireNotNull(input) { "Unable to open shared image: $sourceUri" }
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        return target
    }

    private fun copyAssetToPrivateStorage(assetPath: String): File {
        val targetDir = File(context.filesDir, "memory_images").apply { mkdirs() }
        val target = File(targetDir, "demo-${System.currentTimeMillis()}-${UUID.randomUUID()}.png")
        context.assets.open(assetPath).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target
    }

    private fun extensionFor(uri: Uri): String {
        return when (context.contentResolver.getType(uri)) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            else -> ".jpg"
        }
    }

    private companion object {
        const val TAG = "RecallOSIngestion"
        const val DEMO_ASSET_DIRECTORY = "demo_samples"
        const val ENABLE_VISUAL_CAPTIONING = false
    }
}
