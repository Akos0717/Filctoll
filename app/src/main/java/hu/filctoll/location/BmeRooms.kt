package hu.filctoll.location

/**
 * A Neptun a helyszínt BME-teremkódként adja meg (pl. "IB025", "R507", "E306ab", "QBF10"),
 * amit a Geocoder nem talál meg. Ezeket épületre képezzük le, így egy épület összes terme
 * egy helyszínként jelenik meg (egyszer kell pontosítani, ha kell).
 */
object BmeRooms {
    data class Building(val code: String, val label: String, val query: String)

    // "IB028", "R4L", "E1B", "F29", "St 101" – vagy a Q/I épület szárnyai: "QBP", "Q-I".
    private val room = Regex("""^(?:(St|Ch|CH|V1|V2|[IQKREFJTHZDL])[A-Za-z]{0,3}[\s.\-]*\d[\w.\-]*|([QI])-?[A-Z]{1,2})$""")

    private val addresses = mapOf(
        "I" to "Magyar tudósok körútja 2, Budapest",
        "Q" to "Magyar tudósok körútja 2, Budapest",
        "K" to "Műegyetem rakpart 3, Budapest",
        "R" to "Műegyetem rakpart 7, Budapest",
        "CH" to "Szent Gellért tér 4, Budapest",
        "F" to "Budafoki út 8, Budapest",
    )

    fun building(location: String): Building? {
        // Több terem esetén ("IB027, IB028, IE007") az első számít.
        val first = location.split(',', ';').first().trim()
        val m = room.matchEntire(first) ?: return null
        val code = m.groupValues[1].ifEmpty { m.groupValues[2] }.uppercase()
        val name = if (code == "CH") "Ch" else if (code == "ST") "St" else code
        return Building(
            code = code,
            label = "BME $name épület",
            query = addresses[code] ?: "BME $name épület, Budapest",
        )
    }
}
