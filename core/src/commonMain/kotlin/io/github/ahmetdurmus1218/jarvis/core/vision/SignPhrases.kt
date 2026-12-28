package io.github.ahmetdurmus1218.jarvis.core.vision

/**
 * What stands on signs all over the world, with its fixed Turkish (D152). A warning is not left to a small model, which
 * told people to "slide carefully" on a wet floor; these also work with no model installed.
 */
object SignPhrases {
    /** Turkish = the same sign in other languages, written as it is on signs. */
    private const val LIST = """
Sigara içilmez = No smoking | Rauchen verboten | Nicht rauchen | Défense de fumer | Interdit de fumer | Prohibido fumar | No fumar | Vietato fumare | Proibido fumar | Não fumar | Не курить | Курить запрещено | Απαγορεύεται το κάπνισμα | ممنوع التدخين | سیگار کشیدن ممنوع | 禁止吸烟 | 请勿吸烟 | 禁煙 | 금연
Acil çıkış = Emergency exit | Fire exit | Notausgang | Sortie de secours | Issue de secours | Salida de emergencia | Uscita di emergenza | Uscita di sicurezza | Saída de emergência | Аварийный выход | Запасный выход | Έξοδος κινδύνου | مخرج الطوارئ | مخرج طوارئ | خروج اضطراری | 紧急出口 | 安全出口 | 非常口 | 비상구
Dikkat, kaygan zemin = Caution wet floor | Wet floor | Slippery when wet | Vorsicht Rutschgefahr | Rutschgefahr | Sol glissant | Attention sol glissant | Suelo mojado | Piso mojado | Precaución suelo mojado | Pavimento bagnato | Attenzione pavimento bagnato | Piso molhado | Осторожно скользкий пол | Скользкий пол | Προσοχή ολισθηρό δάπεδο | ارضية زلقة | 小心地滑 | 小心路滑 | 地面湿滑 | 足元注意 滑りやすい | スリップ注意 | 미끄럼 주의
Dikkat = Attention | Caution | Achtung | Vorsicht | Attenzione | Atención | Precaución | Cuidado | Atenção | Внимание | Осторожно | Προσοχή | انتباه | تنبيه | 注意 | 小心 | 주의
Tehlike = Danger | Gefahr | Peligro | Pericolo | Perigo | Опасно | Опасность | Κίνδυνος | خطر | 危险 | 危険 | 위험
Ölüm tehlikesi = Danger of death | Lebensgefahr | Danger de mort | Peligro de muerte | Pericolo di morte | Perigo de morte | Опасно для жизни | Κίνδυνος θανάτου | خطر الموت
Dikkat, yüksek gerilim = Danger high voltage | High voltage | Hochspannung | Vorsicht Hochspannung | Haute tension | Alta tensión | Alta tensione | Alta tensão | Высокое напряжение | Υψηλή τάση | 高压危险 | 有电危险 | 高電圧注意 | 고압 위험
Girilmez = No entry | Do not enter | Kein Zutritt | Zutritt verboten | Entrée interdite | Défense d'entrer | Prohibido el paso | Prohibida la entrada | No pasar | Vietato entrare | Vietato l'ingresso | Entrada proibida | Proibida a entrada | Вход воспрещён | Входа нет | Вход запрещён | Απαγορεύεται η είσοδος | ممنوع الدخول | ورود ممنوع | 禁止入内 | 立入禁止 | 進入禁止 | 출입금지
Görevli olmayan giremez = Authorized personnel only | Staff only | Zutritt für Unbefugte verboten | Unbefugten ist der Zutritt verboten | Unbefugten Zutritt verboten | Réservé au personnel | Accès réservé au personnel | Interdit au public | Solo personal autorizado | Prohibido el paso a toda persona ajena a la obra | Vietato l'accesso ai non addetti ai lavori | Riservato al personale | Посторонним вход воспрещён | Посторонним вход запрещён | 非工作人员禁止入内 | 闲人免进 | 関係者以外立入禁止 | 관계자 외 출입금지
Park yasak = No parking | Parken verboten | Parkverbot | Défense de stationner | Stationnement interdit | Prohibido aparcar | Prohibido estacionar | No estacionar | Divieto di sosta | Sosta vietata | Proibido estacionar | Парковка запрещена | Απαγορεύεται η στάθμευση | ممنوع الوقوف | 禁止停车 | 请勿停车 | 駐車禁止 | 주차금지
Çıkış = Exit | Way out | Ausgang | Sortie | Salida | Uscita | Saída | Выход | Έξοδος | خروج | مخرج | 出口 | 출구 | 나가는 곳
Giriş = Entrance | Entry | Way in | Eingang | Entrée | Entrada | Entrata | Ingresso | Вход | Είσοδος | دخول | مدخل | 入口 | 입구 | 들어가는 곳
Açık = Open | Geöffnet | Ouvert | Abierto | Aperto | Aberto | Открыто | Ανοιχτό | مفتوح | 营业中 | 営業中 | 영업중
Kapalı = Closed | Geschlossen | Fermé | Cerrado | Chiuso | Fechado | Закрыто | Κλειστό | مغلق | بسته | 休息中 | 本日休業 | 準備中 | 휴무
Bugünlük kapandık = 本日の営業は終了しました | 今日营业结束
Bozuk, kullanılmıyor = Out of order | Out of service | Außer Betrieb | Defekt | Hors service | En panne | Fuera de servicio | Fuori servizio | Fora de serviço | Не работает | Εκτός λειτουργίας | خارج الخدمة | 故障中 | 暂停使用 | 고장
İtiniz = Push | Drücken | Poussez | Pousser | Empuje | Empujar | Spingere | Empurre | От себя | Ωθήσατε | ادفع | 推 | 押す | 미세요
Çekiniz = Pull | Ziehen | Tirez | Tirer | Tirare | Puxe | На себя | Έλξατε | اسحب | 拉 | 引く | 당기세요
Tuvalet = Toilet | Toilets | Restroom | Restrooms | WC | Toilette | Toiletten | Toilettes | Aseos | Baños | Bagno | Casa de banho | Banheiro | Туалет | Τουαλέτα | Τουαλέτες | دورة المياه | حمام | 洗手间 | 厕所 | 卫生间 | お手洗い | トイレ | 화장실
Kadınlar = Women | Ladies | Damen | Femmes | Dames | Mujeres | Señoras | Donne | Signore | Mulheres | Senhoras | Женский | Γυναικών | Γυναίκες | سيدات | نساء | 女 | 女士 | 女性 | 여자 | 여성
Erkekler = Men | Gentlemen | Herren | Hommes | Messieurs | Hombres | Caballeros | Uomini | Homens | Мужской | Ανδρών | Άνδρες | رجال | 男 | 男士 | 男性 | 남자 | 남성
Dokunmayınız = Do not touch | Please do not touch | Nicht berühren | Bitte nicht berühren | Ne pas toucher | Prière de ne pas toucher | No tocar | Non toccare | Não tocar | Não mexer | Не трогать | Руками не трогать | Μην αγγίζετε | ممنوع اللمس | 请勿触摸 | 请勿动手 | 触らないでください | 手を触れないでください | 만지지 마세요
Sergilenen eserlere dokunmayınız = Please do not touch the exhibits | 请勿触摸展品 | 展示物に触れないでください
Fotoğraf çekmek yasaktır = No photography | No photos | Fotografieren verboten | Photos interdites | Prohibido hacer fotos | Prohibido tomar fotos | Vietato fotografare | Proibido fotografar | Фотографировать запрещено | Απαγορεύεται η φωτογράφηση | ممنوع التصوير | 禁止拍照 | 请勿拍照 | 撮影禁止 | 촬영금지 | 사진 촬영 금지
İçilmez, içme suyu değildir = Not drinking water | Non potable water | Do not drink | Kein Trinkwasser | Eau non potable | Agua no potable | Acqua non potabile | Água não potável | Вода не питьевая | Μη πόσιμο νερό | غير صالح للشرب | 非饮用水 | 飲めません | 飲用不可
İçme suyu = Drinking water | Trinkwasser | Eau potable | Agua potable | Acqua potabile | Água potável | Питьевая вода | Πόσιμο νερό | مياه صالحة للشرب | مياه الشرب | 饮用水 | 飲料水
Denize girmek yasaktır = No swimming | Baden verboten | Baignade interdite | Prohibido bañarse | Divieto di balneazione | Купаться запрещено | Απαγορεύεται η κολύμβηση | ممنوع السباحة | 禁止游泳 | 遊泳禁止 | 수영금지
Dikkat, köpek var = Beware of the dog | Beware of dog | Vorsicht bissiger Hund | Warnung vor dem Hunde | Chien méchant | Attention au chien | Cuidado con el perro | Attenti al cane | Cuidado com o cão | Осторожно злая собака | Προσοχή σκύλος | احترس من الكلب | 小心有狗 | 内有恶犬 | 猛犬注意 | 개조심
Zehirli = Poison | Poisonous | Giftig | Poison mortel | Veneno | Veleno | Venenoso | Яд | Ядовито | Δηλητήριο | سم | 有毒 | 剧毒
Yanıcı madde = Flammable | Highly flammable | Inflammable | Leicht entzündlich | Feuergefährlich | Inflamable | Infiammabile | Inflamável | Огнеопасно | Εύφλεκτο | قابل للاشتعال | 易燃 | 火気厳禁 | 인화성
Çocukların ulaşamayacağı yerde saklayınız = Keep out of reach of children | Keep out of the reach of children | Für Kinder unzugänglich aufbewahren | Darf nicht in die Hände von Kindern gelangen | Tenir hors de portée des enfants | Mantener fuera del alcance de los niños | Tenere fuori dalla portata dei bambini | Manter fora do alcance das crianças | Хранить в недоступном для детей месте | Беречь от детей | Να φυλάσσεται μακριά από παιδιά | يحفظ بعيدا عن متناول الأطفال | 请放在儿童接触不到的地方
Çimlere basmayınız = Keep off the grass | Rasen nicht betreten | Betreten des Rasens verboten | Pelouse interdite | Ne pas marcher sur la pelouse | No pisar el césped | Prohibido pisar el césped | Non calpestare l'erba | Vietato calpestare le aiuole | Não pisar a relva | По газонам не ходить | 请勿践踏草坪 | 芝生に入らないでください | 잔디 보호
Kasa = Cash desk | Checkout | Kasse | Caisse | Caja | Cassa | Caixa | Касса | Ταμείο | الصندوق | 收银台 | 会計 | 계산대
Danışma = Information | Auskunft | Informations | Renseignements | Información | Informazioni | Informação | Информация | Πληροφορίες | الاستعلامات | استعلامات | 问讯处 | 咨询处 | 案内所 | 안내소
Asansör = Elevator | Lift | Aufzug | Fahrstuhl | Ascenseur | Ascensor | Ascensore | Elevador | Лифт | Ανελκυστήρας | مصعد | 电梯 | エレベーター | 엘리베이터
Eczane = Pharmacy | Chemist | Apotheke | Pharmacie | Farmacia | Farmácia | Аптека | Φαρμακείο | صيدلية | داروخانه | 药店 | 药房 | 薬局 | 약국
Hastane = Hospital | Krankenhaus | Hôpital | Ospedale | Больница | Νοσοκομείο | مستشفى | بیمارستان | 医院 | 病院 | 병원
Boş = Vacant | Libre | Libero | Livre | Свободно | 空
Dolu = Occupied | Besetzt | Occupé | Ocupado | Occupato | Занято | 有人 | 使用中
"""

