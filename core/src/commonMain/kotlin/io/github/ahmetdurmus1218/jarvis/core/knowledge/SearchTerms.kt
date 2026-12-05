package io.github.ahmetdurmus1218.jarvis.core.knowledge

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Turkish → English search words for the English books (MDWiki, Appropedia). A Turkish question finds
 * nothing in an English index ("yanık" ≠ "burn"); with the language model installed it translates the
 * query itself, without it this list does. It only changes the search: the pages stay in English and the
 * model (when installed) explains them in Turkish.
 *
 * Turkish suffixes are tolerated on the last word ("yanığa", "kanamada", "kırığı"), including the
 * k→ğ / t→d / p→b softening at the end of a stem.
 */
object SearchTerms {

    private val raw: List<Pair<String, String>> = listOf(
        // İlk yardım ve sağlık
        "ilk yardım" to "first aid", "kalp masajı" to "cardiopulmonary resuscitation", "suni solunum" to "rescue breathing",
        "yanık" to "burn", "kanama" to "bleeding", "burun kanaması" to "nosebleed", "kan" to "blood",
        "kırık" to "bone fracture", "çıkık" to "dislocation", "burkulma" to "sprain", "yara" to "wound", "kesik" to "cut wound",
        "enfeksiyon" to "infection", "iltihap" to "inflammation", "ateş" to "fever", "öksürük" to "cough", "ishal" to "diarrhea",
        "kusma" to "vomiting", "bulantı" to "nausea", "baş ağrısı" to "headache", "karın ağrısı" to "abdominal pain",
        "göğüs ağrısı" to "chest pain", "kalp krizi" to "myocardial infarction", "inme" to "stroke", "felç" to "stroke",
        "bayılma" to "syncope fainting", "bilinç kaybı" to "unconsciousness", "nefes darlığı" to "shortness of breath",
        "boğulma" to "choking", "suda boğulma" to "drowning", "astım" to "asthma", "alerji" to "allergy",
        "anafilaksi" to "anaphylaxis", "arı sokması" to "bee sting", "böcek sokması" to "insect bite",
        "yılan ısırığı" to "snakebite", "köpek ısırığı" to "dog bite", "ısırık" to "bite", "kuduz" to "rabies",
        "zehirlenme" to "poisoning", "zehir" to "poison", "gıda zehirlenmesi" to "food poisoning",
        "karbonmonoksit" to "carbon monoxide poisoning", "hipotermi" to "hypothermia", "donma" to "frostbite",
        "sıcak çarpması" to "heat stroke", "güneş çarpması" to "heat stroke", "susuzluk" to "dehydration",
        "sıvı kaybı" to "dehydration", "şeker hastalığı" to "diabetes", "diyabet" to "diabetes",
        "yüksek tansiyon" to "hypertension", "düşük tansiyon" to "hypotension", "tansiyon" to "blood pressure",
        "şok" to "shock", "nöbet" to "seizure", "sara" to "epilepsy", "epilepsi" to "epilepsy",
        "hamilelik" to "pregnancy", "gebelik" to "pregnancy", "doğum" to "childbirth", "bebek" to "infant", "çocuk" to "child",
        "turnike" to "tourniquet", "sargı" to "bandage", "bandaj" to "bandage", "atel" to "splint", "dikiş" to "surgical suture",
        "antibiyotik" to "antibiotic", "ağrı kesici" to "analgesic", "parasetamol" to "paracetamol", "ibuprofen" to "ibuprofen",
        "aspirin" to "aspirin", "ilaç" to "medication", "aşı" to "vaccine", "kolera" to "cholera", "tifo" to "typhoid fever",
        "sıtma" to "malaria", "grip" to "influenza", "nezle" to "common cold", "zatürre" to "pneumonia",
        "diş ağrısı" to "toothache", "diş" to "tooth", "göz" to "eye", "kulak" to "ear", "cilt" to "skin", "deri" to "skin",
        "kemik" to "bone", "kas" to "muscle", "omurga" to "spine", "boyun" to "neck", "kafa travması" to "head injury",
        "beyin sarsıntısı" to "concussion", "travma" to "trauma", "hijyen" to "hygiene", "el yıkama" to "hand washing",
        "dezenfeksiyon" to "disinfection", "kene" to "tick", "bit" to "lice", "uyuz" to "scabies", "sivrisinek" to "mosquito",
        "kaygı" to "anxiety", "depresyon" to "depression", "panik atak" to "panic attack", "stres" to "stress",
        "kalp" to "heart", "akciğer" to "lung", "böbrek" to "kidney", "karaciğer" to "liver", "mide" to "stomach",
        // Su ve gıda
        "içme suyu" to "drinking water", "su arıtma" to "water purification", "arıtma" to "purification", "su" to "water",
        "filtre" to "filter", "kaynatma" to "boiling", "klor" to "chlorine", "çamaşır suyu" to "bleach",
        "yağmur suyu" to "rainwater harvesting", "kuyu" to "water well", "yiyecek" to "food", "gıda" to "food", "besin" to "nutrition",
        "gıda saklama" to "food preservation", "konserve" to "canning", "kurutma" to "food drying", "tuzlama" to "salting",
        "ekmek" to "bread", "tarım" to "agriculture", "bahçe" to "garden", "tohum" to "seed", "kompost" to "compost",
        "toprak" to "soil", "sulama" to "irrigation", "tavuk" to "chicken", "hayvancılık" to "livestock", "balık" to "fish",
        "arıcılık" to "beekeeping", "beslenme" to "nutrition",
        // Barınma, enerji ve hayatta kalma
        "barınak" to "shelter", "çadır" to "tent", "ateş yakma" to "fire making", "kamp ateşi" to "campfire",
        "odun" to "firewood", "soba" to "stove", "ısınma" to "heating", "yalıtım" to "thermal insulation",
        "battaniye" to "blanket", "giysi" to "clothing", "ip" to "rope", "düğüm" to "knot", "pusula" to "compass",
        "harita" to "map", "yön bulma" to "navigation", "amatör telsiz" to "amateur radio", "telsiz" to "radio",
        "el feneri" to "flashlight", "pil" to "battery", "akü" to "battery", "güneş paneli" to "solar panel",
        "güneş enerjisi" to "solar energy", "rüzgar türbini" to "wind turbine", "jeneratör" to "electric generator",
        "elektrik" to "electricity", "enerji" to "energy", "biyogaz" to "biogas", "tuvalet" to "toilet", "atık" to "waste",
        "çöp" to "waste", "sabun" to "soap", "hayatta kalma" to "survival", "kamp" to "camping", "yürüyüş" to "hiking",
        // Afetler
        "deprem" to "earthquake", "sel" to "flood", "yangın" to "fire", "orman yangını" to "wildfire", "fırtına" to "storm",
        "kasırga" to "hurricane", "hortum" to "tornado", "heyelan" to "landslide", "çığ" to "avalanche", "tsunami" to "tsunami",
        "volkan" to "volcano", "kuraklık" to "drought", "afet" to "disaster", "tahliye" to "evacuation", "enkaz" to "rubble",
        "acil durum çantası" to "emergency kit", "deprem çantası" to "emergency kit", "acil durum" to "emergency",
        "gaz kaçağı" to "gas leak",
        // Tamir ve yapı
        "tamir" to "repair", "onarım" to "repair", "vida" to "screw", "tornavida" to "screwdriver", "çekiç" to "hammer",
        "testere" to "saw", "matkap" to "drill", "boru" to "pipe", "musluk" to "faucet", "sızıntı" to "leak",
        "tesisat" to "plumbing", "çatı" to "roof", "duvar" to "wall", "beton" to "concrete", "tuğla" to "brick",
        "ahşap" to "wood", "bisiklet" to "bicycle", "araba" to "car", "motor" to "engine", "lastik" to "tire", "fren" to "brake",
    )

