package io.github.ahmetdurmus1218.jarvis.core.health

/**
 * Common blood tests Rick recognises in a lab report (D101). For each: the names a Turkish report
 * uses, the units it is usually given in, a general adult range used only when the report itself
 * gives none (and then shown as "genel aralık"), the levels where a value is a medical emergency
 * (only when the unit is known to match), and a short plain-language note.
 *
 * The notes are general information written to be careful: "olabilir", never a diagnosis, never a
 * dose. The report's own range always wins over the general one, because labs and methods differ.
 */
object LabCatalog {

    class Test(
        val key: String,
        val name: String,
        /** Folded (see [LabText.fold]) names and abbreviations, as they appear in reports. */
        val aliases: List<String>,
        /** Folded units this entry's numbers are in ("g/dl", "10^3/ul"…). */
        val units: List<String>,
        val low: Double?,
        val high: Double?,
        val criticalLow: Double? = null,
        val criticalHigh: Double? = null,
        /** Any value above the range is urgent (troponin). */
        val urgentIfHigh: Boolean = false,
        val what: String,
        val ifLow: String? = null,
        val ifHigh: String? = null,
    )

    val tests: List<Test> = listOf(
        Test(
            "hgb", "Hemoglobin", listOf("hemoglobin", "hgb", "hb"), listOf("g/dl"), 12.0, 17.5, criticalLow = 7.0, criticalHigh = 20.0,
            what = "Hemoglobin kanda oksijeni taşıyan proteindir.",
            ifLow = "Düşükse kansızlık (anemi) olabilir; demir ya da B12 eksikliği, kan kaybı gibi nedenleri doktorunuz araştırır.",
            ifHigh = "Yüksekse sıvı kaybı, sigara ya da kemik iliğiyle ilgili nedenler olabilir.",
        ),
        Test(
            "hct", "Hematokrit", listOf("hematokrit", "hct", "htc"), listOf("%"), 36.0, 50.0, criticalLow = 20.0, criticalHigh = 60.0,
            what = "Hematokrit, kanın ne kadarının alyuvarlardan oluştuğunu gösterir.",
            ifLow = "Düşükse kansızlıkla birlikte görülebilir.",
            ifHigh = "Yüksekse sıvı kaybı ya da alyuvar fazlalığı olabilir.",
        ),
        Test(
            "rbc", "Alyuvar (eritrosit)", listOf("eritrosit", "alyuvar", "rbc", "kirmizi kan hucresi"), listOf("10^6/ul", "10^12/l", "m/ul"), 4.2, 5.9,
            what = "Alyuvarlar oksijeni taşıyan kan hücreleridir.",
            ifLow = "Düşükse kansızlık olabilir.",
            ifHigh = "Yüksekse sıvı kaybı ya da başka nedenler olabilir.",
        ),
        Test(
            "wbc", "Akyuvar (lökosit)", listOf("lokosit", "akyuvar", "wbc", "beyaz kan hucresi", "beyaz kure"), listOf("10^3/ul", "10^9/l", "k/ul"), 4.0, 10.5,
            criticalLow = 2.0, criticalHigh = 30.0,
            what = "Akyuvarlar vücudu mikroplara karşı koruyan bağışıklık hücreleridir.",
            ifLow = "Düşükse bağışıklık zayıflamış olabilir; bazı ilaçlar ve enfeksiyonlar düşürebilir.",
            ifHigh = "Yüksekse enfeksiyon, iltihap ya da stres olabilir.",
        ),
        Test(
            "plt", "Trombosit", listOf("trombosit", "plt", "pltc", "kan pulcugu"), listOf("10^3/ul", "10^9/l", "k/ul"), 150.0, 400.0,
            criticalLow = 20.0, criticalHigh = 1000.0,
            what = "Trombositler kanamayı durduran, pıhtı yapan hücrelerdir.",
            ifLow = "Düşükse kanama ve morarma eğilimi artabilir.",
            ifHigh = "Yüksekse iltihap, demir eksikliği ya da başka nedenler olabilir.",
        ),
        Test(
            "mcv", "MCV (alyuvar hacmi)", listOf("mcv", "ortalama eritrosit hacmi"), listOf("fl"), 80.0, 100.0,
            what = "MCV alyuvarların ortalama büyüklüğüdür.",
            ifLow = "Küçükse demir eksikliğinde sık görülür.",
            ifHigh = "Büyükse B12 ya da folat eksikliği, alkol gibi nedenler olabilir.",
        ),
        Test(
            "glu", "Açlık kan şekeri (glukoz)", listOf("aclik kan sekeri", "aclik glukozu", "aclik glukoz", "glukoz", "glikoz", "glucose", "aks", "kan sekeri"),
            listOf("mg/dl"), 70.0, 100.0, criticalLow = 50.0, criticalHigh = 400.0,
            what = "Kan şekeri, kandaki glukoz düzeyidir.",
            ifLow = "Düşükse titreme, terleme, baş dönmesi yapabilir; bilinç bulanıksa hemen yardım çağırın.",
            ifHigh = "Açlıkta 100-125 arası gizli şeker (prediyabet), tekrarlayan 126 ve üstü şeker hastalığı sınırıdır; doktorunuz değerlendirir.",
        ),
        Test(
            "a1c", "HbA1c (3 aylık şeker)", listOf("hemoglobin a1c", "hba1c", "hb a1c", "a1c", "glikozile hemoglobin", "glikolize hemoglobin"), listOf("%"), 4.0, 5.6,
            what = "HbA1c son 2-3 ayın ortalama kan şekerini gösterir.",
            ifHigh = "5,7-6,4 arası gizli şeker (prediyabet), 6,5 ve üstü şeker hastalığı sınırıdır; doktorunuz değerlendirir.",
        ),
        Test(
            "ure", "Üre", listOf("ure", "urea"), listOf("mg/dl"), 17.0, 43.0,
            what = "Üre, proteinlerin yıkımından oluşan ve böbreklerle atılan bir maddedir.",
            ifLow = "Düşükse az protein almak ya da karaciğerle ilgili nedenler olabilir.",
            ifHigh = "Yüksekse sıvı kaybı, çok protein ya da böbrek işlevi etkili olabilir.",
        ),
        Test(
            "bun", "BUN", listOf("bun", "kan ure azotu"), listOf("mg/dl"), 7.0, 20.0,
            what = "BUN, kandaki üre azotudur ve böbrek işlevini gösterir.",
            ifHigh = "Yüksekse sıvı kaybı ya da böbrek işlevi etkili olabilir.",
        ),
        Test(
            "crea", "Kreatinin", listOf("kreatinin", "creatinine", "krea", "cre"), listOf("mg/dl"), 0.6, 1.2,
            what = "Kreatinin kaslardan gelen ve böbreklerle atılan bir maddedir; böbrek işlevini gösterir.",
            ifLow = "Düşükse genellikle kas kütlesinin az olmasıyla ilgilidir.",
            ifHigh = "Yüksekse böbreklerin süzme işi azalmış olabilir; sıvı kaybı ve bazı ilaçlar da etkiler.",
        ),
        Test(
            "egfr", "eGFR (böbrek süzme hızı)", listOf("egfr", "gfr", "glomeruler filtrasyon hizi"), listOf("ml/dk/1.73m2", "ml/min/1.73m2", "ml/dk", "ml/min"), 90.0, null,
            what = "eGFR böbreklerin kanı ne kadar iyi süzdüğünü tahmin eder.",
            ifLow = "Düşükse böbrek işlevi azalmış olabilir; 60'ın altında aylarca sürmesi önemlidir, doktorunuz izler.",
        ),
        Test(
            "alt", "ALT (karaciğer)", listOf("alt", "sgpt", "alanin aminotransferaz"), listOf("u/l", "iu/l"), 0.0, 41.0,
            what = "ALT karaciğer hücrelerinde bulunan bir enzimdir.",
            ifHigh = "Yüksekse karaciğer zorlanıyor olabilir: yağlanma, ilaçlar, alkol ya da hepatit gibi nedenler.",
        ),
        Test(
            "ast", "AST (karaciğer)", listOf("ast", "sgot", "aspartat aminotransferaz"), listOf("u/l", "iu/l"), 0.0, 40.0,
            what = "AST karaciğer ve kaslarda bulunan bir enzimdir.",
            ifHigh = "Yüksekse karaciğer ya da kaslarda zorlanma olabilir; ağır egzersiz de yükseltebilir.",
        ),
        Test(
            "ggt", "GGT", listOf("ggt", "gama glutamil transferaz", "gamma gt"), listOf("u/l", "iu/l"), 0.0, 60.0,
            what = "GGT karaciğer ve safra yollarıyla ilgili bir enzimdir.",
            ifHigh = "Yüksekse alkol, bazı ilaçlar, karaciğer yağlanması ya da safra yolu sorunları olabilir.",
        ),
        Test(
            "alp", "ALP", listOf("alp", "alkalen fosfataz"), listOf("u/l", "iu/l"), 40.0, 130.0,
            what = "ALP karaciğer, safra yolları ve kemiklerde bulunan bir enzimdir.",
            ifHigh = "Yüksekse safra yolu ya da kemikle ilgili nedenler olabilir; büyüme çağındaki çocuklarda normalde yüksektir.",
        ),
        Test(
            "tbil", "Total bilirubin", listOf("total bilirubin", "t bilirubin", "bilirubin total", "tbil", "bilirubin"), listOf("mg/dl"), 0.1, 1.2,
            what = "Bilirubin, eski alyuvarların yıkımından oluşan sarı bir maddedir.",
            ifHigh = "Yüksekse sarılık yapabilir; karaciğer, safra yolu ya da kan yıkımı nedenleri olabilir.",
        ),
        Test(
            "dbil", "Direkt bilirubin", listOf("direkt bilirubin", "direk bilirubin", "d bilirubin", "dbil", "konjuge bilirubin"), listOf("mg/dl"), 0.0, 0.3,
            what = "Direkt bilirubin karaciğerde işlenmiş bilirubindir.",
            ifHigh = "Yüksekse karaciğer ya da safra yolu kaynaklı bir neden olabilir.",
        ),
        Test(
            "ibil", "İndirekt bilirubin", listOf("indirekt bilirubin", "indirek bilirubin", "i bilirubin"), listOf("mg/dl"), 0.1, 1.0,
            what = "İndirekt bilirubin karaciğerde henüz işlenmemiş bilirubindir.",
            ifHigh = "Yüksekse alyuvar yıkımı ya da zararsız bir yatkınlık (Gilbert) gibi nedenler olabilir.",
        ),
        Test(
            "chol", "Total kolesterol", listOf("total kolesterol", "kolesterol total", "kolesterol", "cholesterol"), listOf("mg/dl"), null, 200.0,
            what = "Kolesterol kandaki yağlardan biridir.",
            ifHigh = "Yüksekse kalp-damar riskini artırır; beslenme, hareket ve gerekirse doktorun önerdiği tedaviyle düşürülür.",
        ),
        Test(
            "ldl", "LDL (kötü kolesterol)", listOf("ldl kolesterol", "ldl", "ldl c"), listOf("mg/dl"), null, 130.0,
            what = "LDL damar duvarında birikebilen \"kötü\" kolesteroldür.",
            ifHigh = "Yüksekse damar sertliği riskini artırır; hedef değeriniz kalp riskinize göre doktorunuzca belirlenir.",
        ),
        Test(
            "hdl", "HDL (iyi kolesterol)", listOf("hdl kolesterol", "hdl", "hdl c"), listOf("mg/dl"), 40.0, null,
            what = "HDL fazla kolesterolü damarlardan uzaklaştıran \"iyi\" kolesteroldür.",
            ifLow = "Düşükse kalp-damar riski artar; düzenli hareket ve sigarayı bırakmak yükseltir.",
        ),
        Test(
            "tg", "Trigliserid", listOf("trigliserid", "trigliserit", "triglyceride", "tg"), listOf("mg/dl"), null, 150.0,
            what = "Trigliserid kandaki bir yağ türüdür; yemek, şeker ve alkolden etkilenir.",
            ifHigh = "Yüksekse kalp-damar riskini artırır; çok yüksek değerler pankreası da etkileyebilir, doktorunuza danışın.",
        ),
        Test(
            "tsh", "TSH (tiroid)", listOf("tsh", "tiroid stimulan hormon"), listOf("miu/l", "uiu/ml", "mu/l"), 0.27, 4.2,
            what = "TSH, beyindeki hipofizin tiroid bezini çalıştıran hormonudur.",
            ifLow = "Düşükse tiroid fazla çalışıyor (hipertiroidi) olabilir.",
            ifHigh = "Yüksekse tiroid az çalışıyor (hipotiroidi) olabilir.",
        ),
        Test(
            "ft4", "Serbest T4", listOf("serbest t4", "st4", "ft4", "free t4"), listOf("ng/dl"), 0.93, 1.7,
            what = "Serbest T4 tiroidin ürettiği ana hormondur.",
            ifLow = "Düşükse tiroid az çalışıyor olabilir.",
            ifHigh = "Yüksekse tiroid fazla çalışıyor olabilir.",
        ),
        Test(
            "ft3", "Serbest T3", listOf("serbest t3", "st3", "ft3", "free t3"), listOf("pg/ml"), 2.0, 4.4,
            what = "Serbest T3 tiroid hormonunun etkin biçimidir.",
            ifLow = "Düşükse tiroid az çalışıyor olabilir.",
            ifHigh = "Yüksekse tiroid fazla çalışıyor olabilir.",
        ),
        Test(
            "ferr", "Ferritin (demir deposu)", listOf("ferritin"), listOf("ng/ml", "ug/l"), 15.0, 200.0,
            what = "Ferritin vücudun demir deposunu gösterir.",
            ifLow = "Düşükse demir eksikliği olabilir.",
            ifHigh = "Yüksekse iltihap, karaciğer sorunu ya da demir birikimi olabilir.",
        ),
        Test(
            "fe", "Demir", listOf("serum demiri", "demir", "fe", "iron"), listOf("ug/dl"), 60.0, 170.0,
            what = "Serum demiri kandaki demir miktarıdır; gün içinde ve yemekle değişir.",
            ifLow = "Düşükse demir eksikliği olabilir; ferritinle birlikte değerlendirilir.",
            ifHigh = "Yüksekse yakın zamanda demir almak ya da demir birikimi olabilir.",
        ),
        Test(
            "tibc", "Demir bağlama kapasitesi", listOf("total demir baglama kapasitesi", "demir baglama kapasitesi", "tdbk", "tibc"), listOf("ug/dl"), 250.0, 450.0,
            what = "Demir bağlama kapasitesi kandaki demir taşıyıcılarının ne kadar boş yer olduğunu gösterir.",
            ifHigh = "Yüksekse demir eksikliğinde görülebilir.",
            ifLow = "Düşükse iltihap ya da demir fazlalığında görülebilir.",
        ),
        Test(
            "uibc", "Serbest demir bağlama kapasitesi", listOf("serbest demir baglama kapasitesi", "doymamis demir baglama kapasitesi", "sdbk", "uibc"), listOf("ug/dl"), 150.0, 375.0,
            what = "Serbest demir bağlama kapasitesi, demir taşıyıcılarındaki boş yerdir.",
            ifHigh = "Yüksekse demir eksikliğinde görülebilir.",
        ),
        Test(
            "b12", "B12 vitamini", listOf("vitamin b12", "b12 vitamini", "b12", "kobalamin"), listOf("pg/ml", "pmol/l"), 200.0, 900.0,
            what = "B12 sinirler ve kan yapımı için gerekli bir vitamindir.",
            ifLow = "Düşükse yorgunluk, uyuşma, unutkanlık yapabilir; kaynağı ve takviye ihtiyacını doktorunuz belirler.",
            ifHigh = "Yüksekse çoğunlukla takviyeyle ilgilidir.",
        ),
        Test(
            "fol", "Folat (folik asit)", listOf("folat", "folik asit", "folate"), listOf("ng/ml"), 3.0, 17.0,
            what = "Folat kan yapımı ve hücre yenilenmesi için gerekli bir vitamindir.",
            ifLow = "Düşükse kansızlık yapabilir; gebelikte ayrıca önemlidir.",
        ),
        Test(
            "vitd", "D vitamini", listOf("25 oh vitamin d", "25 hidroksi vitamin d", "25 oh d", "vitamin d", "d vitamini", "25(oh)d"), listOf("ng/ml"), 30.0, 100.0,
            what = "D vitamini kemik sağlığı ve kaslar için gereklidir; çoğu güneşle deride yapılır.",
            ifLow = "Düşükse (20'nin altı eksiklik, 20-30 yetersizlik sayılır) güneş ve doktorun önerdiği takviye kullanılır.",
            ifHigh = "Çok yüksekse fazla takviye zararlı olabilir; doktorunuza danışın.",
        ),
        Test(
            "na", "Sodyum", listOf("sodyum", "sodium", "na"), listOf("mmol/l", "meq/l"), 136.0, 145.0, criticalLow = 120.0, criticalHigh = 160.0,
            what = "Sodyum vücudun su dengesini düzenleyen bir tuzdur.",
            ifLow = "Düşükse halsizlik, bulantı, bilinç bulanıklığı yapabilir.",
            ifHigh = "Yüksekse çoğunlukla sıvı kaybıyla ilgilidir.",
        ),
        Test(
            "k", "Potasyum", listOf("potasyum", "potassium", "k"), listOf("mmol/l", "meq/l"), 3.5, 5.1, criticalLow = 2.8, criticalHigh = 6.2,
            what = "Potasyum kalp ritmi ve kaslar için önemli bir mineraldir.",
            ifLow = "Düşükse kas güçsüzlüğü ve ritim bozukluğu yapabilir; bazı idrar söktürücüler düşürür.",
            ifHigh = "Yüksekse kalp ritmini etkileyebilir; böbrek işlevi ve bazı ilaçlar etkilidir.",
        ),
        Test(
            "ca", "Kalsiyum", listOf("kalsiyum", "calcium", "ca"), listOf("mg/dl"), 8.6, 10.2, criticalLow = 6.5, criticalHigh = 13.0,
            what = "Kalsiyum kemikler, kaslar ve sinirler için gerekli bir mineraldir.",
            ifLow = "Düşükse kas kasılması ve karıncalanma yapabilir.",
            ifHigh = "Yüksekse halsizlik, kabızlık, böbrek taşı yapabilir; nedeni araştırılır.",
        ),
        Test(
            "mg", "Magnezyum", listOf("magnezyum", "magnesium", "mg"), listOf("mg/dl"), 1.6, 2.6,
            what = "Magnezyum kaslar ve sinirler için gerekli bir mineraldir.",
            ifLow = "Düşükse kas krampları ve ritim sorunları yapabilir.",
            ifHigh = "Yüksekse çoğunlukla böbrek işlevi ya da takviyeyle ilgilidir.",
        ),
        Test(
            "crp", "CRP (iltihap)", listOf("crp", "c reaktif protein", "c-reaktif protein"), listOf("mg/l"), 0.0, 5.0,
            what = "CRP vücutta iltihap ya da enfeksiyon olduğunda yükselen bir proteindir.",
            ifHigh = "Yüksekse vücutta bir iltihap ya da enfeksiyon olabilir; nedeni araştırılır.",
        ),
        Test(
            "esr", "Sedimantasyon", listOf("sedimantasyon", "sedim", "esr", "eritrosit sedimantasyon hizi"), listOf("mm/saat", "mm/h", "mm/sa"), 0.0, 20.0,
            what = "Sedimantasyon iltihabı dolaylı gösteren bir testtir; yaşla da artar.",
            ifHigh = "Yüksekse iltihap, enfeksiyon ya da başka nedenler olabilir.",
        ),
        Test(
            "ua", "Ürik asit", listOf("urik asit", "uric acid"), listOf("mg/dl"), 3.5, 7.2,
            what = "Ürik asit bazı besinlerin (pürin) yıkımından oluşur.",
            ifHigh = "Yüksekse gut (damla) hastalığı ve böbrek taşı riskini artırır.",
        ),
        Test(
            "inr", "INR (pıhtılaşma)", listOf("inr", "pt inr"), emptyList(), 0.8, 1.2, criticalHigh = 5.0,
            what = "INR kanın ne kadar sürede pıhtılaştığını gösterir.",
            ifHigh = "Kan sulandırıcı (varfarin) kullanıyorsanız hedef aralığınız farklıdır (çoğunlukla 2-3); doktorunuzun söylediğine bakın.",
        ),
        Test(
            "trop", "Troponin (kalp kası)", listOf("troponin i", "troponin t", "hs troponin", "troponin"), listOf("ng/l", "ng/ml", "pg/ml"), null, null,
            urgentIfHigh = true,
            what = "Troponin kalp kası hasar gördüğünde kana geçen bir proteindir.",
            ifHigh = "Yüksekse kalp kası hasarı işareti olabilir. Göğüs ağrısı, nefes darlığı ya da terleme varsa hemen 112'yi arayın.",
        ),
        Test(
            "psa", "PSA (prostat)", listOf("total psa", "psa"), listOf("ng/ml"), 0.0, 4.0,
            what = "PSA prostat bezinin ürettiği bir proteindir.",
            ifHigh = "Yüksekse prostat büyümesi, iltihabı ya da başka nedenler olabilir; ürolog değerlendirir.",
        ),
        Test(
            "ca125", "CA 125", listOf("ca 125", "ca125", "ca-125"), listOf("u/ml"), 0.0, 35.0,
            what = "CA 125 bazı hastalıkların izlenmesinde kullanılan bir belirteçtir.",
            ifHigh = "Yüksekliği tek başına kanser demek değildir; adet, gebelik ve iltihap da yükseltebilir. Doktorunuz değerlendirir.",
        ),
        Test(
            "ca199", "CA 19-9", listOf("ca 19-9", "ca 19 9", "ca19-9", "ca199"), listOf("u/ml"), 0.0, 37.0,
            what = "CA 19-9 bazı hastalıkların izlenmesinde kullanılan bir belirteçtir.",
            ifHigh = "Yüksekliği tek başına kanser demek değildir; safra yolu sorunları da yükseltebilir. Doktorunuz değerlendirir.",
        ),
        Test(
            "ca153", "CA 15-3", listOf("ca 15-3", "ca 15 3", "ca15-3", "ca153"), listOf("u/ml"), 0.0, 31.0,
            what = "CA 15-3 bazı hastalıkların izlenmesinde kullanılan bir belirteçtir.",
            ifHigh = "Yüksekliği tek başına kanser demek değildir; doktorunuz değerlendirir.",
        ),
        Test(
            "alb", "Albümin", listOf("albumin", "albumın"), listOf("g/dl"), 3.5, 5.2,
            what = "Albümin karaciğerin yaptığı ve kanda sıvıyı tutan bir proteindir.",
            ifLow = "Düşükse beslenme, karaciğer ya da böbrekle ilgili nedenler olabilir.",
        ),
        Test(
            "lip", "Lipaz", listOf("lipaz", "lipase"), listOf("u/l"), 13.0, 60.0,
            what = "Lipaz pankreasın yağ sindiren enzimidir.",
            ifHigh = "Belirgin yüksekse pankreas iltihabı olabilir; şiddetli karın ağrısı varsa acile başvurun.",
        ),
    )

