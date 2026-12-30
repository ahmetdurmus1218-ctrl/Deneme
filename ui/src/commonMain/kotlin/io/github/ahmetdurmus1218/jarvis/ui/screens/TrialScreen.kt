package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.assistant.WorkStep
import io.github.ahmetdurmus1218.jarvis.core.bills.BillBook
import io.github.ahmetdurmus1218.jarvis.core.bills.BillDraft
import io.github.ahmetdurmus1218.jarvis.core.bills.Days
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Level
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleShelf
import io.github.ahmetdurmus1218.jarvis.core.puzzles.SavedPuzzle
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.core.scene.SkyTopic
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate
import io.github.ahmetdurmus1218.jarvis.core.vision.SignReader
import io.github.ahmetdurmus1218.jarvis.ui.LocalUndos
import io.github.ahmetdurmus1218.jarvis.ui.PhotoTranslation
import io.github.ahmetdurmus1218.jarvis.ui.fx.AnswerStage
import io.github.ahmetdurmus1218.jarvis.ui.fx.BornCard
import io.github.ahmetdurmus1218.jarvis.ui.fx.FillSphere
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.delay

/** One sample question of the trial app, with the answer written here: the trial app has no brain of its own. */
private class SampleAnswer(val chip: String, val question: String, val answer: String)

private val ANSWERS = listOf(
    SampleAnswer("Mars", "Mars'ın kaç uydusu var?", "Mars'ın iki uydusu var: Phobos ve Deimos."),
    SampleAnswer("Satürn", "Satürn'ün halkaları neden yapılmış?", "Satürn'ün halkaları çoğunlukla buz parçalarından, biraz da kaya ve tozdan oluşur."),
    SampleAnswer("Jüpiter", "Jüpiter ne kadar büyük?", "Jüpiter, Güneş Sistemi'nin en büyük gezegenidir."),
    SampleAnswer("Dünya", "Dünya'nın uydusu hangisi?", "Dünya'nın tek doğal uydusu Ay'dır."),
    SampleAnswer("Güneş", "Güneş'in yüzeyi ne kadar sıcak?", "Güneş'in yüzeyi yaklaşık 5.500 °C sıcaklıktadır."),
    SampleAnswer("Başka bir soru", "Su kaç derecede kaynar?", "Deniz seviyesinde su 100 °C'de kaynar."),
)

private class SampleLine(val text: String, val turkish: String, val x: Float, val y: Float, val w: Float, val h: Float)

/** Where the words stand in trial/menu.jpg. */
private val MENU = listOf(
    SampleLine("Speisekarte", "Yemek listesi", 0.1583f, 0.1522f, 0.3383f, 0.0867f),
    SampleLine("Gulaschsuppe mit Brot 6,50 €", "Ekmekli gulaş çorbası 6,50 €", 0.1583f, 0.3433f, 0.4575f, 0.0444f),
    SampleLine("Wiener Schnitzel mit Pommes 14,90 €", "Patates kızartmalı şinitzel 14,90 €", 0.1583f, 0.4656f, 0.5833f, 0.0411f),
    SampleLine("Apfelstrudel mit Sahne 5,20 €", "Kremalı elmalı turta 5,20 €", 0.1583f, 0.5878f, 0.4592f, 0.0444f),
    SampleLine("Enthält Nüsse und Milch", "Kuruyemiş ve süt içerir", 0.1583f, 0.7644f, 0.2992f, 0.0278f),
)

/** Nothing of the samples is kept, and nothing of the user's is touched. */
private class Nowhere : TextStore {
    private val files = HashMap<String, String>()
    override fun read(name: String): String? = files[name]
    override fun write(name: String, text: String) { files[name] = text }
}

private enum class Show(val title: String, val note: String, val button: String) {
    ANSWER("Cevap çekirdekten doğar", "Soru cam çekirdeğe girer; galaksi, gezegen ve cevap kartı doğar.", "Göster"),
    TOOLS("Araçlar cam çarkta", "Parmağınızla çevirin, öndekine dokununca açılır.", "Çarkı aç"),
    PHOTO("Yazı küplere dağılır", "Yabancı yazı küplere ayrılır, Türkçesi toplanır.", "Göster"),
    MAP("Yol çizilir, şehirde uçulur", "Gerçek Çanakkale haritası içinde. Yol çizildikten sonra \"3B uçuş\"a dokunun.", "Haritada göster"),
    BILLS("Faturalarım", "Örnek faturalarla cüzdan. Karta dokunup \"Ödendi\" deyin; \"Geri al\" ile döner.", "Cüzdanı aç"),
    PUZZLE("Bulmaca kutlaması", "Bir kare kaldı: onu siz doldurun.", "Bulmacayı aç"),
    SPHERE("İndirme küresi", "Model ya da harita inerken böyle dolar.", "Göster"),
    STEPS("Rick'in adımları", "Beklerken ne yaptığını görürsünüz; olmazsa \"Tekrar dene\".", "Göster"),
    UNDO("Geri al", "Sildiğiniz şey bir dokunuşla geri gelir.", "Göster"),
}

