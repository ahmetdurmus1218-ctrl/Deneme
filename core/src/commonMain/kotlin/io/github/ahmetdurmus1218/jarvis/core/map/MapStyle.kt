package io.github.ahmetdurmus1218.jarvis.core.map

/** Colours (0xAARRGGBB) of the map: night fits Rick's dark look, day is for bright sun. */
class MapStyle(
    val night: Boolean,
    val land: Int, val town: Int, val shops: Int, val industry: Int, val farm: Int, val grass: Int, val forest: Int, val park: Int, val sand: Int, val rock: Int,
    val cemetery: Int, val school: Int, val health: Int, val airport: Int, val water: Int, val pitch: Int, val parking: Int, val square: Int, val runway: Int,
    val building: Int, val buildingEdge: Int, val casing: Int, val motorway: Int, val trunk: Int, val primary: Int, val secondary: Int, val tertiary: Int, val street: Int, val service: Int,
    val path: Int, val track: Int, val rail: Int, val metro: Int, val ferry: Int, val border: Int,
    val text: Int, val dimText: Int, val halo: Int, val waterText: Int, val greenText: Int,
) {
    fun group(g: PlaceGroup): Int = when (g) {
        PlaceGroup.HEALTH -> 0xFFE5484D.toInt()
        PlaceGroup.SAFETY -> 0xFF3E7BFA.toInt()
        PlaceGroup.CAR -> 0xFF5B7FA6.toInt()
        PlaceGroup.MONEY -> 0xFF2F9E6E.toInt()
        PlaceGroup.SHOP -> 0xFF4A86E8.toInt()
        PlaceGroup.FOOD -> 0xFFE8833A.toInt()
        PlaceGroup.SLEEP -> 0xFFD1589A.toInt()
        PlaceGroup.FAITH -> 0xFF7D8896.toInt()
        PlaceGroup.SCHOOL -> 0xFF8A6D4E.toInt()
        PlaceGroup.CULTURE -> 0xFF16A3A3.toInt()
        PlaceGroup.NATURE -> 0xFF3F9A55.toInt()
        PlaceGroup.SPORT -> 0xFF3F9A55.toInt()
        PlaceGroup.TRANSPORT -> 0xFF4D7DD8.toInt()
        else -> 0xFF7A8594.toInt()
    }

    fun road(c: RoadClass): Int = when (c) {
        RoadClass.MOTORWAY -> motorway; RoadClass.TRUNK -> trunk; RoadClass.PRIMARY -> primary; RoadClass.SECONDARY -> secondary; RoadClass.TERTIARY -> tertiary
        RoadClass.SERVICE -> service; RoadClass.TRACK -> track; RoadClass.FOOTWAY, RoadClass.CYCLEWAY, RoadClass.PATH, RoadClass.STEPS -> path; RoadClass.PEDESTRIAN -> square
        else -> street
    }

    fun area(k: DrawKind, detail: Int): Int = when (k) {
        DrawKind.TOWN_AREA -> if (detail == 1) shops else town; DrawKind.INDUSTRY_AREA -> industry; DrawKind.FARM -> farm; DrawKind.GRASS -> grass; DrawKind.FOREST -> forest; DrawKind.PARK -> park
        DrawKind.SAND -> sand; DrawKind.ROCK -> rock; DrawKind.CEMETERY -> cemetery; DrawKind.SCHOOL_AREA -> school; DrawKind.HOSPITAL_AREA -> health; DrawKind.AIRPORT_AREA -> airport
        DrawKind.SEA, DrawKind.WATER -> water; DrawKind.PITCH -> pitch; DrawKind.PARKING_AREA -> parking; DrawKind.SQUARE -> square; DrawKind.RUNWAY_AREA -> runway; else -> building
    }

    companion object {
        private fun c(rgb: Long) = (0xFF000000L or rgb).toInt()

        /** Width of a road in dp at [zoom]; 0: not drawn yet. */
        fun width(c: RoadClass, link: Boolean, zoom: Double): Double {
            val t = when (c) {
                RoadClass.MOTORWAY -> doubleArrayOf(5.0, 1.1, 8.0, 2.0, 11.0, 3.4, 14.0, 7.0, 16.0, 13.0, 18.0, 26.0, 20.0, 60.0)
                RoadClass.TRUNK -> doubleArrayOf(5.5, 0.9, 8.0, 1.7, 11.0, 3.0, 14.0, 6.4, 16.0, 12.0, 18.0, 25.0, 20.0, 58.0)
                RoadClass.PRIMARY -> doubleArrayOf(8.0, 0.9, 11.0, 2.2, 14.0, 5.6, 16.0, 11.0, 18.0, 23.0, 20.0, 54.0)
                RoadClass.SECONDARY -> doubleArrayOf(9.0, 0.7, 11.0, 1.6, 14.0, 4.8, 16.0, 10.0, 18.0, 21.0, 20.0, 50.0)
                RoadClass.TERTIARY -> doubleArrayOf(10.5, 0.6, 12.0, 1.3, 14.0, 3.8, 16.0, 8.6, 18.0, 19.0, 20.0, 46.0)
                RoadClass.UNCLASSIFIED, RoadClass.RESIDENTIAL, RoadClass.LIVING_STREET -> doubleArrayOf(12.3, 0.5, 13.5, 1.2, 14.5, 2.6, 16.0, 6.4, 18.0, 16.0, 20.0, 40.0)
                RoadClass.PEDESTRIAN -> doubleArrayOf(13.5, 0.7, 16.0, 4.6, 18.0, 11.0, 20.0, 26.0)
                RoadClass.SERVICE -> doubleArrayOf(14.5, 0.7, 16.0, 3.0, 18.0, 8.0, 20.0, 20.0)
                RoadClass.TRACK -> doubleArrayOf(13.8, 0.6, 16.0, 1.6, 18.0, 3.0, 20.0, 7.0)
                RoadClass.FERRY -> doubleArrayOf(7.0, 0.8, 14.0, 1.3, 18.0, 2.0)
                else -> doubleArrayOf(14.8, 0.6, 16.0, 1.2, 18.0, 2.4, 20.0, 6.0)
            }
            if (zoom < t[0]) return 0.0
            var i = 2
            while (i < t.size && t[i] < zoom) i += 2
            val w = if (i >= t.size) t[t.size - 1] else t[i - 1] + (t[i + 1] - t[i - 1]) * (zoom - t[i - 2]) / (t[i] - t[i - 2])
            return if (link) w * 0.66 else w
        }

        val NIGHT = MapStyle(
            true, land = c(0x15181D), town = c(0x1B1F26), shops = c(0x221F29), industry = c(0x1E1E27), farm = c(0x171C1B), grass = c(0x17231D), forest = c(0x15271E), park = c(0x1A3325), sand = c(0x2B2920), rock = c(0x202226),
            cemetery = c(0x1B2A21), school = c(0x23232F), health = c(0x30202A), airport = c(0x1E2230), water = c(0x0D2338), pitch = c(0x1F3D2C), parking = c(0x20242D), square = c(0x2A2E38), runway = c(0x343A48),
            building = c(0x262B35), buildingEdge = c(0x313744), casing = c(0x0D0F13), motorway = c(0xB07A2E), trunk = c(0x93692F), primary = c(0x7A6440), secondary = c(0x5D6272), tertiary = c(0x4C5362), street = c(0x3A414E), service = c(0x2F3541),
            path = c(0x5A5348), track = c(0x4A4438), rail = c(0x565C69), metro = c(0x4F6FB5), ferry = c(0x3E6D9C), border = c(0x6C6478),
            text = c(0xE8EAEE), dimText = c(0xA9B0BC), halo = c(0x101317), waterText = c(0x6FA3D2), greenText = c(0x7FBF93),
        )
        val DAY = MapStyle(
            false, land = c(0xF4F3F0), town = c(0xECEBE7), shops = c(0xF5EDE6), industry = c(0xE9E7EC), farm = c(0xF1F2E6), grass = c(0xDDEBD0), forest = c(0xCBE3C1), park = c(0xC6E8BF), sand = c(0xF5EBCB), rock = c(0xE6E4E0),
            cemetery = c(0xD5E4CF), school = c(0xF2EBDD), health = c(0xFBE4E6), airport = c(0xE6E8F0), water = c(0xA5D2F1), pitch = c(0xB3DDAE), parking = c(0xEDEDF0), square = c(0xE4E2E6), runway = c(0xCFD3DD),
            building = c(0xE1DED9), buildingEdge = c(0xD0CCC6), casing = c(0xC9C6C0), motorway = c(0xF2A33C), trunk = c(0xF7BE62), primary = c(0xFBD88A), secondary = c(0xFFF0B8), tertiary = c(0xFFFFFF), street = c(0xFFFFFF), service = c(0xFBFBFA),
            path = c(0xB99F7E), track = c(0xC9B793), rail = c(0x9A9EA8), metro = c(0x5B7FD0), ferry = c(0x6E9FCC), border = c(0xA08DB0),
            text = c(0x23272E), dimText = c(0x5B636F), halo = c(0xFFFFFF), waterText = c(0x2F6FA8), greenText = c(0x2E7D46),
        )
    }
}
