package com.nightstand.world

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the sun and the moon are overhead (sub-solar / sub-lunar point) at a moment, and how high
 * the sun stands anywhere. Low-precision almanac formulas (sun ≈ 0.01°, moon ≈ 0.5°) — plenty for a map.
 */
object Sky {
    data class Point(val lat: Double, val lon: Double)

    private const val J2000_MS = 946_728_000_000L // 2000-01-01T12:00:00Z
    private fun days(ms: Long) = (ms - J2000_MS) / 86_400_000.0
    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun gmst(d: Double) = (280.46061837 + 360.98564736629 * d).mod(360.0)
    private fun sub(raDeg: Double, decRad: Double, d: Double) =
        Point(deg(decRad), ((raDeg - gmst(d) + 540.0).mod(360.0)) - 180.0)

    fun sun(ms: Long): Point {
        val d = days(ms)
        val g = rad(357.529 + 0.98560028 * d); val q = 280.459 + 0.98564736 * d
        val l = rad(q + 1.915 * sin(g) + 0.020 * sin(2 * g)); val e = rad(23.439 - 3.6e-7 * d)
        val dec = asin(sin(e) * sin(l)); val ra = deg(atan2(cos(e) * sin(l), cos(l)))
        return sub(ra, dec, d)
    }

    fun moon(ms: Long): Point {
        val d = days(ms)
        val l = 218.316 + 13.176396 * d; val m = rad(134.963 + 13.064993 * d); val f = rad(93.272 + 13.229350 * d)
        val lon = rad(l + 6.289 * sin(m)); val lat = rad(5.128 * sin(f)); val e = rad(23.439)
        val ra = deg(atan2(sin(lon) * cos(e) - tan(lat) * sin(e), cos(lon)))
        val dec = asin(sin(lat) * cos(e) + cos(lat) * sin(e) * sin(lon))
        return sub(ra, dec, d)
    }

    /** The sun's altitude in degrees at (lat, lon) when it is overhead at [s]. */
    fun sunAlt(lat: Double, lon: Double, s: Point): Double =
        deg(asin(sin(rad(lat)) * sin(rad(s.lat)) + cos(rad(lat)) * cos(rad(s.lat)) * cos(rad(lon - s.lon))))

    /** Latitude of the day/night line at [lon] (sun altitude 0). */
    fun terminatorLat(lon: Double, s: Point): Double {
        val dec = if (kotlin.math.abs(s.lat) < 0.05) 0.05 else s.lat
        return deg(kotlin.math.atan(-cos(rad(lon - s.lon)) / tan(rad(dec))))
    }
}
