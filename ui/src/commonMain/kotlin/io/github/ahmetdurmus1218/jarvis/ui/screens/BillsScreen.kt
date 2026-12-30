package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.ahmetdurmus1218.jarvis.core.bills.Bill
import io.github.ahmetdurmus1218.jarvis.core.bills.BillBook
import io.github.ahmetdurmus1218.jarvis.core.bills.BillCommands
import io.github.ahmetdurmus1218.jarvis.core.bills.BillDraft
import io.github.ahmetdurmus1218.jarvis.core.bills.Days
import io.github.ahmetdurmus1218.jarvis.core.bills.Money
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.ui.LocalUndos
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How a bill's card looks: its two colours and its sign, by what it is for. */
private class BillLook(val from: Color, val to: Color, val sign: String)

private fun lookOf(name: String): BillLook {
    val n = Turkish.normalize(name)
    return when {
        "elektrik" in n -> BillLook(Color(0xFFB45309), Color(0xFF7C2D12), "⚡")
        "dogalgaz" in n || "gaz" in n || "isinma" in n -> BillLook(Color(0xFFB91C1C), Color(0xFF5B1030), "🔥")
        Regex("\\bsu\\b").containsMatchIn(n) -> BillLook(Color(0xFF0369A1), Color(0xFF0C3A6B), "💧")
        "internet" in n || "wifi" in n -> BillLook(Color(0xFF6D28D9), Color(0xFF36147A), "🌐")
        "telefon" in n || "cep" in n || "hat" in n -> BillLook(Color(0xFF047857), Color(0xFF064E3B), "📱")
        "kira" in n || "aidat" in n || "site" in n -> BillLook(Color(0xFF0F766E), Color(0xFF134E4A), "🏠")
        "kart" in n || "kredi" in n || "borc" in n || "taksit" in n -> BillLook(Color(0xFFBE185D), Color(0xFF641245), "💳")
        else -> BillLook(Color(0xFF475569), Color(0xFF1E293B), "🧾")
    }
}

/** What is typed for a bill, and why it cannot be kept yet (null: it can). */
private class BillForm(d: BillDraft?, private val now: Now) {
    var name by mutableStateOf(d?.name.orEmpty())
    var amount by mutableStateOf(d?.let { Money.plain(it.kurus) }.orEmpty())
    var due by mutableStateOf(d?.due?.let { Days.say(it, Days.of(now)) }.orEmpty())

    fun draft(): BillDraft? {
        val k = Money.parse(amount.removeSuffix("lira").removeSuffix("TL").trim()) ?: return null
        val day = if (due.isBlank()) null else BillCommands.dateOf(due, now) ?: return null
        return if (name.isBlank()) null else BillDraft(name.trim(), k, day)
    }

    fun problem(): String? = when {
        name.isBlank() -> "Faturanın adını yazın."
        Money.parse(amount.removeSuffix("lira").removeSuffix("TL").trim()) == null -> "Tutarı rakamla yazın: 640,50"
        due.isNotBlank() && BillCommands.dateOf(due, now) == null -> "Son günü şöyle yazın: 3 Ocak"
        else -> null
    }
}

@Composable
private fun BillFields(f: BillForm) {
    OutlinedTextField(f.name, { f.name = it }, singleLine = true, label = { Text("Fatura") }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            f.amount, { f.amount = it }, singleLine = true, label = { Text("Tutar (lira)") }, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedTextField(f.due, { f.due = it }, singleLine = true, label = { Text("Son gün") }, placeholder = { Text("3 Ocak", color = JarvisColors.TextDim) }, modifier = Modifier.weight(1f))
    }
}

