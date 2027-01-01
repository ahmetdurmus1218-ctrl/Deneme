package io.github.ahmetdurmus1218.jarvis.deneme26;

/** Plain main, no framework: `java -ea VerdictTest`. */
public final class VerdictTest {
    private static void is(String out, String ended, int state, String title, String has) {
        Verdict v = new Verdict(out, ended);
        if (v.state != state || !v.title.equals(title) || !v.text.contains(has)) throw new AssertionError(out + " -> " + v.state + " " + v.title + " " + v.text);
    }

    public static void main(String[] a) {
        is("sonuc|hiz8|5.81\nsonuc|hiz6|7.04\nbitti|OK\n", null, Verdict.GOOD, "26B telefonunuzda iyi çalışıyor", "7,0 kelime parçası");
        is("sonuc|hiz8|4.10\nsonuc|hiz6|4.90\nbitti|OK\n", null, Verdict.SO_SO, "26B çalışıyor, biraz yavaş", "4,9");
        is("sonuc|hiz8|1.20\nsonuc|hiz6|1.50\nbitti|OK\n", null, Verdict.BAD, "26B çalışıyor ama çok yavaş", "1,5");
        is("sonuc|hiz8|6.50\n", Verdict.ended(137), Verdict.GOOD, "26B telefonunuzda iyi çalışıyor", "sonuna kadar gidemedi");
        is("hazir|2.0|30\n", Verdict.ended(137), Verdict.BAD, "Ölçüm tamamlanmadı", "belleği yetmediği");
        is("bitti|HATA|islemci\n", null, Verdict.BAD, "Bu işlemci uygun değil", "hesap komutları");
        is("bitti|HATA|acilmadi\n", null, Verdict.BAD, "26B açılamadı", "sohbete");
        for (String s : new String[] {"a\nb", "C:\\n\\x", "\\", "ğüşiöç\n\n"})
            if (!Verdict.plain(Verdict.oneLine(s)).equals(s)) throw new AssertionError(s);
        if (Verdict.number("x|sonuc|hiz8|3\nsonuc|hiz8|4.5|a\n", "sonuc|hiz8|") != 4.5) throw new AssertionError();
        System.out.println("The words fit the numbers.");
    }
}
