package dev.drivebridge.app.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritePlacesTest {
    @Test
    fun readsTakeoutSavedPlacesJson() {
        val json = """
            {"type":"FeatureCollection","features":[
              {"geometry":{"coordinates":[31.2357,30.0444],"type":"Point"},
               "properties":{"google_maps_url":"http://maps.google.com/?cid=1","location":{"name":"ميدان التحرير","address":"القاهرة"}},"type":"Feature"},
              {"geometry":{"coordinates":[0,0],"type":"Point"},
               "properties":{"google_maps_url":"https://www.google.com/maps/search/30.1000,31.4000","location":{"name":"Club"}},"type":"Feature"}
            ]}
        """.trimIndent()
        val list = FavoritePlaces.parseExport(json)
        assertEquals(2, list.size)
        assertEquals("ميدان التحرير", list[0].name)
        assertEquals(30.0444, list[0].lat!!, 1e-6)
        assertEquals(31.2357, list[0].lng!!, 1e-6)
        assertEquals("القاهرة", list[0].note)
        // [0, 0] means "no coordinates": taken from the link instead.
        assertEquals(30.1, list[1].lat!!, 1e-6)
        assertEquals(31.4, list[1].lng!!, 1e-6)
    }

    @Test
    fun readsSavedListCsv() {
        val csv = "﻿Title,Note,URL,Tags,Comment\n" +
            "\"Cafe, Zamalek\",,https://www.google.com/maps/place/Cafe/data=!4m2!3m1!1s0x0:0x1,,\n" +
            "Mall,\"nice \"\"one\"\"\",\"https://www.google.com/maps/place/Mall/@30.0300,31.2100,17z\",,\n"
        val list = FavoritePlaces.parseExport(csv)
        assertEquals(2, list.size)
        assertEquals("Cafe, Zamalek", list[0].name)
        assertNull(list[0].lat) // the name will be looked up
        assertEquals("Mall", list[1].name)
        assertEquals("nice \"one\"", list[1].note)
        assertEquals(30.03, list[1].lat!!, 1e-6)
    }

    @Test
    fun otherFilesGiveNothing() {
        assertTrue(FavoritePlaces.parseExport("hello world").isEmpty())
        assertTrue(FavoritePlaces.parseExport("{\"a\":1}").isEmpty())
    }

    @Test
    fun namesMatchWhateverTheSpelling() {
        assertEquals(FavoritePlaces.fold("مدرسة أحمد"), FavoritePlaces.fold("مدرسه احمد"))
        val list = listOf(FavoritePlace("Gym", 1.0, 2.0), FavoritePlace("Gym", 1.0, 2.0))
        assertEquals(list, FavoritePlaces.decode(FavoritePlaces.encode(list)))
    }
}