/** Under "Elektrik, 640,50 lira, son gün 3 Ocak. Kaydedeyim mi?" (D165): what was understood, to keep or to correct. */
@Composable
fun BillOfferCard(draft: BillDraft, answer: Boolean?, onKeep: (BillDraft) -> Unit, onDrop: () -> Unit) {
    val now = remember { NowProvider.System.now() }
    val form = remember(draft) { BillForm(draft, now) }
    var edit by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (edit && answer == null) {
            Column(
                Modifier.fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(18.dp)).border(1.dp, JarvisColors.Cyan.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { BillFields(form); form.problem()?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) } }
        } else {
            CardFace(Bill(0, draft.name, draft.kurus, draft.due), Days.of(now), Modifier.fillMaxWidth().height(CARD_H))
        }
        when (answer) {
            true -> Text("✓ Faturalarım'a kaydedildi", color = JarvisColors.Green, fontSize = 12.sp)
            false -> Text("Kaydedilmedi", color = JarvisColors.TextDim, fontSize = 12.sp)
            null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val ready = if (edit) form.draft() else draft
                Button(enabled = ready != null, onClick = { ready?.let(onKeep) }) { Text("Kaydet") }
                if (!edit) OutlinedButton(onClick = { edit = true }) { Text("Düzelt") }
                TextButton(onClick = onDrop) { Text("Vazgeç", color = JarvisColors.TextDim) }
            }
        }
    }
}

private val CARD_H = 148.dp
/** How much of a card shows above the one in front of it. */
private val STRIP = 58.dp

