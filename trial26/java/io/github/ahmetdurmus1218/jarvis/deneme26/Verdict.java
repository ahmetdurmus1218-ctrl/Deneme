package io.github.ahmetdurmus1218.jarvis.deneme26;

import java.util.Locale;

/** What the lines of the program mean, in plain words. No Android here, so that it can be tested on a PC. */
final class Verdict {
    static final int GOOD = 0, SO_SO = 1, BAD = 2;
    final int state;
    final String title;
    final String text;
    final boolean whole;

    /** `ended`: null while all is well, or how the program ended early. */
    Verdict(String out, String ended) {
        double eight = number(out, "sonuc|hiz8|"), six = number(out, "sonuc|hiz6|"), best = Math.max(eight, six);
        whole = out.contains("bitti|OK");
        if (out.contains("bitti|HATA|islemci")) {
            state = BAD;
            title = "Bu işlemci uygun değil";
            text = "26B için gereken hızlı hesap komutları bu telefonda yok.";
        } else if (out.contains("bitti|HATA|acilmadi")) {
            state = BAD;
            title = "26B açılamadı";
            text = "Dosya okundu ama beyin açılmadı. Sonucu sohbete yapıştırın.";
        } else if (best <= 0) {
            state = BAD;
            title = "Ölçüm tamamlanmadı";
            text = ended == null ? "Yeniden deneyin." : ended;
        } else {
            state = best >= 6 ? GOOD : best >= 3 ? SO_SO : BAD;
            title = state == GOOD ? "26B telefonunuzda iyi çalışıyor" : state == SO_SO ? "26B çalışıyor, biraz yavaş" : "26B çalışıyor ama çok yavaş";
            text = "Saniyede yaklaşık " + tr(best) + " kelime parçası yazıyor. " + (state == GOOD ? "Okuma hızına yakın." : state == SO_SO ? "Yazarken beklersiniz." : "Günlük kullanım için uygun değil.")
                + (whole ? "" : " Ölçüm sonuna kadar gidemedi.");
        }
    }

    /** The number after `key` at the start of a line, or 0. */
    static double number(String out, String key) {
        for (String l : out.split("\n"))
            if (l.startsWith(key)) {
                String v = l.substring(key.length());
                int cut = v.indexOf('|');
                try {
                    return Double.parseDouble(cut < 0 ? v : v.substring(0, cut));
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        return 0;
    }

    static String tr(double v) { return String.format(Locale.forLanguageTag("tr"), "%.1f", v); }

    static String speed(double v) { return v <= 0 ? "ölçülemedi" : "saniyede " + tr(v) + " kelime parçası"; }

    /** How a program that left by itself ended. 137 is Android (or its memory guard) closing it. */
    static String ended(int code) {
        return code == 137 || code == 9 ? "Telefon, belleği yetmediği için beyni kapattı. Öteki uygulamaları kapatıp yeniden deneyin." : "Beyin durdu (" + code + ").";
    }

    static String plain(String s) {
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char d = s.charAt(++i);
                o.append(d == 'n' ? '\n' : d);
            } else o.append(c);
        }
        return o.toString();
    }

    static String oneLine(String s) { return s.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n"); }
}