    private val byAlias: List<Pair<String, Test>> =
        tests.flatMap { t -> t.aliases.map { LabText.fold(it) to t } }.sortedByDescending { it.first.length }

    /** The test whose name starts the folded [line] (longest name first), with where the name ends. */
    fun find(folded: String): Pair<Test, Int>? {
        for ((alias, test) in byAlias) {
            var from = 0
            while (true) {
                val at = folded.indexOf(alias, from)
                if (at < 0) break
                val before = folded.getOrNull(at - 1)
                val after = folded.getOrNull(at + alias.length)
                // A Turkish ending on a long name is fine ("hemoglobinim", "ferritinin", "demiri").
                val suffix = folded.substring(at + alias.length).takeWhile { it.isLetter() }
                val endsWell = after == null || !after.isLetterOrDigit() || (alias.length >= 5 && suffix.length <= 4)
                val clean = (before == null || !before.isLetterOrDigit()) && endsWell
                // The name comes before the result: a word that only appears after a number is a note.
                val firstNumber = LabText.firstNumberAt(folded)
                if (clean && (firstNumber < 0 || at < firstNumber || at <= 8)) return test to at + alias.length + (if (after != null && after.isLetter()) suffix.length else 0)
                from = at + 1
            }
        }
        return null
    }

    fun byKey(key: String): Test? = tests.firstOrNull { it.key == key }
}
