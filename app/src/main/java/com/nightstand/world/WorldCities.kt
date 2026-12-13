package com.nightstand.world

/** Cities the World view can list (name, position, time zone). */
object WorldCities {
    data class City(val id: String, val name: String, val lat: Double, val lon: Double, val tz: String)

    val all = listOf(
        City("honolulu", "Honolulu", 21.31, -157.86, "Pacific/Honolulu"),
        City("anchorage", "Anchorage", 61.22, -149.9, "America/Anchorage"),
        City("los_angeles", "Los Angeles", 34.05, -118.24, "America/Los_Angeles"),
        City("san_francisco", "San Francisco", 37.77, -122.42, "America/Los_Angeles"),
        City("seattle", "Seattle", 47.61, -122.33, "America/Los_Angeles"),
        City("vancouver", "Vancouver", 49.28, -123.12, "America/Vancouver"),
        City("denver", "Denver", 39.74, -104.99, "America/Denver"),
        City("mexico_city", "Mexico City", 19.43, -99.13, "America/Mexico_City"),
        City("chicago", "Chicago", 41.88, -87.63, "America/Chicago"),
        City("dallas", "Dallas", 32.78, -96.8, "America/Chicago"),
        City("toronto", "Toronto", 43.65, -79.38, "America/Toronto"),
        City("new_york", "New York", 40.71, -74.0, "America/New_York"),
        City("miami", "Miami", 25.76, -80.19, "America/New_York"),
        City("bogota", "Bogotá", 4.71, -74.07, "America/Bogota"),
        City("sao_paulo", "São Paulo", -23.55, -46.63, "America/Sao_Paulo"),
        City("buenos_aires", "Buenos Aires", -34.6, -58.38, "America/Argentina/Buenos_Aires"),
        City("reykjavik", "Reykjavík", 64.15, -21.94, "Atlantic/Reykjavik"),
        City("london", "London", 51.51, -0.13, "Europe/London"),
        City("lisbon", "Lisbon", 38.72, -9.14, "Europe/Lisbon"),
        City("paris", "Paris", 48.86, 2.35, "Europe/Paris"),
        City("madrid", "Madrid", 40.42, -3.7, "Europe/Madrid"),
        City("berlin", "Berlin", 52.52, 13.4, "Europe/Berlin"),
        City("rome", "Rome", 41.9, 12.5, "Europe/Rome"),
        City("stockholm", "Stockholm", 59.33, 18.07, "Europe/Stockholm"),
        City("athens", "Athens", 37.98, 23.73, "Europe/Athens"),
        City("istanbul", "Istanbul", 41.01, 28.98, "Europe/Istanbul"),
        City("moscow", "Moscow", 55.76, 37.62, "Europe/Moscow"),
        City("cairo", "Cairo", 30.04, 31.24, "Africa/Cairo"),
        City("lagos", "Lagos", 6.52, 3.38, "Africa/Lagos"),
        City("nairobi", "Nairobi", -1.29, 36.82, "Africa/Nairobi"),
        City("johannesburg", "Johannesburg", -26.2, 28.05, "Africa/Johannesburg"),
        City("tel_aviv", "Tel Aviv", 32.09, 34.78, "Asia/Jerusalem"),
        City("dubai", "Dubai", 25.2, 55.27, "Asia/Dubai"),
        City("mumbai", "Mumbai", 19.08, 72.88, "Asia/Kolkata"),
        City("delhi", "Delhi", 28.61, 77.21, "Asia/Kolkata"),
        City("bangkok", "Bangkok", 13.76, 100.5, "Asia/Bangkok"),
        City("singapore", "Singapore", 1.35, 103.82, "Asia/Singapore"),
        City("hong_kong", "Hong Kong", 22.32, 114.17, "Asia/Hong_Kong"),
        City("shanghai", "Shanghai", 31.23, 121.47, "Asia/Shanghai"),
        City("beijing", "Beijing", 39.9, 116.41, "Asia/Shanghai"),
        City("seoul", "Seoul", 37.57, 126.98, "Asia/Seoul"),
        City("tokyo", "Tokyo", 35.68, 139.69, "Asia/Tokyo"),
        City("perth", "Perth", -31.95, 115.86, "Australia/Perth"),
        City("sydney", "Sydney", -33.87, 151.21, "Australia/Sydney"),
        City("melbourne", "Melbourne", -37.81, 144.96, "Australia/Melbourne"),
        City("auckland", "Auckland", -36.85, 174.76, "Pacific/Auckland"),
    )
    val defaultIds = listOf("new_york", "london", "dubai", "tokyo", "sydney")
    const val MAX = 5

    fun byId(id: String) = all.firstOrNull { it.id == id }
    /** A city in this time zone, to stand in for "home" before a location is known. */
    fun forZone(tz: String) = all.firstOrNull { it.tz == tz }
}
