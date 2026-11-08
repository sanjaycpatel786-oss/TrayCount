package com.example.offlinepillcounter

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLearningExamplesTest {
    private val directory = Files.createTempDirectory("traycount-examples").toFile()
    private val examples = LocalLearningExamples(directory)

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun savesPhotoAndCorrectedCountLocally() {
        val jpeg = byteArrayOf(1, 2, 3)

        val saved = examples.save(jpeg, correctedCount = 34)

        assertEquals(1, examples.count())
        assertTrue(File(saved, "photo.jpg").readBytes().contentEquals(jpeg))
        val metadata = File(saved, "example.properties").readText()
        assertTrue(metadata.contains("count=34"))
        assertTrue(metadata.contains("labelType=corrected-count-only"))
    }

    @Test
    fun clearsAllSavedExamples() {
        examples.save(byteArrayOf(1), correctedCount = 4)
        examples.save(byteArrayOf(2), correctedCount = 5)

        examples.clear()

        assertEquals(0, examples.count())
    }

}