    /** Normalized Turkish words of each entry, longest phrases first (so "su arıtma" wins over "su"). */
    private val entries: List<Pair<List<String>, String>> = raw
        .map { (tr, en) -> Turkish.normalize(tr).split(' ').filter { it.isNotBlank() } to en }
        .sortedByDescending { it.first.size }

    private val maxWords = entries.maxOf { it.first.size }

    /**
     * The English search for [query] ("yanığa ne yapılır" → "burn"), or null when no word is known.
     * Words that are not in the list are left out: a stray Turkish word only spoils an English search.
     */
    fun toEnglish(query: String): String? {
        val words = Turkish.normalize(query).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val hit = (minOf(maxWords, words.size - i) downTo 1).firstNotNullOfOrNull { n ->
                entries.firstOrNull { (tr, _) -> tr.size == n && phraseMatches(words.subList(i, i + n), tr) }?.let { n to it.second }
            }
            if (hit != null) {
                out += hit.second
                i += hit.first
            } else {
                i++
            }
        }
        return out.distinct().joinToString(" ").ifBlank { null }
    }

    /** All words but the last must match exactly; the last may carry a Turkish suffix. */
    private fun phraseMatches(words: List<String>, phrase: List<String>): Boolean =
        words.dropLast(1) == phrase.dropLast(1) && wordMatches(words.last(), phrase.last())

    private fun wordMatches(word: String, stem: String): Boolean {
        if (word == stem) return true
        // Short stems only match exactly: "su"/"sus", "deri"/"derin", "yara"/"yarar" are other words.
        if (stem.length < 5) return false
        val extra = word.length - stem.length
        if (extra !in 1..6) return false
        return word.startsWith(stem) || word.startsWith(soften(stem))
    }

    /** "yanık" + "a" → "yanığa": a final k, t, p turns into ğ, d, b before a vowel (normalized: g, d, b). */
    private fun soften(stem: String): String = when (stem.last()) {
        'k' -> stem.dropLast(1) + "g"
        't' -> stem.dropLast(1) + "d"
        'p' -> stem.dropLast(1) + "b"
        else -> stem
    }
}