/** "Yenilikleri dene": everything new in the trial app, shown with samples and marked as samples. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrialScreen(
    decode: (String) -> ImageBitmap?, onTools: () -> Unit, onMap: () -> Unit,
    /** What the back key closes first: the open wallet or puzzle, or nothing. */
    onInner: ((() -> Unit)?) -> Unit = {},
    onClose: () -> Unit,
) {
    var open by remember { mutableStateOf<Show?>(null) }
    var round by remember { mutableStateOf(0) }
    var sample by remember { mutableStateOf(ANSWERS.first()) }
    val bills = remember { sampleBills() }
    var billsOpen by remember { mutableStateOf(false) }
    var puzzle by remember { mutableStateOf<PuzzleShelf?>(null) }
    val today = remember { NowProvider.System.now() }
    val inner = billsOpen || puzzle != null
    DisposableEffect(inner) { onInner(if (inner) ({ billsOpen = false; puzzle = null }) else null); onDispose { onInner(null) } }
    fun play(s: Show) { open = s; round++ }
    Box(Modifier.fillMaxSize().background(JarvisColors.Background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Yenilikleri dene", color = JarvisColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Rick'e geç", color = JarvisColors.CyanBright) }
            }
            Text(
                "Bu ayrı bir deneme uygulaması. Asıl Rick'inize, modellerine ve kayıtlarına dokunmaz. Beyin modeli içinde yok; buradaki cevaplar örnektir, hareketler gerçektir.",
                color = JarvisColors.TextDim, fontSize = 14.sp, lineHeight = 20.sp,
            )
            if (!moving) Text("Hareketi azalt açık: hareketler gösterilmez, sonuçlar hemen gelir.", color = JarvisColors.Amber, fontSize = 13.sp)
            Show.entries.forEach { s ->
                Column(
                    Modifier.fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(18.dp))
                        .border(1.dp, if (open == s) JarvisColors.Cyan.copy(alpha = 0.6f) else JarvisColors.GlassBorder, RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(s.title, color = JarvisColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.note, color = JarvisColors.TextDim, fontSize = 13.sp, lineHeight = 18.sp)
                    if (s == Show.ANSWER) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ANSWERS.forEach { a ->
                            val on = open == s && sample === a
                            Text(
                                a.chip, color = if (on) JarvisColors.Text else JarvisColors.TextDim, fontSize = 14.sp,
                                modifier = Modifier.background(if (on) JarvisColors.Cyan.copy(alpha = 0.22f) else JarvisColors.SurfaceHigh, RoundedCornerShape(20.dp))
                                    .clickable(onClickLabel = "Göster") { sample = a; play(s) }.padding(horizontal = 14.dp, vertical = 11.dp),
                            )
                        }
                    } else Button(onClick = {
                        when (s) {
                            Show.TOOLS -> onTools()
                            Show.MAP -> onMap()
                            Show.BILLS -> billsOpen = true
                            Show.PUZZLE -> puzzle = samplePuzzle()
                            else -> play(s)
                        }
                    }) { Text(if (open == s) "Yeniden göster" else s.button) }
                    if (open == s) key(round) { Play(s, sample, decode) }
                }
            }
            Text("Bitince alttaki \"Rick'e geç\" ile sohbeti, Yapılacaklar'ı ve diğer araçları da deneyebilirsiniz. Bu ekran ＋ düğmesinde \"Yenilikleri dene\" olarak durur.", color = JarvisColors.TextDim, fontSize = 13.sp, lineHeight = 18.sp)
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Rick'e geç") }
        }
        if (billsOpen) {
            var turn by remember { mutableStateOf(0) }
            BillsPanel(bills, turn, onChange = { turn++ }) { billsOpen = false }
        }
        puzzle?.let { PuzzlePanel(it, PuzzleKind.Ask(PuzzleKind.NONOGRAM, null)) { puzzle = null } }
    }
    LaunchedEffect(Unit) { if (bills.open().isEmpty()) fillBills(bills, Days.of(today)) }
}

