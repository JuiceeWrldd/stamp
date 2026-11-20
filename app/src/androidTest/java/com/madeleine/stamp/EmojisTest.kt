package com.madeleine.stamp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.madeleine.stamp.data.Emojis
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmojisTest {
    @Test
    fun simpleEmojis() = assertEquals(listOf("😀", "😂"), Emojis.split("😀😂"))

    @Test
    fun spacesAreIgnored() = assertEquals(listOf("😀", "🎉"), Emojis.split("  😀  🎉 "))

    @Test
    fun keepsAtMostThree() = assertEquals(listOf("1️⃣", "2️⃣", "3️⃣"), Emojis.split("1️⃣2️⃣3️⃣4️⃣"))

    @Test
    fun compoundEmojisStayWhole() {
        // tono de piel, familia (ZWJ), bandera y corazón con selector de variación
        assertEquals(listOf("👍🏽", "👨‍👩‍👧", "🇨🇴"), Emojis.split("👍🏽👨‍👩‍👧🇨🇴❤️"))
        assertEquals(listOf("❤️"), Emojis.split("❤️"))
    }

    @Test
    fun emptyTextFallsBackToDefault() {
        assertEquals(listOf("😀"), Emojis.split(""))
        assertEquals(listOf("😀"), Emojis.split("   "))
    }

    @Test
    fun commasAreNotSavedAsEmojis() {
        // El proveedor une los emojis con "," y WhatsApp los separa por ",":
        // una coma guardada como "emoji" llegaría a WhatsApp como un emoji vacío.
        assertEquals(listOf("😀", "🎉"), Emojis.split("😀,🎉"))
        assertEquals(listOf("😀"), Emojis.split(","))
    }
}
