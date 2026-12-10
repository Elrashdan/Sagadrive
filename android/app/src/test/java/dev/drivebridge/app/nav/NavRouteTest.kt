package dev.drivebridge.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavRouteTest {
    // North 1112 m, then east ~964 m: a right turn at the corner.
    private val corner = 30.01 to 31.0
    private val route = NavRoute(
        points = listOf(30.0 to 31.0, 30.005 to 31.0, corner, 30.01 to 31.005, 30.01 to 31.01),
        steps = listOf(
            NavStep("depart", "", "شارع أ", "", 0, 0.0),
            NavStep("turn", "right", "شارع ب", "", 0, 1113.2),
            NavStep("arrive", "", "", "", 0, 2077.0),
        ),
        meters = 2077.0, seconds = 208.0,
    )

    @Test fun mapGreysTheDrivenShareOfTheRoute() {
        // The map measures its route 0..1 (meters = 1) to grey the part behind the arrow.
        val line = NavRoute(listOf(30.0 to 31.0, 30.0 to 31.001, 30.0 to 31.003), emptyList(), 1.0, 0.0)
        assertEquals(0.5, line.locate(30.0001, 31.0015).alongM, 0.01)
        assertEquals(1.0, line.locate(30.0, 31.004).alongM, 1e-9)
        assertEquals(0.0, line.locate(30.0, 30.999).alongM, 1e-9)
    }

    @Test
    fun straightOnIsNotSpoken() {
        val t = NavTracker(NavRoute(route.points, route.steps.toMutableList().also { it[1] = NavStep("new name", "straight", "شارع ب", "", 0, 1113.2) }, route.meters, route.seconds))
        assertFalse(t.update(30.0082, 31.0, 60, 1_000).say)
        assertFalse(t.update(30.0095, 31.0, 60, 3_000).say)
    }

    @Test
    fun measuresAlongTheRoute() {
        val p = route.locate(30.005, 31.0001)
        assertEquals(556.0, p.alongM, 8.0)
        assertEquals(9.6, p.offM, 1.0)
        assertEquals(2077.0, route.locate(30.01, 31.01, 2).alongM, 2.0)
    }

    @Test
    fun announcesTwiceThenMovesToTheNextStep() {
        val t = NavTracker(route)
        assertFalse("too early", t.update(30.002, 31.0, 60, 0).say)
        val early = t.update(30.0082, 31.0, 60, 1_000)
        assertTrue(early.say)
        assertEquals("turn", early.step.type)
        assertEquals(200.0, early.toStepM, 8.0)
        assertFalse("not repeated", t.update(30.0085, 31.0, 60, 2_000).say)
        assertTrue("final call", t.update(30.0095, 31.0, 60, 3_000).say)
        assertEquals("arrive", t.update(30.01, 31.001, 60, 4_000).step.type)
    }

    @Test
    fun offRouteOnlyAfterFourSeconds() {
        val t = NavTracker(route)
        t.update(30.004, 31.0, 40, 0)
        assertFalse(t.update(30.004, 31.001, 40, 1_000).offRoute)
        assertFalse(t.update(30.004, 31.001, 40, 4_500).offRoute)
        assertTrue(t.update(30.004, 31.001, 40, 5_600).offRoute)
        assertFalse("back on route", t.update(30.0045, 31.0, 40, 6_000).offRoute)
    }

    @Test
    fun arrivesOnlyWhenStoppedAtThePlaceOrPastIt() {
        val t = NavTracker(route)
        t.update(30.01, 31.005, 30, 0, 90f)
        assertFalse("10 m short and still driving", t.update(30.01, 31.0099, 20, 1_000, 90f).arrived)
        assertFalse("crawling, not yet 10 s", t.update(30.01, 31.0099, 3, 2_000).arrived)
        assertFalse(t.update(30.01, 31.0099, 3, 11_000).arrived)
        assertTrue("stopped 10 s within 30 m", t.update(30.01, 31.0099, 2, 12_100).arrived)
        val past = NavTracker(route)
        past.update(30.01, 31.0099, 20, 0, 90f)
        assertTrue("drove past it", past.update(30.01, 31.0101, 20, 1_000, 90f).arrived)
        assertTrue(past.arrivedHow.startsWith("9 m from the place, 20 km/h, place behind"))
    }

    @Test
    fun aPlaceSetBackFromTheRoadWidensTheRadius() {
        val yard = NavTracker(route, 30.0104 to 31.01) // ~44 m north of where the road ends
        assertEquals(74.0, yard.arriveRadiusM, 2.0)
        yard.update(30.01, 31.01, 2, 1)
        assertTrue(yard.update(30.01, 31.01, 1, 10_001).arrived)
        val far = NavTracker(route, 30.012 to 31.01) // 220 m off the road: the road's end is the goal
        assertEquals(30.0, far.arriveRadiusM, 0.1)
    }

    @Test
    fun aStreetOrAreaResultIsRoughOnly() {
        assertTrue(dev.drivebridge.app.video.Poi("شارع التحرير", 30.0, 31.0, null, type = "street").roughly)
        assertTrue(dev.drivebridge.app.video.Poi("الشروق", 30.0, 31.0, null, type = "city").roughly)
        assertFalse(dev.drivebridge.app.video.Poi("محطة", 30.0, 31.0, null, type = "house").roughly)
        assertFalse(dev.drivebridge.app.video.Poi("ميدان", 30.0, 31.0, null).roughly)
    }

    @Test
    fun arabicInstructions() {
        assertEquals("انعطف إلى اليمين إلى شارع ب", NavText.instruction(route.steps[1], true))
        assertEquals("Turn right onto شارع ب", NavText.instruction(route.steps[1], false))
        assertEquals("الزم اليسار إلى كوبري 6 أكتوبر", NavText.instruction(NavStep("fork", "slight left", "كوبري 6 أكتوبر", "", 0, 0.0), true))
        assertEquals("ادخل الدوار واخرج من المخرج 2", NavText.instruction(NavStep("roundabout", "right", "", "", 2, 0.0), true))
        assertEquals("اخرج إلى اليمين إلى ميدان العباسية", NavText.instruction(NavStep("off ramp", "slight right", "", "ميدان العباسية", 0, 0.0), true))
        assertEquals("قم بالدوران للخلف", NavText.instruction(NavStep("turn", "uturn", "x", "", 0, 0.0), true))
    }

    @Test
    fun placesFromGoogleMapsLinksAndCoordinates() {
        assertEquals(30.0561 to 31.2394, Places.coordinates("30.0561, 31.2394"))
        assertEquals(30.0561 to 31.2394, Places.coordinates("٣٠٫٠٥٦١، ٣١٫٢٣٩٤"))
        assertEquals("the pin, not the view", 30.06 to 31.24, Places.coordinates("https://www.google.com/maps/place/X/@30.01,31.02,17z/data=!3m1!4b1!4m6!3m5!8m2!3d30.06!4d31.24!16s"))
        assertEquals(30.06 to 31.24, Places.coordinates("https://maps.google.com/?q=30.06,31.24"))
        assertEquals(30.06 to 31.24, Places.coordinates("https://www.google.com/maps/search/30.06,+31.24?entry=tts"))
        assertEquals(null, Places.coordinates("شارع 26 يوليو"))
        assertEquals(null, Places.coordinates("130.5, 31.2"))
        assertTrue(Places.isMapLink("https://maps.app.goo.gl/abc") && Places.isMapLink("https://www.google.com.eg/maps"))
        assertTrue(!Places.isMapLink("https://google.com.evil.example/maps") && !Places.isMapLink("http://maps.app.goo.gl/abc"))
    }

    @Test
    fun readsOpenRouteServiceRoute() {
        val json = org.json.JSONObject(
            """{"type":"FeatureCollection","features":[{"type":"Feature",
            "geometry":{"type":"LineString","coordinates":[[31.0,30.0],[31.0,30.01],[31.01,30.01]]},
            "properties":{"summary":{"distance":2077.0,"duration":208.0},"segments":[{"distance":2077.0,"duration":208.0,"steps":[
              {"distance":1113.2,"duration":100,"type":11,"instruction":"Head north","name":"شارع أ","way_points":[0,1]},
              {"distance":963.8,"duration":108,"type":1,"instruction":"Turn right","name":"-","way_points":[1,2]},
              {"distance":0,"duration":0,"type":10,"instruction":"Arrive","name":"-","way_points":[2,2]}]}]}}]}""",
        )
        val r = NavRoute.parseOrs(json)
        assertEquals(30.0 to 31.0, r.points.first()) // GeoJSON is lng,lat: must come out lat,lng
        assertEquals(2077.0, r.meters, 0.1)
        assertEquals(listOf("depart", "turn", "arrive"), r.steps.map { it.type })
        assertEquals("right", r.steps[1].modifier)
        assertEquals("", r.steps[1].name) // ORS writes "-" for an unnamed road
        assertEquals(1113.2, r.steps[1].alongM, 0.1)
        assertEquals("انعطف إلى اليمين", NavText.instruction(r.steps[1], true))
    }

    private fun fixture(name: String) = org.json.JSONObject(javaClass.getResource("/nav/$name")!!.readText())

    @Test
    fun readsARealOsrmAnswer() {
        // FOSSGIS, Tahrir Square → Downtown, saved 2026-12-02.
        val r = NavRoute.parseOsrm(fixture("osrm_cairo.json"))
        assertEquals(30.0444, r.points.first().first, 0.001) // lat first, not the GeoJSON lng
        assertEquals(1771.0, r.meters, 1.0)
        assertEquals("exit rotary", r.steps[1].type)
        assertEquals("اخرج من الدوار إلى شارع التحرير", NavText.instruction(r.steps[1], true))
        assertEquals("arrive", r.steps.last().type)
        assertEquals(listOf(r.meters), NavRoute.parseOsrmAll(fixture("osrm_cairo.json")).map { it.meters }) // one route asked, one back
        assertEquals(r.meters, r.steps.last().alongM, 5.0)
    }

    @Test
    fun readsARealPhotonAnswerWithoutDuplicates() {
        val list = Places.parse(fixture("photon_cairo.json"), null)
        assertEquals(1, list.size) // three copies of the square in OSM, one row for the driver
        assertEquals("ميدان التحرير", list[0].name)
        assertEquals(30.0444, list[0].lat, 0.001)
    }

    @Test
    fun spokenArabicNumbersAndTimes() {
        assertEquals("بعد 200 متر", NavText.spokenDistance(210.0, true))
        assertEquals("بعد 150 مترًا", NavText.spokenDistance(160.0, true))
        assertEquals("بعد 50 مترًا", NavText.spokenDistance(20.0, true))
        assertEquals("بعد كيلومتر", NavText.spokenDistance(1_100.0, true))
        assertEquals("بعد كيلومترين", NavText.spokenDistance(2_100.0, true))
        assertEquals("بعد 1.5 كيلومتر", NavText.spokenDistance(1_400.0, true))
        assertEquals("In 3 kilometers", NavText.spokenDistance(2_900.0, false))
        assertEquals("5 دقائق", NavText.duration(300.0, true))
        assertEquals("12 دقيقة", NavText.duration(720.0, true))
        assertEquals("1 ساعة 5 دقائق", NavText.duration(3_900.0, true))
        assertEquals("2 h", NavText.duration(7_200.0, false))
        assertEquals("1 س 5 د", NavText.duration(3_900.0, true, short = true))
    }

    @Test
    fun failureReasons() {
        assertEquals(NavFailure.OFFLINE, routeFailure(java.io.IOException("No routing server answered", java.net.UnknownHostException("routing.openstreetmap.de"))))
        assertEquals(NavFailure.NO_ROUTE, routeFailure(org.json.JSONException("No value for routes")))
        assertEquals(NavFailure.SERVER, routeFailure(java.io.IOException("HTTP 503")))
    }

    @Test
    fun distances() {
        assertEquals("2.4 كم", NavText.distance(2_410.0, true))
        assertEquals("350 m", NavText.distance(361.0, false))
        assertEquals("40 م", NavText.distance(43.0, true))
    }

    @Test
    fun readsTomTomRouteWithTraffic() {
        // Shape of TomTom's calculateRoute answer (instructionsType=coded): two routes, coded maneuvers.
        val json = org.json.JSONObject(
            """{"routes":[
              {"summary":{"lengthInMeters":1200,"travelTimeInSeconds":300,"trafficDelayInSeconds":60},
               "legs":[{"points":[{"latitude":30.0,"longitude":31.0},{"latitude":30.005,"longitude":31.0},{"latitude":30.005,"longitude":31.006}]}],
               "guidance":{"instructions":[
                 {"routeOffsetInMeters":0,"maneuver":"DEPART","street":"A"},
                 {"routeOffsetInMeters":556,"maneuver":"TURN_RIGHT","street":"شارع ب"},
                 {"routeOffsetInMeters":800,"maneuver":"ROUNDABOUT_RIGHT","roundaboutExitNumber":2},
                 {"routeOffsetInMeters":1200,"maneuver":"ARRIVE"}]},
               "sections":[{"startPointIndex":0,"endPointIndex":2,"sectionType":"TRAVEL_MODE"},
                 {"startPointIndex":1,"endPointIndex":2,"sectionType":"TRAFFIC","magnitudeOfDelay":3},
                 {"startPointIndex":0,"endPointIndex":1,"sectionType":"TRAFFIC","magnitudeOfDelay":0}]},
              {"summary":{"lengthInMeters":1500,"travelTimeInSeconds":320},
               "legs":[{"points":[{"latitude":30.0,"longitude":31.0},{"latitude":30.006,"longitude":31.006}]}]}
            ]}""",
        )
        val routes = NavRoute.parseTomTom(json)
        assertEquals(2, routes.size)
        val r = routes[0]
        assertEquals(3, r.points.size)
        assertEquals(300.0, r.seconds, 0.1)
        assertEquals("turn" to "right", r.steps[1].type to r.steps[1].modifier)
        assertEquals("شارع ب", r.steps[1].name)
        assertEquals(556.0, r.steps[1].alongM, 0.1)
        assertEquals("roundabout", r.steps[2].type)
        assertEquals(2, r.steps[2].exit)
        assertEquals("arrive", r.steps[3].type)
        assertTrue(routes[1].steps.isEmpty())
        // Traffic: only a known delay counts (magnitude 0 = unknown is left out); delay 60 of 300 s = slower.
        assertEquals(listOf(Triple(1, 2, true)), r.jams.map { Triple(it.from, it.to, it.heavy) })
        assertEquals(1, r.trafficLevel)
        assertEquals(null, routes[1].trafficLevel)
    }

    @Test
    fun routeAheadIsCutAtTheArrowAndSplitByTraffic() {
        val pts = listOf(0.0 to 0.0, 0.0 to 1.0, 0.0 to 2.0, 0.0 to 3.0, 0.0 to 4.0)
        val kinds = dev.drivebridge.app.video.LibreCockpitMap.segmentKinds(pts.size, listOf(NavJam(2, 3, heavy = true), NavJam(3, 9, heavy = false)))
        assertEquals(listOf(0, 0, 2, 1), kinds.toList())
        // Arrow half way along the second segment: the line ahead starts exactly there.
        val pieces = dev.drivebridge.app.video.LibreCockpitMap.aheadPieces(pts, kinds, 1, 0.0 to 1.5)
        assertEquals(listOf(0, 2, 1), pieces.map { it.first })
        assertEquals(listOf(0.0 to 1.5, 0.0 to 2.0), pieces[0].second)
        assertEquals(listOf(0.0 to 2.0, 0.0 to 3.0), pieces[1].second)
        assertEquals(listOf(0.0 to 3.0, 0.0 to 4.0), pieces[2].second)
    }
}
