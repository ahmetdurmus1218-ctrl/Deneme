package io.github.ahmetdurmus1218.jarvis.core.vision

/**
 * What is on the plate, for menus and labels (D152): the local model took a trout for a sea bass. These go to it as hints.
 * Only words that mean the same wherever they are written; "word*" also stands for longer words that start with it.
 */
object MenuWords {
    private const val LIST = """
domuz eti = pork | schwein | schweine* | porc | cerdo | maiale | porco | свинина | свиной* | свиная | χοιρινό | χοιρινή | لحم خنزير | 猪肉 | 豚肉 | 돼지고기
jambon (domuz eti) = ham | schinken* | jambon | jamón | prosciutto | presunto | ветчина | ζαμπόν | 火腿 | ハム
pastırma (domuz eti) = bacon | speck | beicon | pancetta | бекон | 培根 | ベーコン | 베이컨
sığır eti = beef | rindfleisch | rinder* | boeuf | manzo | говядина | μοσχαρίσιο | لحم بقري | 牛肉 | 소고기
dana eti = veal | kalbfleisch | kalbs* | veau | vitello | телятина
kuzu eti = lamb | lammfleisch | lamm* | agneau | cordero | agnello | cordeiro | баранина | ягнятина | αρνί | لحم غنم | 羊肉 | ラム肉 | 양고기
tavuk = chicken | huhn | hähnchen* | hühner* | poulet | pollo | frango | курица | куриный | κοτόπουλο | دجاج | 鸡肉 | 鶏肉 | 닭고기
ördek = duck | ente | entenbrust | canard | anatra | утка | πάπια | 鸭肉 | 오리고기
alabalık = trout | forelle* | truite | trucha | trota | truta | форель | πέστροφα | 鳟鱼 | 송어
levrek = sea bass | wolfsbarsch | loup de mer | lubina | branzino | spigola | robalo | сибас | λαβράκι | 鲈鱼 | 농어
morina = cod | kabeljau* | dorsch | cabillaud | bacalao | merluzzo | bacalhau | треска | μπακαλιάρος | 鳕鱼 | 대구
somon = salmon | lachs* | saumon | salmón | salmone | salmão | лосось | сёмга | σολομός | سلمون | 三文鱼 | サーモン | 연어
ton balığı = tuna | thunfisch* | thon | atún | tonno | atum | тунец | τόνος | تونة | 金枪鱼 | マグロ | 참치
karides = shrimp | shrimps | prawns | garnelen | garnele | crevettes | gambas | gamberi | gamberetti | camarão | camarones | креветки | γαρίδες | روبيان | جمبري | 虾 | 海老 | エビ | 새우
midye = mussels | muscheln | miesmuscheln | moules | mejillones | cozze | mexilhões | мидии | μύδια | 贻贝 | ムール貝 | 홍합
kalamar = squid | tintenfisch* | calamars | calamares | calamari | кальмар | кальмары | καλαμάρι | 鱿鱼 | イカ | 오징어
yer fıstığı = peanut | peanuts | erdnuss* | erdnüsse | cacahuètes | arachides | cacahuetes | cacahuates | arachidi | amendoim | арахис | φιστίκια αράπικα | فول سوداني | 花生 | 落花生 | ピーナッツ | 땅콩
fındık = hazelnut | hazelnuts | haselnuss* | haselnüsse | noisettes | avellanas | nocciole | avelãs | фундук | φουντούκια | بندق | 榛子 | ヘーゼルナッツ | 헤이즐넛
mantar = mushroom | mushrooms | pilze | pilz* | champignons | setas | funghi | cogumelos | грибы | μανιτάρια | فطر | 蘑菇 | きのこ | 버섯
hardal = mustard | senf* | moutarde | mostaza | senape | mostarda | горчица | μουστάρδα | خردل | 芥末酱 | 겨자
süt = milk | milch | lait | leche | latte | leite | молоко | γάλα | حليب | 牛奶 | 牛乳 | 우유
yumurta = egg | eggs | eier | oeufs | huevos | uova | ovos | яйца | αυγά | بيض | 鸡蛋 | 卵 | 계란
"""

    internal val ENTRIES: List<Pair<String, String>> = LIST.trim().lines().flatMap { line ->
        val (turkish, others) = line.split(" = ", limit = 2)
        others.split(" | ").map { w -> SignPhrases.key(w.removeSuffix("*")) + (if (w.endsWith('*')) "*" else "") to turkish }
    }

    /** The food named in [text], as it stands there, with its Turkish. */
    fun within(text: String): List<Pair<String, String>> {
        val k = SignPhrases.key(text)
        val words = k.split(' ')
        return ENTRIES.mapNotNull { (w, turkish) ->
            val found = when {
                w.any { it.code > 0x2E00 } -> w.takeIf { it in k }
                w.endsWith('*') -> words.firstOrNull { it.startsWith(w.dropLast(1)) }
                ' ' in w -> w.takeIf { " $w " in " $k " }
                else -> w.takeIf { it in words }
            }
            found?.let { it to turkish }
        }.distinct()
    }
}
