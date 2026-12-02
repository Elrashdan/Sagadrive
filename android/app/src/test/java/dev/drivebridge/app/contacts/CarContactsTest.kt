package dev.drivebridge.app.contacts

import org.junit.Assert.assertEquals
import org.junit.Test

class CarContactsTest {
    private val all = listOf(
        CarContact("أحمد محمود", "0100 123 4567", "", true),
        CarContact("إيمان فتحى", "٠١٢٢٥٥٥٨٨٩٩", "", false),
        CarContact("Mohamed Work", "+20 2 2575 0000", "", false),
    )

    private fun names(q: String) = CarContacts.filter(all, q).map { it.name }

    @Test fun arabicSpellingVariantsMatch() {
        assertEquals(listOf("أحمد محمود"), names("احمد"))
        assertEquals(listOf("إيمان فتحى"), names("فتحي"))
        assertEquals(listOf("أحمد محمود"), names("مُحمود"))
    }

    @Test fun englishAndNumbers() {
        assertEquals(listOf("Mohamed Work"), names("WORK"))
        assertEquals(listOf("أحمد محمود"), names("1234"))
        assertEquals(listOf("إيمان فتحى"), names("5558"))
        assertEquals(all.map { it.name }, names("  "))
        assertEquals(emptyList<String>(), names("zzz"))
    }
}