@Composable
private fun CardFace(b: Bill, today: Long, modifier: Modifier = Modifier, sheen: Float = -1f) {
    val look = remember(b.name) { lookOf(b.name) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(look.from, look.to))).border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .drawWithContent {
                // Two faint rings and a passing light: a real card, not a flat box.
                drawCircle(Color.White.copy(alpha = 0.05f), size.height * 0.75f, Offset(size.width * 0.94f, size.height * 0.95f))
                drawCircle(Color.White.copy(alpha = 0.05f), size.height * 0.5f, Offset(size.width * 0.94f, size.height * 0.95f))
                drawContent()
                if (sheen in 0f..1f) {
                    val x = size.width * (sheen * 1.8f - 0.4f)
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.3f), Color.Transparent), Offset(x - 90f, 0f), Offset(x + 90f, size.height * 0.4f)))
                }
            }.padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(look.sign, fontSize = 20.sp)
            Text(b.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 10.dp))
            Text("${Money.plain(b.kurus)} ₺", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth().align(Alignment.BottomStart), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("SON GÜN", color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, letterSpacing = 1.5.sp)
                Text(b.due?.let { Days.say(it, today) } ?: "yazılmadı", color = Color.White, fontSize = 15.sp)
            }
            if (b.due != null && !b.paid) {
                val late = b.due!! - today
                Text(
                    Days.left(b.due!!, today), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(if (late <= 1) Color(0xFF8B0F1E) else Color.Black.copy(alpha = 0.34f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/**
 * Faturalarım (D165): a wallet with a card for every unpaid bill, the nearest last day on top. A tap lifts a card out;
 * "Ödedim" stamps it, the card slides into the wallet and the total counts down. Rick only writes down and reminds.
 */
@Composable
fun BillsPanel(book: BillBook, changed: Int = 0, onChange: () -> Unit = {}, startWithForm: Boolean = false, onClose: () -> Unit) {
    val now = remember(changed) { NowProvider.System.now() }
    val today = Days.of(now)
    val undos = LocalUndos.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val items = remember(tick, changed) { book.items() }
    val open = items.filter { !it.paid }
    val paid = items.filter { it.paid }
    var up by remember { mutableStateOf<Long?>(open.firstOrNull()?.id) }
    var stamped by remember { mutableStateOf<Long?>(null) }
    var form by remember { mutableStateOf(if (startWithForm) BillForm(null, now) else null) }
    var editing by remember { mutableStateOf<Long?>(null) }
    fun refresh() { tick++; onChange() }
    fun pay(b: Bill) {
        if (stamped != null) return
        stamped = b.id
        scope.launch {
            delay(if (JarvisUi.reduceMotion) 250 else 1_350)
            book.setPaid(b.id, true)
            stamped = null
            up = null
            refresh()
            undos?.offer("${b.name} ödendi") { book.setPaid(b.id, false); refresh() }
        }
    }
    // Closed while the stamp still falls: the bill is paid all the same.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { stamped?.let { book.setPaid(it, true); onChange() } } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(14.dp)
                .background(JarvisColors.Surface, RoundedCornerShape(24.dp)).border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(24.dp))
                .clickable(interactionSource = null, indication = null) {}
                .padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🧾 FATURALARIM", color = JarvisColors.Cyan, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("KAPAT", color = JarvisColors.TextDim, fontSize = 11.sp) }
            }
            Wallet(open, today, up, stamped, onTap = { id -> if (stamped == null) up = if (up == id) null else id }, total = open.sumOf { it.kurus })
            open.firstOrNull { it.id == up }?.let { b ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = stamped == null, onClick = { pay(b) }) { Text("✓ Ödedim") }
                    OutlinedButton(enabled = stamped == null, onClick = { editing = b.id; form = BillForm(BillDraft(b.name, b.kurus, b.due), now) }) { Text("Düzelt") }
                    TextButton(enabled = stamped == null, onClick = {
                        book.remove(b.id)?.let { gone -> undos?.offer("${gone.name} faturası silindi") { book.restore(gone); refresh() } }
                        up = null
                        refresh()
                    }) { Text("Sil", color = JarvisColors.TextDim) }
                }
            }
            val f = form
            if (f != null) {
                Column(
                    Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(18.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(if (editing == null) "Yeni fatura" else "Faturayı düzelt", color = JarvisColors.Text, fontWeight = FontWeight.SemiBold)
                    BillFields(f)
                    if (f.name.isNotBlank() || f.amount.isNotBlank()) f.problem()?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = f.draft() != null, onClick = {
                            f.draft()?.let { d -> editing?.let { book.change(it, d); up = it } ?: run { up = book.add(d).id } }
                            form = null; editing = null
                            refresh()
                        }) { Text("Kaydet") }
                        TextButton(onClick = { form = null; editing = null }) { Text("Vazgeç", color = JarvisColors.TextDim) }
                    }
                }
            } else {
                OutlinedButton(onClick = { form = BillForm(null, now) }) { Text("＋ Fatura ekle") }
            }
            if (paid.isNotEmpty()) {
                Text("ÖDENENLER", color = JarvisColors.TextDim, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 4.dp))
                paid.take(12).forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("✓", color = JarvisColors.Green, modifier = Modifier.width(22.dp))
                        Text(b.name, color = JarvisColors.TextDim, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("${Money.plain(b.kurus)} ₺", color = JarvisColors.TextDim, fontSize = 14.sp)
                        TextButton(onClick = {
                            book.remove(b.id)?.let { gone -> undos?.offer("${gone.name} faturası silindi") { book.restore(gone); refresh() } }
                            refresh()
                        }) { Text("sil", fontSize = 11.sp, color = JarvisColors.TextDim) }
                    }
                }
            }
            Text(
                "Rick yalnızca yazar ve son günden önce hatırlatır; ödeme yapmaz, bankaya bağlanmaz. Liste bu cihazda, şifreli. Sesle de olur: \"elektrik faturası 640 lira, son gün 3 Ocak\".",
                color = JarvisColors.TextDim, fontSize = 12.sp, lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun Wallet(open: List<Bill>, today: Long, up: Long?, stamped: Long?, onTap: (Long) -> Unit, total: Long) {
    val still = JarvisUi.reduceMotion
    // The wallet holds the six nearest; the others are a line of text.
    val shown = open.take(6)
    val upAt = shown.indexOfFirst { it.id == up }
    val lift = if (upAt >= 0) CARD_H - STRIP + 6.dp else 0.dp
    val pocketTop by animateDpAsState(STRIP * shown.size + lift + 4.dp, if (still) snap() else spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
    Box(Modifier.fillMaxWidth().height(pocketTop + 104.dp)) {
        // The back of the wallet.
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp).offset(y = (pocketTop - 40.dp).coerceAtLeast(0.dp)).height(140.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFF2B1B12), Color(0xFF150C08))), RoundedCornerShape(26.dp)),
        )
        shown.forEachIndexed { i, b ->
            key(b.id) {
                val place = STRIP * i + if (upAt in 0 until i) lift else 0.dp
                val y by animateDpAsState(place, if (still) snap() else spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow))
                val entrance = remember { Animatable(if (still) 1f else 0f) }
                LaunchedEffect(Unit) { if (!still) { delay(70L * i); entrance.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow)) } }
                val stamp = remember { Animatable(0f) }
                val slide = remember { Animatable(0f) }
                val sheen = remember { Animatable(-1f) }
                LaunchedEffect(stamped == b.id) {
                    if (stamped == b.id && still) stamp.snapTo(1f)
                    else if (stamped == b.id) {
                        stamp.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
                        delay(480)
                        slide.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                    } else { stamp.snapTo(0f); slide.snapTo(0f) }
                }
                LaunchedEffect(up == b.id) { if (up == b.id && !still) { sheen.snapTo(0f); sheen.animateTo(1f, tween(900)); sheen.snapTo(-1f) } }
                val tilt by animateFloatAsState(if (up == b.id) 0f else 7f, if (still) snap() else tween(420))
                Box(
                    Modifier.padding(horizontal = 14.dp).offset(y = y).fillMaxWidth().height(CARD_H)
                        .graphicsLayer {
                            val e = entrance.value
                            translationY = (1f - e) * size.height * 1.4f + slide.value * size.height * 1.9f
                            // Leaning back a little, like cards in a pocket; the lifted one stands up straight.
                            rotationX = if (still) 0f else -tilt
                            cameraDistance = 14f * density
                            alpha = 1f - slide.value * 0.25f
                        }
                        .semantics { role = Role.Button; contentDescription = "${b.name}, ${Money.say(b.kurus)}" + (b.due?.let { ", ${Days.left(it, today)}" } ?: "") }
                        .clickable(interactionSource = null, indication = null) { onTap(b.id) },
                ) {
                    CardFace(b, today, Modifier.fillMaxSize(), sheen.value)
                    if (stamp.value > 0f) {
                        val s = stamp.value
                        Text(
                            "ÖDENDİ ✓", color = Color(0xFF8CF5B0), fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
                            modifier = Modifier.align(Alignment.Center).graphicsLayer {
                                val k = 1f + (1f - s) * 2.4f
                                scaleX = k; scaleY = k; alpha = s; rotationZ = -11f
                            }.background(Color(0xCC05301A), RoundedCornerShape(10.dp)).border(3.dp, Color(0xFF8CF5B0), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        // The front of the wallet with the total, over the cards.
        val sum by animateFloatAsState(if (stamped != null) (total - (open.firstOrNull { it.id == stamped }?.kurus ?: 0L)).toFloat() / 100f else total / 100f, if (still) snap() else tween(1_100, delayMillis = if (stamped != null) 300 else 0))
        Box(Modifier.fillMaxWidth().offset(y = pocketTop).height(104.dp).zIndex(2f)) {
            Canvas(Modifier.fillMaxSize()) {
                val r = CornerRadius(26.dp.toPx())
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF6B4226), Color(0xFF3A2114))), cornerRadius = r)
                drawRoundRect(Color.White.copy(alpha = 0.10f), size = Size(size.width, 2.dp.toPx()), cornerRadius = CornerRadius(2f), topLeft = Offset(0f, 1.dp.toPx()))
                val m = 8.dp.toPx()
                drawRoundRect(
                    Color(0xFFD9A877).copy(alpha = 0.55f), Offset(m, m), Size(size.width - 2 * m, size.height - 2 * m), CornerRadius(20.dp.toPx()),
                    style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))),
                )
            }
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 26.dp)) {
                Text(if (open.isEmpty()) "BEKLEYEN FATURA YOK" else "TOPLAM · ${open.size} FATURA", color = Color(0xFFF1D9C0), fontSize = 11.sp, letterSpacing = 1.5.sp)
                // While it counts, whole lira run; the exact amount stands at the end.
                val exact = stamped == null && kotlin.math.abs(sum * 100 - total) < 1.5f + total / 1_000_000f
                Text((if (exact) Money.plain(total) else Money.plain((sum.toLong()) * 100)) + " ₺", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            if (open.size > shown.size) Text("+${open.size - shown.size} tane daha", color = Color(0xFFF1D9C0), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp))
        }
    }
    Spacer(Modifier.height(2.dp))
}