@Composable
private fun Play(s: Show, sample: SampleAnswer, decode: (String) -> ImageBitmap?) = when (s) {
    Show.ANSWER -> {
        var answered by remember { mutableStateOf(!moving) }
        LaunchedEffect(Unit) { delay(5_200); answered = true }
        Column {
            if (moving) AnswerStage(sample.question, SkyTopic.of(sample.question), answered, ground = JarvisColors.Surface) { answered = true }
            if (answered) {
                BornCard { Text(sample.answer, color = JarvisColors.Text, fontSize = 17.sp, lineHeight = 25.sp) }
                AnswerActions({ sample.answer }, onShare = null)
                Text("Örnek cevap", color = JarvisColors.TextDim, fontSize = 12.sp)
            }
        }
    }
    Show.PHOTO -> {
        val photo = remember {
            PhotoTranslation(ByteArray(1), MENU.map { PhotoTranslate.Pair(SignReader.Block(it.text, it.x, it.y, it.w, it.h), it.turkish) })
        }
        TranslatedPhoto(photo, fresh = true) { decode("trial/menu.jpg") }
    }
    Show.SPHERE -> {
        var part by remember { mutableStateOf(0f) }
        LaunchedEffect(Unit) { while (part < 1f) { delay(60); part = (part + 0.012f).coerceAtMost(1f) } }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FillSphere(part, ready = part >= 1f) }
    }
    Show.STEPS -> {
        var at by remember { mutableStateOf(0) }
        var again by remember { mutableStateOf(0) }
        LaunchedEffect(again) { at = 0; while (at < 3) { delay(1_300); at++ } }
        val texts = listOf("Soruyu okudum", "Belgelerinize bakıyorum…", "Cevabı yazıyorum…")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StepLines(texts.mapIndexed { i, t ->
                WorkStep("$i", t, if (i < at && !(i == 2 && again == 0)) WorkStep.State.DONE else if (i == at) WorkStep.State.RUNNING else if (i < at) WorkStep.State.FAILED else WorkStep.State.WAITING)
            })
            if (at >= 3 && again == 0) {
                Text("Örnek: ilk denemede olmadı.", color = JarvisColors.TextDim, fontSize = 13.sp)
                OutlinedButton(onClick = { again++ }) { Text("Tekrar dene") }
            }
        }
    }
    Show.UNDO -> {
        val undos = LocalUndos.current
        val notes = remember { mutableStateListOf("Ekmek al", "Yarın dişçi 14.30", "Kitabı geri ver") }
        Column {
            notes.toList().forEachIndexed { i, n ->
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(n, color = JarvisColors.Text, modifier = Modifier.weight(1f))
                    TextButton(onClick = { notes.remove(n); undos?.offer("\"$n\" silindi") { if (n !in notes) notes.add(i.coerceAtMost(notes.size), n) } }) { Text("Sil", color = JarvisColors.Red) }
                }
            }
            if (notes.isEmpty()) Text("Hepsi silindi. Alttaki \"Geri al\" sonuncuyu getirir.", color = JarvisColors.TextDim, fontSize = 13.sp)
        }
    }
    else -> Unit
}

private fun sampleBills() = BillBook(Nowhere()) { NowProvider.System.now().epochMillis }

private fun fillBills(book: BillBook, today: Long) {
    book.add(BillDraft("Elektrik", 64_050, today + 1))
    book.add(BillDraft("Su", 21_000, today + 4))
    book.add(BillDraft("İnternet", 39_990, today + 9))
    book.add(BillDraft("Doğalgaz", 112_575, today + 15))
}

/** The cat with one black square still open. */
private fun samplePuzzle(): PuzzleShelf {
    val rows = listOf("##......##", "###....###", "##########", "##########", "##.####.##", "##########", "####..####", ".########.", "..######..", "...####...")
    val base = rows.joinToString("").map { if (it == '#') 1 else 0 }
    val left = 9 * 10 + 6
    return PuzzleShelf(Nowhere()).also { it.keep(PuzzleKind.NONOGRAM, SavedPuzzle(Level.EASY, base, cells = base.mapIndexed { i, b -> if (i == left) 0 else b }, name = "Kedi")) }
}
