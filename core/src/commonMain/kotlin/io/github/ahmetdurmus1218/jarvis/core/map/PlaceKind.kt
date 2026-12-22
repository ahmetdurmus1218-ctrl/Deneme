package io.github.ahmetdurmus1218.jarvis.core.map

/** Colour family of a place on the map. */
enum class PlaceGroup { TOWN, STREET, HEALTH, SAFETY, CAR, MONEY, SHOP, FOOD, SLEEP, FAITH, SCHOOL, CULTURE, NATURE, SPORT, OFFICE, TRANSPORT, OTHER }

/**
 * What a place is. The order is part of the map file (new kinds only go at the end). [words]: how people ask for
 * it, normalized; [zoom]: from which zoom its sign is drawn.
 */
enum class PlaceKind(val label: String, val sign: String, val group: PlaceGroup, val zoom: Double, vararg val words: String) {
    COUNTRY("Ülke", "", PlaceGroup.TOWN, 3.0),
    PROVINCE("İl", "", PlaceGroup.TOWN, 5.0),
    CITY("Şehir", "", PlaceGroup.TOWN, 5.0),
    DISTRICT("İlçe", "", PlaceGroup.TOWN, 8.0),
    TOWN("Belde", "", PlaceGroup.TOWN, 8.5),
    SUBURB("Semt", "", PlaceGroup.TOWN, 12.0),
    VILLAGE("Köy", "", PlaceGroup.TOWN, 11.5),
    QUARTER("Mahalle", "", PlaceGroup.TOWN, 13.5),
    HAMLET("Mezra", "", PlaceGroup.TOWN, 13.0),
    ISLAND("Ada", "", PlaceGroup.NATURE, 10.0),
    STREET("Yol", "", PlaceGroup.STREET, 99.0),
    HOSPITAL("Hastane", "H", PlaceGroup.HEALTH, 13.0, "hastane", "acil servis"),
    CLINIC("Sağlık merkezi", "+", PlaceGroup.HEALTH, 15.0, "saglik ocagi", "aile sagligi merkezi", "aile hekimi", "klinik", "poliklinik", "saglik merkezi", "doktor"),
    PHARMACY("Eczane", "E", PlaceGroup.HEALTH, 15.5, "eczane"),
    DENTIST("Diş hekimi", "+", PlaceGroup.HEALTH, 16.5, "disci", "dis hekimi", "dis klinigi"),
    VET("Veteriner", "+", PlaceGroup.HEALTH, 16.5, "veteriner"),
    POLICE("Polis", "P", PlaceGroup.SAFETY, 14.5, "polis", "karakol", "emniyet", "polis merkezi", "jandarma"),
    FIRE_STATION("İtfaiye", "İ", PlaceGroup.SAFETY, 14.5, "itfaiye"),
    ASSEMBLY("Toplanma alanı", "T", PlaceGroup.SAFETY, 14.5, "toplanma alani", "toplanma yeri", "afet toplanma alani", "deprem toplanma alani"),
    FUEL("Akaryakıt", "⛽", PlaceGroup.CAR, 14.0, "benzin istasyonu", "benzinlik", "benzinci", "akaryakit", "petrol", "yakit", "mazot"),
    CHARGING("Şarj istasyonu", "⚡", PlaceGroup.CAR, 14.5, "sarj istasyonu", "elektrikli arac sarj", "sarj"),
    PARKING("Otopark", "P", PlaceGroup.CAR, 15.5, "otopark", "park yeri"),
    CAR_REPAIR("Oto servis", "🔧", PlaceGroup.CAR, 16.5, "oto tamirci", "tamirci", "oto servis", "lastikci", "sanayi"),
    CAR_WASH("Oto yıkama", "🚿", PlaceGroup.CAR, 17.0, "oto yikama"),
    CAR_RENTAL("Araç kiralama", "🔑", PlaceGroup.CAR, 16.5, "arac kiralama", "araba kiralama", "rent a car"),
    ATM("ATM", "₺", PlaceGroup.MONEY, 16.5, "atm", "bankamatik", "para cekme"),
    BANK("Banka", "₺", PlaceGroup.MONEY, 16.0, "banka"),
    EXCHANGE("Döviz", "₺", PlaceGroup.MONEY, 17.0, "doviz", "doviz burosu"),
    POST("PTT", "✉", PlaceGroup.OFFICE, 16.0, "ptt", "postane", "kargo"),
    SUPERMARKET("Market", "🛒", PlaceGroup.SHOP, 16.0, "market", "supermarket", "bakkal"),
    BAKERY("Fırın", "🥖", PlaceGroup.SHOP, 17.0, "firin", "ekmek", "pastane"),
    MALL("Alışveriş merkezi", "🛍", PlaceGroup.SHOP, 13.5, "avm", "alisveris merkezi"),
    MARKET("Pazar yeri", "🛒", PlaceGroup.SHOP, 15.5, "pazar", "pazar yeri", "semt pazari"),
    SHOP("Mağaza", "🛍", PlaceGroup.SHOP, 17.3, "magaza", "dukkan"),
    HAIRDRESSER("Kuaför", "✂", PlaceGroup.SHOP, 17.3, "kuafor", "berber"),
    RESTAURANT("Lokanta", "🍴", PlaceGroup.FOOD, 16.3, "restoran", "lokanta", "restaurant", "yemek", "kebapci", "pideci", "balikci"),
    CAFE("Kafe", "☕", PlaceGroup.FOOD, 16.5, "kafe", "cafe", "kahve", "kahveci", "cay bahcesi"),
    FAST_FOOD("Büfe", "🍔", PlaceGroup.FOOD, 17.0, "fast food", "bufe", "hamburger", "doner"),
    BAR("Bar", "🍸", PlaceGroup.FOOD, 17.0, "bar", "meyhane", "pub"),
    HOTEL("Otel", "🛏", PlaceGroup.SLEEP, 15.5, "otel", "hotel", "pansiyon", "konaklama", "hostel"),
    CAMP("Kamp alanı", "⛺", PlaceGroup.SLEEP, 14.0, "kamp alani", "kamp", "karavan"),
    MOSQUE("Cami", "🕌", PlaceGroup.FAITH, 15.0, "cami", "camii", "mescit"),
    CHURCH("Kilise", "⛪", PlaceGroup.FAITH, 15.5, "kilise"),
    SYNAGOGUE("Sinagog", "✡", PlaceGroup.FAITH, 15.5, "sinagog", "havra"),
    WORSHIP("İbadet yeri", "🛐", PlaceGroup.FAITH, 16.0, "cemevi", "ibadet yeri"),
    SCHOOL("Okul", "🏫", PlaceGroup.SCHOOL, 15.0, "okul", "ilkokul", "ortaokul", "lise"),
    KINDERGARTEN("Anaokulu", "🧸", PlaceGroup.SCHOOL, 16.0, "anaokulu", "kres"),
    UNIVERSITY("Üniversite", "🎓", PlaceGroup.SCHOOL, 13.5, "universite", "fakulte", "kampus", "yuksekokul"),
    COURSE("Kurs", "🎓", PlaceGroup.SCHOOL, 17.0, "kurs", "surucu kursu", "dershane"),
    LIBRARY("Kütüphane", "📚", PlaceGroup.CULTURE, 15.0, "kutuphane"),
    MUSEUM("Müze", "🏛", PlaceGroup.CULTURE, 14.0, "muze"),
    HISTORIC("Tarihî yer", "🏛", PlaceGroup.CULTURE, 14.5, "tarihi yer", "oren yeri", "antik kent", "kale", "harabe"),
    ATTRACTION("Gezilecek yer", "📷", PlaceGroup.CULTURE, 14.5, "gezilecek yer", "turistik yer"),
    VIEWPOINT("Seyir yeri", "👁", PlaceGroup.CULTURE, 14.5, "seyir terasi", "manzara", "seyir yeri"),
    CINEMA("Sinema", "🎬", PlaceGroup.CULTURE, 15.5, "sinema"),
    THEATRE("Tiyatro", "🎭", PlaceGroup.CULTURE, 15.5, "tiyatro", "opera", "konser salonu"),
    CULTURE("Kültür merkezi", "🎭", PlaceGroup.CULTURE, 15.5, "kultur merkezi", "sanat merkezi"),
    PARK("Park", "🌳", PlaceGroup.NATURE, 14.5, "park", "bahce"),
    PLAYGROUND("Çocuk parkı", "🛝", PlaceGroup.NATURE, 17.0, "cocuk parki", "oyun alani"),
    BEACH("Plaj", "🏖", PlaceGroup.NATURE, 13.5, "plaj", "sahil", "kumsal"),
    PICNIC("Piknik yeri", "🧺", PlaceGroup.NATURE, 15.0, "piknik", "piknik alani", "mesire yeri"),
    PEAK("Dağ, tepe", "▲", PlaceGroup.NATURE, 12.0, "dag", "tepe", "zirve"),
    WATER("Göl, baraj", "", PlaceGroup.NATURE, 11.0, "gol", "baraj"),
    SPRING("Çeşme", "💧", PlaceGroup.NATURE, 17.0, "cesme", "icme suyu"),
    CAVE("Mağara, şelale", "◗", PlaceGroup.NATURE, 14.0, "magara", "selale"),
    SPORT("Spor tesisi", "🏋", PlaceGroup.SPORT, 16.0, "spor salonu", "spor tesisi", "hali saha", "yuzme havuzu", "fitness", "gym"),
    STADIUM("Stadyum", "⚽", PlaceGroup.SPORT, 14.0, "stadyum", "stat", "stadi"),
    TOWN_HALL("Belediye", "🏛", PlaceGroup.OFFICE, 14.5, "belediye"),
    GOVERNMENT("Resmî daire", "🏛", PlaceGroup.OFFICE, 15.5, "kaymakamlik", "valilik", "nufus mudurlugu", "vergi dairesi", "resmi daire"),
    COURT("Adliye", "⚖", PlaceGroup.OFFICE, 14.5, "adliye", "mahkeme", "adalet sarayi"),
    EMBASSY("Konsolosluk", "⚑", PlaceGroup.OFFICE, 15.5, "konsolosluk", "buyukelcilik", "elcilik"),
    OFFICE("İş yeri", "▪", PlaceGroup.OFFICE, 17.5, "ofis", "noter", "emlakci"),
    INDUSTRY("Sanayi, fabrika", "▪", PlaceGroup.OFFICE, 15.5, "fabrika", "organize sanayi"),
    AIRPORT("Havalimanı", "✈", PlaceGroup.TRANSPORT, 9.0, "havalimani", "havaalani", "hava limani"),
    BUS_TERMINAL("Otogar", "🚌", PlaceGroup.TRANSPORT, 13.0, "otogar", "terminal", "otobus terminali", "garaj"),
    TRAIN("Tren istasyonu", "🚆", PlaceGroup.TRANSPORT, 13.5, "tren istasyonu", "gar", "tren gari", "istasyon"),
    METRO("Metro", "M", PlaceGroup.TRANSPORT, 13.5, "metro", "metro istasyonu", "marmaray"),
    TRAM("Tramvay durağı", "T", PlaceGroup.TRANSPORT, 15.5, "tramvay", "tramvay duragi"),
    BUS_STOP("Otobüs durağı", "•", PlaceGroup.TRANSPORT, 16.8, "otobus duragi", "durak"),
    FERRY("İskele", "⛴", PlaceGroup.TRANSPORT, 13.5, "iskele", "vapur iskelesi", "feribot iskelesi", "vapur", "feribot"),
    TAXI("Taksi durağı", "🚕", PlaceGroup.TRANSPORT, 16.0, "taksi", "taksi duragi"),
    CABLE_CAR("Teleferik", "🚡", PlaceGroup.TRANSPORT, 14.0, "teleferik"),
    HARBOUR("Liman", "⚓", PlaceGroup.TRANSPORT, 13.0, "liman", "marina"),
    REST_AREA("Dinlenme tesisi", "🅿", PlaceGroup.CAR, 13.0, "dinlenme tesisi", "mola yeri"),
    TOILETS("Tuvalet", "🚻", PlaceGroup.OTHER, 16.5, "tuvalet", "wc", "lavabo"),
    CEMETERY("Mezarlık", "⚰", PlaceGroup.OTHER, 14.5, "mezarlik", "sehitlik"),
    TOWER("Kule, anıt", "▪", PlaceGroup.CULTURE, 15.0, "anit", "kule", "heykel"),
    RECYCLING("Geri dönüşüm", "♻", PlaceGroup.OTHER, 17.3, "geri donusum"),
    BRIDGE("Köprü, tünel", "", PlaceGroup.TRANSPORT, 13.0, "kopru", "tunel"),
    OTHER("Yer", "▪", PlaceGroup.OTHER, 17.0),
    ;

    val settlement: Boolean get() = group == PlaceGroup.TOWN

    companion object {
        /** "eczane", "benzinlikler", "en yakın hastaneler": the kind asked for, or null. */
        fun ofWords(normalized: String): PlaceKind? {
            val t = normalized.trim()
            val stems = listOf(t, t.removeSuffix("ler"), t.removeSuffix("lar"), t.removeSuffix("leri"), t.removeSuffix("lari"), t.removeSuffix("ye"), t.removeSuffix("ya"),
                t.removeSuffix("ne"), t.removeSuffix("na"), t.removeSuffix("e"), t.removeSuffix("a"), t.removeSuffix("yi"), t.removeSuffix("i")).distinct()
            return stems.firstNotNullOfOrNull { s -> entries.firstOrNull { s in it.words } }
        }
    }
}
