package dev.glass.widgets

import dev.glass.widgets.core.ShopEntry
import dev.glass.widgets.core.ShopText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ShopTextTest {
    private fun one(text: String) = ShopText.parse(text).single()

    @Test fun readsTheQuantityAfterTheName() {
        assertEquals(ShopEntry("jogurt", "4 KS"), one("jogurt 4 ks"))
        assertEquals(ShopEntry("Mléko", "2 L"), one("  Mléko   2l "))
        assertEquals(ShopEntry("vejce", "10"), one("vejce 10"))
        assertEquals(ShopEntry("Kuřecí prsa", "500 G"), one("Kuřecí prsa 500 g."))
        assertEquals(ShopEntry("mléko", "1,5 L"), one("mléko 1,5 l"))
    }

    @Test fun readsItAsPeopleSayIt() {
        assertEquals(ShopEntry("mléka", "2 L"), one("2 litry mléka"))
        assertEquals(ShopEntry("mouka", "1 KG"), one("mouka 1 kilo"))
        assertEquals(ShopEntry("vajec", "10"), one("10 vajec"))
        assertEquals(ShopEntry("mléko", "2 X"), one("2x mléko"))
        assertEquals("a word that only starts like a unit is not one", ShopEntry("lahev vody", "1"), one("1 lahev vody"))
    }

    @Test fun knowsTheUnitsInTheirUsualForms() {
        assertEquals(ShopEntry("smetany", "2 DL"), one("2 dcl smetany"))
        assertEquals(ShopEntry("smetana", "2 DL"), one("smetana 2 dcl"))
        assertEquals(ShopEntry("šunky", "200 G"), one("200 gramu šunky"))
        assertEquals(ShopEntry("káva 3 v 1", "2 KS"), one("káva 3 v 1 2 ks"))
    }

    @Test fun leavesOtherNamesAlone() {
        for (name in listOf("Chléb", "7 up", "B12", "Toaletní papír", "mléko 3,5%", "káva 3 v 1", "tablety do myčky 4v1")) assertEquals(ShopEntry(name, ""), one(name))
    }

    @Test fun splitsSeveralItems() {
        assertEquals(listOf("mléko", "chléb", "vejce"), ShopText.parse("mléko 2 l, chléb\nvejce;").map { it.name })
        assertEquals(listOf(ShopEntry("mléko", "1,5 L"), ShopEntry("sůl", "")), ShopText.parse("mléko 1,5 l,sůl"))
        assertEquals(emptyList<ShopEntry>(), ShopText.parse(" , \n -"))
    }

    @Test fun comparesNamesWithoutAccentsAndCase() {
        assertEquals(ShopText.fold("Máslo"), ShopText.fold("MASLO "))
        assertNotEquals(ShopText.fold("Máslo"), ShopText.fold("Masko"))
    }

    @Test fun keepsNamesAtASaneLength() = assertEquals(ShopText.MAX_NAME, one("a".repeat(500)).name.length)

    @Test fun losesNothingOfASentenceWithoutCommas() {
        val said = "mléko 2 litry chléb 10 rohlíků máslo vejce toaletní papír jogurt banány"
        assertEquals(said, one(said).name)
    }
}
