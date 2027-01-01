package io.github.ahmetdurmus1218.jarvis.deneme26;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Takes the 26B's file, measures how it runs on this phone, and lets the person talk to it. */
public final class MainActivity extends Activity {
    private static final String GIVEN = "rick-26b.gguf";
    private static final int[] COLOURS = {0xFF5BD08A, 0xFFFFC04D, 0xFFFF7B72};
    private static final int INK = 0xFFF1F3F5, DIM = 0xFFA9B1BB, CARD = 0xFF1B2027, HOT = 0xFFFF7A2F;
    private static final int PICK = 1, FIX = 2, GIVE = 3;
    private static final String TITLE = "Rick 26B Denemesi";
    /** Experts for a word, cores, fetch ahead: what the measurement chose, or a good guess before it. */
    private String setting = "ayar 6 4 1";
    private LinearLayout page;
    private ScrollView scroll;
    private Brain brain;
    private volatile boolean copying;
    private String report = "";
    private int screen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            scroll.setPadding(i.left, i.top, i.right, i.bottom);
            return insets;
        });
        page.setPadding(dp(20), dp(24), dp(20), dp(24));
        if (damaged().isEmpty()) part().delete();
        setting = getPreferences(MODE_PRIVATE).getString("ayar", setting);
        home(null);
    }

    @Override protected void onDestroy() {
        stopBrain();
        copying = false;
        super.onDestroy();
    }

    @SuppressWarnings("deprecation") // The newer way needs a library.
    @Override public void onBackPressed() {
        if (copying) return;
        if (screen == 0) super.onBackPressed();
        else home(null);
    }

    private File model() { return new File(getFilesDir(), Which.NAME); }

    private File part() { return new File(getFilesDir(), "iniyor.part"); }

    /** The damaged pieces of the copy that waits for its repair, as "3 7-9". */
    private String damaged() { return part().length() == Which.BYTES ? getPreferences(MODE_PRIVATE).getString("bozuk", "") : ""; }

    private void damaged(String ranges, int empty) { getPreferences(MODE_PRIVATE).edit().putString("bozuk", ranges).putInt("bos", empty).commit(); }

    private Pieces pieces() throws IOException {
        byte[] table = new byte[(int) ((Which.BYTES + Pieces.SIZE - 1) / Pieces.SIZE) * 8];
        // Not readAllBytes: Android has it only since 13.
        try (DataInputStream in = new DataInputStream(getAssets().open("pieces.bin"))) { in.readFully(table); }
        return new Pieces(table, Which.BYTES);
    }

    private void stopBrain() {
        if (brain != null) brain.close();
        brain = null;
    }

    private void fresh(int now, boolean awake) {
        screen = now;
        page.removeAllViews();
        if (awake) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void home(String problem) {
        stopBrain();
        fresh(0, false);
        page.addView(text(TITLE, 28, INK, true));
        if (problem != null) page.addView(text(problem, 16, COLOURS[2], false));
        if (model().length() == Which.BYTES) {
            page.addView(text("26B bu telefonda hazır.", 16, INK, false));
            LinearLayout card = card();
            card.addView(text("26B'yi Rick'e verin", 20, INK, true));
            card.addView(text("Yeniden indirmeye gerek yok. Sağlam dosya İndirilenler klasörüne kopyalanır; 15 GB boş yer gerekir.", 15, INK, false));
            card.addView(button("26B'yi Rick için kaydet", true, v -> give()));
            card.addView(text("Sonra Rick'te: Ayarlar → Modeller → \"Dosyadan yükle\" → " + GIVEN, 14, DIM, false));
            page.addView(card);
            page.addView(button("Hızını ölç (yaklaşık 5 dakika)", false, v -> measure()));
            page.addView(button("26B ile konuş", false, v -> chat()));
            page.addView(text("Ölçmeden önce öteki uygulamaları kapatın. En doğru sonucu telefon yeni açılmışken alırsınız.", 14, DIM, false));
            page.addView(button("26B dosyasını bu uygulamadan sil", false, v -> {
                if (!"Silinsin mi? Yeniden dokunun".contentEquals(((Button) v).getText())) ((Button) v).setText("Silinsin mi? Yeniden dokunun");
                else {
                    model().delete();
                    home(null);
                }
            }));
        } else if (!damaged().isEmpty()) {
            mend();
        } else {
            page.addView(text("Bilgisayarda kullandığımız 26B beyin bu telefonda çalışıyor mu, ne kadar hızlı? Burada görürüz.", 16, INK, false));
            LinearLayout card = card();
            card.addView(text("1. Dosyayı telefona alın", 20, INK, true));
            card.addView(text("Bilgisayarınızdaki Rick'te 26B varsa indirmeyin: telefonu kabloyla bağlayın ve şu dosyayı telefonun İndirilenler (Download) klasörüne kopyalayın:", 15, INK, false));
            TextView where = text("%LOCALAPPDATA%\\Jarvis\\models\\" + Which.NAME, 13, COLOURS[1], false);
            where.setTypeface(Typeface.MONOSPACE);
            where.setTextIsSelectable(true);
            card.addView(where);
            card.addView(text("Yoksa indirin. Büyük bir dosya, Wi-Fi kullanın.", 15, INK, false));
            card.addView(button("İndir (14,4 GB)", false, v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Which.URL)));
                } catch (ActivityNotFoundException e) {
                    ((Button) v).setText("Tarayıcı bulunamadı");
                }
            }));
            page.addView(card);
            card = card();
            card.addView(text("2. Dosyayı seçin", 20, INK, true));
            card.addView(button("Dosyayı seç", true, v -> pick(PICK)));
            card.addView(text("Uygulama dosyayı denetler ve kendine bir kopya çıkarır. Bunun için 15 GB boş yer gerekir.", 13, DIM, false));
            page.addView(card);
        }
        page.addView(text("İnternet izni yoktur. Rick'e ve dosyalarınıza dokunmaz. Uygulamayı kaldırınca kopyası da silinir.", 14, DIM, false));
    }

    /** The copy is damaged in places: names them, and takes the file that mends them. */
    private void mend() {
        long size = 0;
        int all = 0, bad = 0, empty = getPreferences(MODE_PRIVATE).getInt("bos", 0);
        try {
            Pieces p = pieces();
            p.bad.addAll(Pieces.parse(damaged()));
            size = p.badBytes();
            all = p.count();
            bad = p.bad.size();
        } catch (IOException e) {
            page.addView(text("Parça listesi okunamadı: " + e.getMessage(), 16, COLOURS[2], false));
        }
        Locale tr = Locale.forLanguageTag("tr");
        String much = size >= 1_000_000_000L ? String.format(tr, "%.1f GB", size / 1e9) : String.format(tr, "%.0f MB", Math.max(1, size / 1e6));
        page.addView(text("Dosyayı baştan indirmeyin", 22, COLOURS[1], true));
        page.addView(text("Dosyanın " + all + " parçasından " + bad + " tanesi bozuk (" + much + "). Gerisi sağlam ve bu uygulamada duruyor.", 16, INK, false));
        if (empty * 2 > bad) page.addView(text("Bozuk parçaların çoğu boş: tarayıcı indirmeyi bitirmemiş olabilir. İndirme sürüyorsa bitmesini bekleyip dosyayı yeniden seçin.", 15, INK, false));
        LinearLayout card = card();
        card.addView(text("1. Onarma kodunu gönderin", 20, INK, true));
        String code = "Rick 26B onarma kodu: " + damaged() + " (boş: " + empty + ", toplam: " + all + ")";
        card.addView(button("Onarma kodunu kopyala", true, v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(TITLE, code));
            ((Button) v).setText("Kopyalandı, sohbete yapıştırın");
        }));
        card.addView(text(code.length() > 300 ? code.substring(0, 300) + "…" : code, 12, DIM, false));
        page.addView(card);
        card = card();
        card.addView(text("2. Onarma dosyasını seçin", 20, INK, true));
        card.addView(text("Size yalnız bozuk parçaların olduğu küçük bir dosya verilecek. İndirince burada seçin.", 15, INK, false));
        card.addView(button("Onarma dosyasını seç", true, v -> pick(FIX)));
        page.addView(card);
        page.addView(button("26B dosyasını yeniden seç", false, v -> pick(PICK)));
    }

    private void give() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, GIVEN)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"));
        try {
            startActivityForResult(i, GIVE);
        } catch (ActivityNotFoundException e) {
            home("Bu telefonda dosya seçici açılamadı.");
        }
    }

    /** Copies the whole, checked file to where the user said. Returns null, or what went wrong; a half copy is not left behind. */
    private String copyOut(Uri to, TextView step) {
        String problem = null;
        try (ParcelFileDescriptor d = getContentResolver().openFileDescriptor(to, "w")) {
            if (d == null) return "Dosya yazılamadı.";
            try (FileChannel in = new FileInputStream(model()).getChannel(); FileOutputStream file = new FileOutputStream(d.getFileDescriptor()); FileChannel out = file.getChannel()) {
                Pieces p = pieces();
                // Read, checked and written in one go: what Rick gets is the right file.
                String sum = p.copy(in, out, percent(step, "Rick için kaydediliyor… %"));
                if (sum == null) problem = "Yarıda kaldı.";
                else if (!sum.equals(Which.SHA256)) problem = "Dosya kaydedilirken bozuldu. Yeniden deneyin.";
                else file.getFD().sync();
            }
        } catch (IOException | SecurityException | NoSuchAlgorithmException e) {
            problem = "Dosya kaydedilemedi, yer yetmemiş olabilir (15 GB gerekir): " + e.getMessage();
        }
        if (problem != null) {
            try {
                DocumentsContract.deleteDocument(getContentResolver(), to);
            } catch (IOException | RuntimeException ignored) {
                // The user can delete it.
            }
        }
        return problem;
    }

    private void given() {
        fresh(4, false);
        page.addView(text("Kaydedildi", 28, COLOURS[0], true));
        page.addView(text("Şimdi Rick'i açın:", 18, INK, false));
        page.addView(text("1. Ayarlar → Modeller → \"Dosyadan yükle\"\n2. İndirilenler'den " + GIVEN + " dosyasını seçin, bitmesini bekleyin\n3. Ayarlar → Beyin → \"Gemma 4 26B-A4B\" düğmesini açın", 17, INK, false));
        page.addView(text("Rick \"Kurulu\" deyince İndirilenler'deki dosyayı ve bu uygulamayı silebilirsiniz.", 15, DIM, false));
        page.addView(button("Başa dön", false, v -> home(null)));
    }

    private void pick(int what) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"));
        try {
            startActivityForResult(i, what);
        } catch (ActivityNotFoundException e) {
            home("Bu telefonda dosya seçici açılamadı.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK && request != FIX && request != GIVE || result != RESULT_OK || data == null || data.getData() == null || copying) return;
        Uri from = data.getData();
        copying = true;
        fresh(1, true);
        page.addView(text(TITLE, 28, INK, true));
        TextView step = text(request == FIX ? "Dosya onarılıyor…" : request == GIVE ? "Rick için kaydediliyor…" : "Dosya denetleniyor ve kopyalanıyor…", 18, INK, false);
        page.addView(step);
        page.addView(text("Bir dakika kadar sürer. Ekranı açık tutun.", 15, DIM, false));
        new Thread(() -> {
            String problem = request == FIX ? fix(from, step) : request == GIVE ? copyOut(from, step) : take(from, step);
            copying = false;
            if (problem != null && damaged().isEmpty()) part().delete();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (request == GIVE && problem == null) given();
                else home(problem);
            });
        }).start();
    }

    /** Copies the chosen file next to the app and checks it. Returns null, or what is wrong with it. */
    private String take(Uri from, TextView step) {
        try (ParcelFileDescriptor d = getContentResolver().openFileDescriptor(from, "r")) {
            if (d == null) return "Dosya açılamadı. Yeniden seçin.";
            if (d.getStatSize() >= 0 && d.getStatSize() != Which.BYTES)
                return d.getStatSize() < Which.BYTES ? "Dosya eksik ya da başka bir dosya. İndirme ya da kopyalama bitince " + Which.NAME + " dosyasını seçin." : "Bu, beklenen dosya değil. " + Which.NAME + " dosyasını seçin.";
            damaged("", 0);
            part().delete();
            if (getFilesDir().getUsableSpace() < Which.BYTES + 500_000_000L) return String.format(Locale.forLanguageTag("tr"), "Telefonda yer yetmiyor: %.1f GB boş, 15 GB gerekiyor.", getFilesDir().getUsableSpace() / 1e9);
            Pieces p = pieces();
            String sum;
            try (FileChannel in = new FileInputStream(d.getFileDescriptor()).getChannel(); FileOutputStream file = new FileOutputStream(part()); FileChannel out = file.getChannel()) {
                sum = p.copy(in, out, percent(step, "Dosya denetleniyor ve kopyalanıyor… %"));
                if (sum == null) return "Yarıda kaldı.";
                file.getFD().sync();
            }
            if (sum.equals(Which.SHA256)) return part().renameTo(model()) ? null : "Dosya yerine konamadı.";
            damaged(Pieces.ranges(p.bad), p.empty);
            return "Dosyanın bir kısmı bozuk gelmiş.";
        } catch (IOException | SecurityException | NoSuchAlgorithmException e) {
            return "Dosya okunamadı: " + e.getMessage();
        }
    }

    private Pieces.Percent percent(TextView step, String words) {
        int[] shown = {-1};
        return p -> {
            if (p != shown[0]) {
                shown[0] = p;
                runOnUiThread(() -> step.setText(words + p));
            }
            return copying;
        };
    }

    /** Puts good pieces into the damaged copy. Returns null when the file is whole, or what is still wrong. */
    private String fix(Uri from, TextView step) {
        try (ParcelFileDescriptor d = getContentResolver().openFileDescriptor(from, "r")) {
            if (d == null) return "Dosya açılamadı. Yeniden seçin.";
            Pieces p = pieces();
            p.bad.addAll(Pieces.parse(damaged()));
            int put;
            try (FileChannel in = new FileInputStream(d.getFileDescriptor()).getChannel(); RandomAccessFile file = new RandomAccessFile(part(), "rw")) {
                put = p.repair(in, file.getChannel());
                file.getFD().sync();
            }
            if (put < 0) return "Bu, onarma dosyası değil.";
            if (!p.bad.isEmpty()) {
                damaged(Pieces.ranges(p.bad), 0);
                return put == 0 ? "Bu dosyada gereken parçalar yok ya da onarma dosyası eksik inmiş." : put + " parça onarıldı, " + p.bad.size() + " parça kaldı.";
            }
            String sum;
            try (FileInputStream in = new FileInputStream(part())) { sum = p.sum(in.getChannel(), percent(step, "Onarıldı, son kez denetleniyor… %")); }
            if (sum == null) return "Yarıda kaldı.";
            damaged("", 0);
            if (!sum.equals(Which.SHA256)) return "Dosya onarılamadı. 26B dosyasını yeniden seçin.";
            return part().renameTo(model()) ? null : "Dosya yerine konamadı.";
        } catch (IOException | SecurityException | NoSuchAlgorithmException e) {
            return "Dosya okunamadı: " + e.getMessage();
        }
    }

    private boolean begin(Brain.Ear ear) {
        try {
            brain = new Brain(getApplicationInfo().nativeLibraryDir + "/libbrain26.so", model(), ear);
            return true;
        } catch (IOException e) {
            home("Beyin başlatılamadı: " + e.getMessage());
            return false;
        }
    }

    private String heat() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return String.format(Locale.ROOT, "%.1f derece, isi durumu %d", battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
            getSystemService(PowerManager.class).getCurrentThermalStatus());
    }

    private void measure() {
        fresh(2, true);
        page.addView(text(TITLE, 28, INK, true));
        TextView step = text("26B açılıyor…", 18, INK, false);
        page.addView(step);
        page.addView(text("Ekranı açık tutun ve uygulamadan çıkmayın. Telefonun ısınması doğaldır.", 15, DIM, false));
        TextView live = text("", 14, DIM, false);
        page.addView(live);
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        StringBuilder all = new StringBuilder(String.format(Locale.ROOT, "once: %.1f GB bos, toplam %.1f GB, pil %s\n", m.availMem / 1e9, m.totalMem / 1e9, heat()));
        boolean[] done = {false};
        begin(new Brain.Ear() {
            @Override public void line(String l) {
                runOnUiThread(() -> {
                    if (screen != 2) return;
                    all.append(l).append('\n');
                    String[] w = l.split("\\|");
                    if (l.startsWith("hazir|")) {
                        brain.say("olcum");
                    } else if (l.startsWith("adim|")) {
                        step.setText(w[1] + "/7 · " + w[2]);
                        all.append("pil ").append(heat()).append('\n');
                    } else if (l.startsWith("olcu|")) {
                        live.setText("Şu anki hız: " + w[3].replace('.', ',').replace("parca/sn", "parça/sn") + "\n\n" + Verdict.plain(w[w.length - 1]));
                    } else if (l.startsWith("bitti|")) {
                        done[0] = true;
                        // After a fault the program leaves, and its last words come a moment later: they belong in the report.
                        if (l.startsWith("bitti|OK")) finish(all, null);
                        else page.postDelayed(() -> { if (screen == 2) finish(all, null); }, 1500);
                    }
                });
            }

            @Override public void gone(String how) {
                runOnUiThread(() -> { if (screen == 2 && !done[0]) finish(all, how); });
            }
        });
    }

    private void finish(StringBuilder all, String ended) {
        stopBrain();
        all.append("sonda: pil ").append(heat()).append('\n');
        String out = all.toString();
        Verdict v = new Verdict(out, ended);
        if (out.contains("sonuc|hiz8|") && Verdict.number(out, "secim|cekirdek|") > 0) {
            setting = "ayar " + (Verdict.number(out, "sonuc|hiz6|") > 0 ? 6 : 8) + " " + (int) Verdict.number(out, "secim|cekirdek|") + " " + (int) Verdict.number(out, "secim|onden okuma|");
            getPreferences(MODE_PRIVATE).edit().putString("ayar", setting).apply();
        }
        String phone = Build.MANUFACTURER + " " + Build.MODEL + " · " + Build.SOC_MODEL;
        fresh(3, false);
        scroll.scrollTo(0, 0);
        page.addView(text(v.title, 28, COLOURS[v.state], true));
        page.addView(text(v.text, 16, INK, false));
        page.addView(text(phone, 14, DIM, false));
        LinearLayout card = card();
        row(card, "Hız", Verdict.speed(Verdict.number(out, "sonuc|hiz8|")));
        row(card, "Hızlı ayarda (6 uzman)", Verdict.speed(Verdict.number(out, "sonuc|hiz6|")));
        row(card, "Isındıktan sonra", Verdict.speed(Verdict.number(out, "sonuc|sonda6|")));
        double wait = Verdict.number(out, "sonuc|bekleme|");
        row(card, "Kısa soruda ilk kelime", wait > 0 ? Verdict.tr(wait) + " saniyede" : "ölçülemedi");
        int at = out.indexOf("sonuc|uzun|");
        row(card, "Bir sayfalık yazıyı okuması", at < 0 ? "ölçülemedi" : Verdict.tr(Double.parseDouble(out.substring(at, out.indexOf('\n', at)).split("\\|")[3])) + " saniye");
        row(card, "Pil sıcaklığı", heat().split(",")[0].replace('.', ','));
        page.addView(card);
        report = TITLE + " 1.2\n" + v.title + "\n" + phone + "\nAndroid " + Build.VERSION.RELEASE + " · " + Build.DISPLAY + (ended == null ? "" : "\n" + ended) + "\n" + out.trim();
        page.addView(button("Sonucu kopyala", true, b -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(TITLE, report));
            ((Button) b).setText("Kopyalandı, sohbete yapıştırın");
        }));
        page.addView(button("26B ile konuş", false, b -> chat()));
        page.addView(button("Başa dön", false, b -> home(null)));
        TextView raw = text(report, 12, DIM, false);
        raw.setTypeface(Typeface.MONOSPACE);
        raw.setTextIsSelectable(true);
        page.addView(raw);
    }

    private void chat() {
        stopBrain();
        fresh(4, true);
        page.addView(text("26B ile konuş", 28, INK, true));
        TextView state = text("26B açılıyor…", 14, DIM, false);
        page.addView(state);
        LinearLayout talk = new LinearLayout(this);
        talk.setOrientation(LinearLayout.VERTICAL);
        page.addView(talk);
        CheckBox think = new CheckBox(this);
        think.setText("Düşünerek cevap ver (daha doğru, çok daha yavaş)");
        think.setTextColor(INK);
        think.setTextSize(15);
        page.addView(think);
        EditText box = new EditText(this);
        box.setHint("Sorunuzu yazın");
        box.setHintTextColor(DIM);
        box.setTextColor(INK);
        box.setTextSize(17);
        box.setMaxLines(6);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        page.addView(box);
        boolean[] busy = {true, false}; // An answer is being written; it was asked to think.
        TextView[] answer = {null};
        Button[] send = {null};
        send[0] = button("Gönder", true, v -> {
            if (brain == null) {
                chat();
                return;
            }
            if (busy[0]) {
                brain.say("dur");
                return;
            }
            String q = box.getText().toString().trim();
            if (q.isEmpty()) return;
            box.setText("");
            talk.addView(text(q, 16, COLOURS[1], false));
            answer[0] = text("", 17, INK, false);
            answer[0].setTextIsSelectable(true);
            talk.addView(answer[0]);
            if (think.isChecked() != busy[1]) brain.say("yeni " + (think.isChecked() ? 1 : 0));
            busy[1] = think.isChecked();
            busy[0] = true;
            send[0].setText("Durdur");
            state.setText("Soru okunuyor…");
            brain.say("sor " + (busy[1] ? 2000 : 700) + " " + Verdict.oneLine(q));
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
        page.addView(send[0]);
        page.addView(button("Başa dön", false, v -> home(null)));
        send[0].setEnabled(false);
        begin(new Brain.Ear() {
            @Override public void line(String l) {
                runOnUiThread(() -> {
                    if (screen != 4) return;
                    int cut = l.indexOf('|');
                    String what = cut < 0 ? l : l.substring(0, cut), rest = cut < 0 ? "" : l.substring(cut + 1);
                    switch (what) {
                        case "hazir" -> brain.say(setting);
                        case "ayarlandi" -> {
                            busy[0] = false;
                            send[0].setEnabled(true);
                            state.setText("Hazır. Sohbet kaydedilmez.");
                        }
                        case "dusunce" -> state.setText("Düşünüyor…");
                        case "parca" -> {
                            state.setText("Yazıyor…");
                            if (answer[0] != null) answer[0].append(Verdict.plain(rest));
                        }
                        case "not" -> state.setText("Sohbet uzadı, baştan başlandı.");
                        case "son" -> {
                            busy[0] = false;
                            send[0].setText("Gönder");
                            String[] w = rest.split("\\|");
                            state.setText(w[0].equals("tamam") ? "Hız: " + Verdict.speed(Double.parseDouble(w[2])) + ". İlk kelime " + w[4].replace('.', ',') + " saniyede geldi. Pil " + heat().split(",")[0].replace('.', ',') + "."
                                : w[0].equals("uzun") ? "Yazı çok uzun." : "Cevap yarıda kaldı.");
                        }
                        case "bitti" -> state.setText(new Verdict(l, null).text);
                        default -> { }
                    }
                });
            }

            @Override public void gone(String how) {
                runOnUiThread(() -> {
                    if (screen != 4) return;
                    brain = null;
                    state.setText(how);
                    send[0].setEnabled(true);
                    send[0].setText("Yeniden aç");
                });
            }
        });
    }

    private void row(LinearLayout card, String title, String detail) {
        TextView t = text(title, 14, DIM, false);
        t.setPadding(0, 0, 0, 0);
        card.addView(t);
        card.addView(text(detail, 17, INK, true));
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, float size, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(16));
        l.setBackground(g);
        l.setPadding(dp(16), dp(12), dp(16), dp(4));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(12);
        l.setLayoutParams(p);
        return l;
    }

    private Button button(String s, boolean main, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(main ? 0xFF101318 : INK);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(main ? HOT : 0xFF2C343F);
        g.setCornerRadius(dp(14));
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), g, null));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(54));
        p.topMargin = dp(4);
        p.bottomMargin = dp(8);
        b.setLayoutParams(p);
        b.setOnClickListener(click);
        return b;
    }
}