    private const val ACCENTS = "àaáaâaãaäaåaçcèeéeêeëeìiíiîiïiñnòoóoôoõoöoùuúuûuüuýyё\u0435άαέεήηίιόούυώωϊιϋυςσأاإاآاىيیيکكةه"
    private val PLAIN = HashMap<Char, Char>().apply { for (i in ACCENTS.indices step 2) put(ACCENTS[i], ACCENTS[i + 1]) }

    internal val ENTRIES: List<kotlin.Pair<String, String>> = LIST.trim().lines().flatMap { line ->
        val (turkish, others) = line.split(" = ", limit = 2)
        others.split(" | ").map { key(it) to turkish }
    }

    /** By [key]; only a whole piece counts, so "open" inside a sentence is left to the model. */
    private val TABLE: Map<String, String> = ENTRIES.toMap()

    /** What the reader and the sign may write differently is taken out: capitals, accents, points, spaces between ideograms. */
    internal fun key(text: String): String {
        val plain = text.lowercase().replace("ß", "ss").replace("œ", "oe").replace("æ", "ae").map { PLAIN[it] ?: it }.joinToString("") { if (it.isLetterOrDigit()) "$it" else if (it in "\u064B\u064C\u064D\u064E\u064F\u0650\u0651\u0652") "" else " " }
        val far = plain.any { it.code > 0x2E00 }
        return if (far) plain.replace(" ", "") else plain.trim().replace(Regex(" +"), " ")
    }

    /** The Turkish of a whole sign, or null. */
    fun of(text: String): String? = if (text.length > 90) null else TABLE[key(text)]

    /** Known signs inside a longer piece, for the model: what is written to how it is said. */
    fun within(text: String): List<kotlin.Pair<String, String>> {
        val k = key(text)
        val far = k.any { it.code > 0x2E00 }
        return TABLE.entries.filter { (sign, _) -> if (far) sign.length >= 3 && sign in k else ' ' in sign && " $sign " in " $k " }
            .sortedByDescending { it.key.length }.take(3).map { it.key to it.value }
    }
}
