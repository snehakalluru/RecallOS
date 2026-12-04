package com.recallos.llm

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.recallos.data.MemoryItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalLlmEngine(
    private val context: Context,
) {
    private val modelFile = File(
        context.filesDir,
        "models/gemma-3-1b-it-int4.task",
    )

    fun isAvailable(): Boolean = modelFile.isFile

    suspend fun synthesizeAnswer(
        query: String,
        topResults: List<MemoryItem>,
    ): String = MediaPipeGenAiLoadGate.runExclusive {
        withContext(Dispatchers.Default) {
        require(query.isNotBlank()) { "Query must not be blank." }
        require(topResults.isNotEmpty()) { "At least one search result is required." }
        check(modelFile.isFile) {
            "Local LLM model is missing. Push it to ${modelFile.absolutePath} before the demo."
        }

        val prompt = buildPrompt(query, topResults)
        val inference = LlmInference.createFromOptions(
            context,
            LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(256)
                .setMaxTopK(40)
                .build(),
        )
        try {
            val session = LlmInferenceSession.createFromOptions(
                inference,
                LlmInferenceSession.LlmInferenceSessionOptions.builder()
                    .setTopK(40)
                    .setTemperature(0.2f)
                    .setRandomSeed(7)
                    .build(),
            )
            try {
                session.addQueryChunk(prompt)
                session.generateResponse()
            } finally {
                session.close()
            }
            } finally {
                inference.close()
            }
        }.trim()
    }

    private fun buildPrompt(query: String, results: List<MemoryItem>): String = buildString {
        appendLine("Answer the user's question using ONLY the evidence below.")
        appendLine("Use both OCR evidence and visual evidence when relevant.")
        appendLine("If the answer comes from a visual description rather than OCR, say that plainly.")
        appendLine("Cite the screenshot number that supports the answer.")
        appendLine("Question: $query")
        appendLine("Evidence:")
        results.forEachIndexed { index, item ->
            appendLine(
                "Screenshot ${index + 1}. Caption: [${item.caption.orEmpty()}]. " +
                    "Tags: ${item.tags}. Visual evidence: ${item.visualCaption.orEmpty()}. " +
                    "OCR evidence: ${item.rawOcrText}"
            )
        }
        appendLine("Answer in 1-3 sentences, and end with exactly: Source: [n]")
    }
}
