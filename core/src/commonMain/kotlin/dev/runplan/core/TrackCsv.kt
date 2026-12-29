package dev.runplan.core

/** A GPS track as text, one line per fix: how the phone stores tracks and how a watch sends them. */
object TrackCsv {
    const val HEADER = "t_ms,lat,lon,alt,acc,speed,speed_acc,dist,f_lat,f_lon,f_speed,baro_alt"

    fun line(p: TrackPoint): String =
        "${p.tMs},${p.lat},${p.lon},${p.alt},${p.acc},${p.speed},${p.speedAcc},${p.dist},${p.fLat},${p.fLon},${p.fSpeed},${p.baroAlt}"

    /** Null for the header or a damaged line. Older tracks have fewer columns. */
    fun parse(line: String): TrackPoint? {
        val c = line.split(',')
        return runCatching {
            TrackPoint(
                c[0].toLong(), c[1].toDouble(), c[2].toDouble(), c[3].toDouble(), c[4].toFloat(),
                c.getOrNull(5)?.toFloatOrNull() ?: Float.NaN, c.getOrNull(6)?.toFloatOrNull() ?: Float.NaN,
                c.getOrNull(7)?.toDoubleOrNull() ?: Double.NaN, c.getOrNull(8)?.toDoubleOrNull() ?: Double.NaN,
                c.getOrNull(9)?.toDoubleOrNull() ?: Double.NaN, c.getOrNull(10)?.toDoubleOrNull() ?: Double.NaN,
                c.getOrNull(11)?.toDoubleOrNull() ?: Double.NaN,
            )
        }.getOrNull()
    }
}
