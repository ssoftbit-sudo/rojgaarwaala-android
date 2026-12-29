package com.srijeesolution.rojgaarwaala

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Drawables that newer phones accept but older ones crash on; lint does not catch these. */
class OldAndroidDrawableTest {

    private val drawables = File("src/main/res").listFiles().orEmpty()
        .filter { it.name.startsWith("drawable") }
        .flatMap { it.listFiles().orEmpty().filter { file -> file.extension == "xml" } }

    @Test
    fun `gradient angles are multiples of 45, or Android 10 and older crash`() {
        assertTrue(drawables.isNotEmpty())
        val angle = Regex("android:angle=\"(-?[0-9.]+)\"")
        val bad = drawables.filter { file ->
            angle.findAll(file.readText()).any { it.groupValues[1].toFloat() % 45f != 0f }
        }
        assertEquals(emptyList<File>(), bad)
    }

    @Test
    fun `insets use percent only from Android 8, or Android 7 crashes`() {
        val percent = Regex("android:inset\\w*=\"[^\"]*%")
        val bad = drawables.filter { it.parentFile?.name == "drawable" && percent.containsMatchIn(it.readText()) }
        assertEquals(emptyList<File>(), bad)
    }
}
