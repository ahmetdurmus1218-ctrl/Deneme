package io.github.ahmetdurmus1218.jarvis.cipkontrol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Turns the lines of the native check (`name|state|detail`) into plain Turkish. Knows nothing of Android. */
final class Verdict {
    static final int GOOD = 0, PART = 1, BAD = 2;

    static final class Row {
        final int state;
        final String title, text;

        Row(int state, String title, String text) {
            this.state = state;
            this.title = title;
            this.text = text;
        }
    }

    /** What the last steps mean, in the order in which they run. */
    private static final String[][] STEPS = {
        {"kutuphane", "Çip kütüphanesi açılıyor", "Çip kütüphanesi açılmıyor"},
        {"hesap", "Çip doğru hesaplıyor", "Çip hesabı yapamadı"},
        {"geri-yukleme", "Hazır dosya yükleniyor", "Hazır dosya yüklenemedi"},
        {"hiz", "Büyük hesap doğru", "Büyük hesap yapılamadı"},
        {"yer-degistirme", "35B'nin hızlı yolu açık", "35B'nin hızlı yolu kapalı"},
    };

    final int state;
    /** How many of the steps went well. */
    final int good;
    final String title, text;
    final List<Row> rows = new ArrayList<>();

    /** `ended`: null if the program came to its end, else what happened to it ("durdu" or "takıldı"). */
    Verdict(String output, String ended) {
        Map<String, String[]> got = read(output);
        String broken = null;
        int well = 0;
        for (String[] s : STEPS) {
            String[] l = got.get(s[0]);
            if (l == null) {
                if (broken == null) {
                    broken = s[0];
                    if (ended != null) rows.add(new Row(BAD, s[2], "Program burada " + ended + "."));
                }
                continue;
            }
            boolean ok = l[0].equals("OK");
            if (ok) well++;
            else if (broken == null) broken = s[0];
            rows.add(new Row(ok ? GOOD : s[0].equals("yer-degistirme") ? PART : BAD, ok ? s[1] : s[2], l[1]));
        }
        good = well;
        if (good == STEPS.length) {
            state = GOOD;
            title = "Çip motoru çalışıyor";
            text = "Bu telefon, 35B beynin çipte çalışması için gereken yolların hepsini açıyor.";
        } else if (good == STEPS.length - 1 && "yer-degistirme".equals(broken)) {
            state = PART;
            title = "Çip çalışıyor, hızlı yol kapalı";
            text = "Çip hesap yapıyor. 35B motorunun kullandığı özel yol ise bu telefonda işlemedi.";
        } else if ("kutuphane".equals(broken)) {
            state = BAD;
            title = "Çip motoru kullanılamıyor";
            text = "Bu telefon, çipin kütüphanesini uygulamalara açmıyor ya da çipi farklı.";
        } else {
            state = BAD;
            title = "Çip denemesi tamamlanmadı";
            text = "Çip açılıyor ama deneme bir adımda kaldı. Sonucu gönderin, nedenine bakayım.";
        }
    }

    static Map<String, String[]> read(String output) {
        Map<String, String[]> got = new LinkedHashMap<>();
        for (String l : output.split("\n")) {
            String[] p = l.split("\\|", 3);
            if (p.length == 3 && !p[0].isEmpty()) got.put(p[0], new String[] {p[1], p[2].trim()});
        }
        return got;
    }

    /** A measured value, or a dash. */
    static String value(String output, String name) {
        String[] l = read(output).get(name);
        return l == null ? "ölçülemedi" : l[0].equals("OK") ? l[1].replaceAll("(\\d)\\.(\\d)", "$1,$2") : "ölçülemedi: " + l[1];
    }
}
