package com.example.offlinepillcounter

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

class LocalLearningExamples(private val directory: File) {
    fun save(jpeg: ByteArray, correctedCount: Int): File {
        require(jpeg.isNotEmpty()) { "The photo data is empty." }
        require(correctedCount >= 0) { "The corrected count cannot be negative." }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the local examples folder.")
        }

        val name = "example-${UUID.randomUUID()}"
        val temporary = File(directory, "$name.tmp")
        val saved = File(directory, name)
        try {
            if (!temporary.mkdir()) throw IOException("Could not prepare a local example.")
            File(temporary, IMAGE_FILE).writeBytes(jpeg)
            File(temporary, METADATA_FILE).writeText(
                buildString {
                    appendLine("count=$correctedCount")
                    appendLine("createdAt=${Instant.now()}")
                    appendLine("labelType=corrected-count-only")
                },
                Charsets.UTF_8
            )
            if (!temporary.renameTo(saved)) {
                throw IOException("Could not finish saving the local example.")
            }
            return saved
        } catch (exception: Exception) {
            temporary.deleteRecursively()
            throw exception
        }
    }

    fun count(): Int = directory.listFiles()
        ?.count { it.isDirectory && File(it, METADATA_FILE).isFile && File(it, IMAGE_FILE).isFile }
        ?: 0

    fun clear() {
        if (!directory.exists()) return
        directory.listFiles()?.forEach { example ->
            if (example.isDirectory) {
                if (!example.deleteRecursively()) {
                    throw IOException("Could not delete a local example.")
                }
            }
        }
    }

    companion object {
        private const val IMAGE_FILE = "photo.jpg"
        private const val METADATA_FILE = "example.properties"
    }
}
