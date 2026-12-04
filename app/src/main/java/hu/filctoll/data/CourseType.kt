package hu.filctoll.data

/** Az óra típusa. */
enum class CourseType(val label: String) {
    LECTURE("Előadás"),
    PRACTICE("Gyakorlat"),
    LAB("Labor"),
    OTHER("Egyéb");

    companion object {
        private val courseCode = Regex("""\(([^()]*)\)\s*$""")
        private val trailingDigits = Regex("""(\d+)$""")

        /**
         * Típus a címből. Először kulcsszavak ("labor", "gyakorlat", "előadás"), aztán a Neptun-kurzuskód
         * a cím végi zárójelben (BME-szokás szerint):
         *  - L… / …_L… → labor (L07, 5_LM_3)
         *  - G… / …_G… → gyakorlat (G07, 5_GY_2)
         *  - E… / …_E… → előadás (E, E1, 5_EM_A)
         *  - különben a végén lévő szám: egyjegyű → előadás (1, A1, IA0), többjegyű → gyakorlat (17, A07, IA07)
         */
        fun detect(title: String): CourseType {
            val t = title.lowercase()
            when {
                "tanköri" in t -> return OTHER
                "labor" in t -> return LAB
                "gyakorlat" in t || Regex("""\bgyak\b""").containsMatchIn(t) -> return PRACTICE
                "előadás" in t || Regex("""\bea\b""").containsMatchIn(t) -> return LECTURE
            }
            val code = courseCode.find(title)?.groupValues?.get(1)?.trim()?.uppercase()
            if (code.isNullOrEmpty()) return OTHER
            return when {
                Regex("""(^|_)L""").containsMatchIn(code) -> LAB
                Regex("""(^|_)G""").containsMatchIn(code) -> PRACTICE
                Regex("""(^|_)E""").containsMatchIn(code) -> LECTURE
                else -> when (trailingDigits.find(code)?.value?.length) {
                    null -> OTHER
                    1 -> LECTURE
                    else -> PRACTICE
                }
            }
        }
    }
}
