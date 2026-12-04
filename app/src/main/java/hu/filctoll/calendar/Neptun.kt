package hu.filctoll.calendar

/**
 * A Neptun naptár-exportjának sajátosságai.
 *
 * Óra: "Analízis 1 informatikusoknak ( - A1) - Nagy Ilona;Dr. Tasnádi Tamás Péter - Tanóra"
 * Határidő: "Zárthelyi (összegző értékelés) - Feladat - Határidő: 20:00:00"
 */
object Neptun {
    private val lesson = Regex("""^(.+?)\s*\(\s*-\s*([^)]*?)\s*\)\s*(?:-.*)?-\s*Tanóra\s*$""")

    fun isDeadline(title: String): Boolean =
        title.contains("Határidő:", ignoreCase = true) || title.contains(" - Feladat", ignoreCase = true)

    /** "Tárgy ( - Kurzus) - Oktatók - Tanóra" → "Tárgy (Kurzus)". Más címet változatlanul hagy. */
    fun cleanTitle(title: String): String {
        val m = lesson.matchEntire(title) ?: return title
        val subject = m.groupValues[1].trim()
        val course = m.groupValues[2].trim()
        return if (course.isEmpty()) subject else "$subject ($course)"
    }
}
