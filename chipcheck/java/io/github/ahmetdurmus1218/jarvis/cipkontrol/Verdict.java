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

    /** The steps of trying one finished file of the 35B. */
    private static final String[][] FILE = {
        {"kutuphane", "Çip kütüphanesi açılıyor", "Çip kütüphanesi açılmıyor"},
        {"yukleme", "Telefon dosyayı kabul etti", "Telefon dosyayı kabul etmedi"},
        {"calisma", "35B'nin ilk parçası çalışıyor", "35B'nin ilk parçası çalışmadı"},
        {"tekrar", "Sonuç tutarlı", "Sonuç tutarsız"},
    };

    final int state;
    /** How many of the steps went well. */
    final int good;
    final String title, text;
    final List<Row> rows = new ArrayList<>();

    /** The chip on its own. `ended`: null if the program came to its end, else what happened to it. */
    Verdict(String output, String ended) { this(STEPS, output, ended); }

    static Verdict file(String output, String ended) { return new Verdict(FILE, output, ended); }

    private Verdict(String[][] steps, String output, String ended) {
        Map<String, String[]> got = read(output);
        String broken = null;
        int well = 0;
        for (String[] s : steps) {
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
        String[] says;
        if ("kutuphane".equals(broken)) {
            state = BAD;
            says = new String[] {"Çip motoru kullanılamıyor", "Bu telefon, çipin kütüphanesini uygulamalara açmıyor ya da çipi farklı."};
        } else if (steps == FILE) {
            state = broken == null ? GOOD : broken.equals("yukleme") ? BAD : PART;
            says = state == GOOD
                ? new String[] {"35B dosyası çalışıyor", "Bu telefon, 35B'nin başka bir telefonda hazırlanmış dosyasını açtı ve çalıştırdı."}
                : state == BAD
                ? new String[] {"Telefon dosyayı kabul etmedi", "Çip çalışıyor ama 35B'nin hazır dosyası bu telefonda açılmadı. Sonucu gönderin, nedenine bakayım."}
                : new String[] {"Dosya açıldı, çalışması eksik", "Telefon dosyayı kabul etti ama bir adımda kaldı. Sonucu gönderin, nedenine bakayım."};
        } else if (broken == null) {
            state = GOOD;
            says = new String[] {"Çip motoru çalışıyor", "Bu telefon, 35B beynin çipte çalışması için gereken yolların hepsini açıyor."};
        } else if (good == steps.length - 1 && broken.equals("yer-degistirme")) {
            state = PART;
            says = new String[] {"Çip çalışıyor, hızlı yol kapalı", "Çip hesap yapıyor. 35B motorunun kullandığı özel yol ise bu telefonda işlemedi."};
        } else {
            state = BAD;
            says = new String[] {"Çip denemesi tamamlanmadı", "Çip açılıyor ama deneme bir adımda kaldı. Sonucu gönderin, nedenine bakayım."};
        }
        title = says[0];
        text = says[1];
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
