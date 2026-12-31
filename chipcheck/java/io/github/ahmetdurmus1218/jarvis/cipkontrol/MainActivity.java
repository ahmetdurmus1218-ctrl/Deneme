package io.github.ahmetdurmus1218.jarvis.cipkontrol;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One screen: start, wait about ten seconds, read, send. */
public final class MainActivity extends Activity {
    private static final int[] COLOURS = {0xFF5BD08A, 0xFFFFC04D, 0xFFFF7B72};
    private static final String[] MARKS = {"✓", "!", "✕"};
    private static final int INK = 0xFFF1F3F5, DIM = 0xFFA9B1BB, CARD = 0xFF1B2027, HOT = 0xFFFF7A2F;
    /** One small finished file of the 35B, at a fixed version. The browser fetches it; this app cannot reach the internet. */
    private static final String FILE = "https://huggingface.co/charlesnchr/Qwen4-35B-A3B-Dimensity-9500/resolve/05c5cc6e1e07e4e8d2000902cccee94bec566333/phone/0.net?download=true";
    private static final String FILE_SHA256 = "fb2fdd9f7de357f1f5febb92b1cff0dac85b07a9a60b92e256ed3717d02af485";
    private static final long FILE_BYTES = 18808094;
    private static final int PICK = 1;
    private LinearLayout page;
    private boolean working;
    private String report;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(24), dp(20), dp(24)); // Older systems keep the bars out by themselves.
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            page.setPadding(dp(20) + i.left, dp(24) + i.top, dp(20) + i.right, dp(24) + i.bottom);
            return insets;
        });
        welcome(null);
    }

    private void welcome(String problem) {
        page.removeAllViews();
        page.addView(text("Rick Çip Denemesi", 28, INK, true));
        page.addView(text("Telefonun yapay zekâ çipine küçük bir hesap yaptırır, belleği ve depoyu ölçer. Yaklaşık 10 saniye sürer.", 16, INK, false));
        page.addView(text("İnternet izni yoktur. Rick'e ve dosyalarınıza dokunmaz. Sonuç yalnız bu ekranda görünür.", 15, DIM, false));
        page.addView(button("Denemeyi başlat", true, v -> start()));
        fileCard(problem);
    }

    /** The second trial: does the phone take a file of the 35B? */
    private void fileCard(String problem) {
        LinearLayout card = card();
        card.addView(text("35B dosya denemesi", 20, INK, true));
        card.addView(text("35B beynin 19 MB'lık tek bir dosyası bu telefonda çalışıyor mu?", 15, INK, false));
        if (problem != null) card.addView(text(problem, 15, COLOURS[2], false));
        card.addView(button("1. Dosyayı indir (19 MB)", false, v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(FILE)));
            } catch (ActivityNotFoundException e) {
                ((Button) v).setText("Tarayıcı bulunamadı");
            }
        }));
        card.addView(button("2. İnen dosyayı seç", true, v -> pick()));
        card.addView(text("İndirmeyi tarayıcınız yapar. Dosya, İndirilenler klasöründe 0.net adıyla durur.", 13, DIM, false));
        page.addView(card);
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"));
        try {
            startActivityForResult(i, PICK);
        } catch (ActivityNotFoundException e) {
            welcome("Bu telefonda dosya seçici açılamadı.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null && data.getData() != null && !working) tryFile(data.getData());
    }

    private void tryFile(Uri from) {
        TextView step = busy("Dosya denetleniyor…");
        new Thread(() -> {
            File file = new File(getCacheDir(), "katman.net");
            String problem = fetch(from, file);
            if (problem != null) {
                file.delete();
                runOnUiThread(() -> {
                    idle();
                    welcome(problem);
                });
                return;
            }
            runOnUiThread(() -> step.setText("Dosya çipte çalıştırılıyor…"));
            String[] out = program("dosya", file.getPath(), 45);
            Verdict v = Verdict.file(out[0], out[1]);
            String way = "kütüphane 9";
            String other = "";
            if (v.state != Verdict.GOOD) {
                // The phone may have a newer library as well.
                String[] newer = program("dosya10", file.getPath(), 45);
                Verdict w = Verdict.file(newer[0], newer[1]);
                if (w.good > v.good) {
                    String[] swap = out;
                    out = newer;
                    newer = swap;
                    v = w;
                    way = "kütüphane 10";
                }
                other = "\nöteki kütüphane" + (newer[1] == null ? ":" : " (" + newer[1] + "):") + "\n" + newer[0].trim();
            }
            file.delete();
            Verdict verdict = v;
            String[] best = out;
            String with = way;
            String rest = other;
            runOnUiThread(() -> show(verdict, best, null, with, rest));
        }).start();
    }

    /** Copies the chosen file to where the check can read it. Returns null, or what is wrong with it. */
    private String fetch(Uri from, File to) {
        try (InputStream in = getContentResolver().openInputStream(from); OutputStream out = new FileOutputStream(to)) {
            if (in == null) return "Dosya açılamadı. Yeniden seçin.";
            MessageDigest sum = MessageDigest.getInstance("SHA-256");
            byte[] part = new byte[1 << 16];
            long all = 0;
            for (int n; (n = in.read(part)) > 0; ) {
                all += n;
                if (all > FILE_BYTES) return "Bu, beklenen dosya değil. 1. düğmeyle inen 0.net dosyasını seçin.";
                sum.update(part, 0, n);
                out.write(part, 0, n);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sum.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            if (hex.toString().equals(FILE_SHA256)) return null;
            return all == FILE_BYTES ? "Dosya bozuk. Silip yeniden indirin." : "Dosya eksik ya da başka bir dosya. İndirme bitince 0.net dosyasını seçin.";
        } catch (IOException | SecurityException | NoSuchAlgorithmException e) {
            return "Dosya okunamadı: " + e.getMessage();
        }
    }

    private TextView busy(String what) {
        working = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        page.removeAllViews();
        page.addView(text("Rick Çip Denemesi", 28, INK, true));
        TextView step = text(what, 18, INK, false);
        page.addView(step);
        page.addView(text("Lütfen ekranı açık tutun.", 15, DIM, false));
        return step;
    }

    private void idle() {
        working = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void start() {
        if (working) return;
        TextView step = busy("Çip deneniyor…");
        new Thread(() -> {
            // First as a program of its own, as the 35B's engine runs. Then, if something is missing, inside an Android process.
            String[] chip = program("cip", getCacheDir().getPath(), 30);
            String way = "ayrı program";
            String other = "";
            Verdict first = new Verdict(chip[0], chip[1]);
            if (first.state != Verdict.GOOD) {
                String[] inside = service(30);
                if (new Verdict(inside[0], inside[1]).good > first.good) {
                    String[] swap = chip;
                    chip = inside;
                    inside = swap;
                    way = "uygulama içi";
                }
                other = "\nöteki yol" + (inside[1] == null ? ":" : " (" + inside[1] + "):") + "\n" + inside[0].trim();
            }
            runOnUiThread(() -> step.setText("Bellek ve depo ölçülüyor…"));
            String[] rest = program("islemci", getCacheDir().getPath(), 30);
            String[] c = chip;
            String w = way;
            String o = other;
            runOnUiThread(() -> show(new Verdict(c[0], c[1]), c, rest, w, o));
        }).start();
    }

    /** Runs the check as a program of its own. Returns what it wrote, and null or how it ended early. */
    private String[] program(String what, String on, int seconds) {
        String folder = getApplicationInfo().nativeLibraryDir;
        try {
            ProcessBuilder b = new ProcessBuilder(folder + "/libcheck.so", what, on);
            b.environment().put("LD_LIBRARY_PATH", folder);
            Process p = b.redirectErrorStream(true).start();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] part = new byte[4096];
                    for (int n; (n = in.read(part)) > 0; ) synchronized (all) { all.write(part, 0, n); }
                } catch (IOException ignored) {
                    // The program was stopped below.
                }
            });
            reader.start();
            boolean over = p.waitFor(seconds, TimeUnit.SECONDS);
            if (!over) p.destroyForcibly();
            reader.join(2000);
            String out;
            synchronized (all) { out = new String(all.toByteArray(), StandardCharsets.UTF_8); }
            return new String[] {out, !over ? "takıldı" : out.contains("bitti|OK") ? null : "durdu (" + p.exitValue() + ")"};
        } catch (IOException | InterruptedException e) {
            return new String[] {"program|HATA|" + e.getMessage(), "başlamadı"};
        }
    }

    private String[] service(int seconds) {
        File file = new File(getCacheDir(), "cip.txt");
        file.delete();
        CountDownLatch gone = new CountDownLatch(1);
        ServiceConnection link = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) { }

            @Override public void onServiceDisconnected(ComponentName name) { gone.countDown(); }
        };
        if (!bindService(new Intent(this, ChipService.class).putExtra(ChipService.FILE, file.getPath()), link, Context.BIND_AUTO_CREATE))
            return new String[] {"", "başlamadı"};
        String out = "";
        String ended = "takıldı";
        try {
            for (int i = 0; i < seconds * 5; i++) {
                boolean dead = gone.await(200, TimeUnit.MILLISECONDS);
                out = file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
                if (out.contains("bitti|OK")) ended = null;
                else if (dead) ended = "durdu";
                if (ended == null || dead) break;
            }
        } catch (IOException | InterruptedException e) {
            ended = "durdu";
        }
        unbindService(link);
        file.delete();
        return new String[] {out, ended};
    }

    /** `rest`: the measurements of memory and storage, or null after the trial of a file. */
    private void show(Verdict v, String[] chip, String[] rest, String way, String other) {
        idle();
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        float heat = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        String memory = String.format(Locale.forLanguageTag("tr"), "%.1f GB boş, toplam %.1f GB", m.availMem / 1e9, m.totalMem / 1e9);
        String phone = Build.MANUFACTURER + " " + Build.MODEL + " · " + Build.SOC_MODEL;

        page.removeAllViews();
        page.addView(text(v.title, 28, COLOURS[v.state], true));
        page.addView(text(v.text, 16, INK, false));
        page.addView(text(phone, 14, DIM, false));
        LinearLayout card = card();
        for (Verdict.Row r : v.rows) row(card, MARKS[r.state], COLOURS[r.state], r.title, r.text);
        page.addView(card);
        card = card();
        row(card, "", DIM, "Bellek", memory);
        if (rest != null) {
            row(card, "", DIM, "Bellek hızı", Verdict.value(rest[0], "bellek-hizi"));
            row(card, "", DIM, "Depo hızı", Verdict.value(rest[0], "depo-hizi"));
        }
        page.addView(card);

        report = "Rick Çip Denemesi 1.2" + (rest == null ? " (35B dosyası)" : "") + "\n" + v.title + "\n" + phone + "\nAndroid " + Build.VERSION.RELEASE + " · " + Build.DISPLAY
            + "\nbellek: " + memory + String.format(Locale.ROOT, "\npil: %.1f derece", heat) + "\nyol: " + way
            + (chip[1] == null ? "" : "\nçip programı " + chip[1]) + (rest == null || rest[1] == null ? "" : "\nölçüm programı " + rest[1])
            + "\n" + chip[0].trim() + (rest == null ? "" : "\n" + rest[0].trim()) + other;
        page.addView(button("Sonucu kopyala", true, b -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Rick Çip Denemesi", report));
            ((Button) b).setText("Kopyalandı, sohbete yapıştırın");
        }));
        page.addView(button("Paylaş", false, b -> startActivity(Intent.createChooser(
            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))));
        page.addView(button("Başa dön", false, b -> welcome(null)));
        TextView all = text(report, 12, DIM, false);
        all.setTypeface(Typeface.MONOSPACE);
        all.setTextIsSelectable(true);
        page.addView(all);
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

    private void row(LinearLayout card, String mark, int colour, String title, String detail) {
        LinearLayout l = new LinearLayout(this);
        if (!mark.isEmpty()) {
            TextView m = text(mark, 17, colour, true);
            m.setMinWidth(dp(28));
            l.addView(m);
        }
        LinearLayout both = new LinearLayout(this);
        both.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(title, 16, INK, true);
        t.setPadding(0, 0, 0, 0);
        both.addView(t);
        both.addView(text(detail, 13, DIM, false));
        l.addView(both, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(l);
    }

    private Button button(String s, boolean main, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(main ? 0xFF101318 : INK);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(main ? HOT : CARD);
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
