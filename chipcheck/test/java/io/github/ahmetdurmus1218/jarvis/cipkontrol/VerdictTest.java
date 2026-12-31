package io.github.ahmetdurmus1218.jarvis.cipkontrol;

/** Plain main, no framework: `java -ea VerdictTest`. */
public final class VerdictTest {
    private static final String FOUR = "liste|OK|x\nkutuphane|OK|x\nsurum|OK|9.0.3\nhesap|OK|a\ngeri-yukleme|OK|b\nhiz|OK|c\n";

    private static void is(String output, String ended, int state, String title, int rows) { is(new Verdict(output, ended), output, state, title, rows); }

    private static void file(String output, String ended, int state, String title, int rows) { is(Verdict.file(output, ended), output, state, title, rows); }

    private static void is(Verdict v, String output, int state, String title, int rows) {
        if (v.state != state || !v.title.equals(title) || v.rows.size() != rows)
            throw new AssertionError(output + " -> " + v.state + " " + v.title + " " + v.rows.size());
    }

    public static void main(String[] a) {
        is(FOUR + "yer-degistirme|OK|d\nbitti|OK|cip\n", null, Verdict.GOOD, "Çip motoru çalışıyor", 5);
        is(FOUR + "yer-degistirme|YOK|d\nbitti|OK|cip\n", null, Verdict.PART, "Çip çalışıyor, hızlı yol kapalı", 5);
        is(FOUR + "yer-degistirme|HATA|d\nbitti|OK|cip\n", null, Verdict.PART, "Çip çalışıyor, hızlı yol kapalı", 5);
        is(FOUR, "durdu (139)", Verdict.PART, "Çip çalışıyor, hızlı yol kapalı", 5);
        is("kutuphane|YOK|x\nbitti|OK|cip\n", null, Verdict.BAD, "Çip motoru kullanılamıyor", 1);
        is("kutuphane|OK|x\nsurum|OK|1\nhesap|HATA|compute: 5\nbitti|OK|cip\n", null, Verdict.BAD, "Çip denemesi tamamlanmadı", 2);
        is("kutuphane|OK|x\nhesap|OK|x\ngeri-yukleme|OK|x\n", "takıldı", Verdict.BAD, "Çip denemesi tamamlanmadı", 4);
        is("", "başlamadı", Verdict.BAD, "Çip motoru kullanılamıyor", 1);
        String open = "kutuphane|OK|x\nyukleme|OK|x\n";
        file(open + "calisma|OK|x\ntekrar|OK|x\nbitti|OK|dosya\n", null, Verdict.GOOD, "35B dosyası çalışıyor", 4);
        file(open + "calisma|OK|x\ntekrar|HATA|x\nbitti|OK|dosya\n", null, Verdict.PART, "Dosya açıldı, çalışması eksik", 4);
        file(open + "calisma|HATA|compute: 5\nbitti|OK|dosya\n", null, Verdict.PART, "Dosya açıldı, çalışması eksik", 3);
        file(open, "takıldı", Verdict.PART, "Dosya açıldı, çalışması eksik", 3);
        file("kutuphane|OK|x\nyukleme|HATA|4\nbitti|OK|dosya\n", null, Verdict.BAD, "Telefon dosyayı kabul etmedi", 2);
        file("kutuphane|OK|x\n", "durdu (139)", Verdict.BAD, "Telefon dosyayı kabul etmedi", 2);
        file("kutuphane|YOK|x\nbitti|OK|dosya\n", null, Verdict.BAD, "Çip motoru kullanılamıyor", 1);
        if (!Verdict.value("hiz|OK|5.2 GB\n", "hiz").equals("5,2 GB") || !Verdict.value("", "hiz").equals("ölçülemedi")) throw new AssertionError();
        System.out.println("Verdict: all cases right.");
    }
}
