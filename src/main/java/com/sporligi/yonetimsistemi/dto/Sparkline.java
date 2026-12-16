package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sparkline'ın çizim modeli: noktaların SVG koordinatları ve etiketleri. SVG'nin kendisi Thymeleaf'te
 * (fragments/sparkline.html) üretilir; burada yalnızca geometri vardır, toplama/ortalama yoktur
 * (ortalamalar SQL'den gelir, bkz. FormOzeti).
 *
 * Eksenler:
 *   x: maçlar eşit aralıkla, tarih sırasıyla (soldan sağa). Tek maçta nokta ortadadır.
 *   y: puan ölçeği sabit 1–10 (oyuncular arasında karşılaştırılabilir olsun diye otomatik ölçek yok).
 * Transfer çizgisi, transfer gününden önceki son maç ile o gün veya sonraki ilk maçın tam ortasına çizilir;
 * transfer ilk maçtan önce ya da son maçtan sonra ise çizgi çizilmez (iki takımın maçları arasında değil).
 */
public record Sparkline(int genislik, int yukseklik, String cizgi, List<Nokta> noktalar,
                        List<Dikey> transferler, String ortalamaY) {

    private static final DateTimeFormatter TARIH = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Bir maç noktası; etiket SVG <title> olarak gösterilir (fare üzerine gelince). */
    public record Nokta(String x, String y, String etiket) {}

    /** Dikey kesikli çizgi (transfer). */
    public record Dikey(String x, String etiket) {}

    /** Oyuncunun bir takıma katıldığı gün (ilk takımı hariç). */
    public record Transfer(LocalDate tarih, String takim) {}

    /** Son noktanın koordinatı (vurgulu nokta için). */
    public Nokta son() {
        return noktalar.isEmpty() ? null : noktalar.get(noktalar.size() - 1);
    }

    /**
     * @param noktalar tarih sırasıyla puanlı maçlar (en az bir tane; boşsa null döner)
     * @param transferler katılış günleri (boş olabilir)
     * @param ortalama sezon ortalaması (yatay kesikli çizgi; null ise çizilmez)
     */
    public static Sparkline olustur(List<FormNoktasi> noktalar, List<Transfer> transferler, BigDecimal ortalama,
                                    int genislik, int yukseklik, int bosluk) {
        if (noktalar == null || noktalar.isEmpty()) {
            return null;
        }
        int n = noktalar.size();
        double alanG = genislik - 2.0 * bosluk;
        double[] xs = new double[n];
        List<Nokta> sonuc = new ArrayList<>(n);
        StringBuilder cizgi = new StringBuilder();
        for (int i = 0; i < n; i++) {
            FormNoktasi p = noktalar.get(i);
            xs[i] = n == 1 ? genislik / 2.0 : bosluk + alanG * i / (n - 1);
            double y = y(p.getPuan().doubleValue(), yukseklik, bosluk);
            String etiket = TARIH.format(p.getMatchDate()) + " · " + p.getRakip() + " · "
                    + p.getPuan().setScale(1, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
            sonuc.add(new Nokta(fmt(xs[i]), fmt(y), etiket));
            if (i > 0) {
                cizgi.append(' ');
            }
            cizgi.append(fmt(xs[i])).append(',').append(fmt(y));
        }

        List<Dikey> dikeyler = new ArrayList<>();
        for (Transfer t : transferler) {
            int onceki = 0;   // transfer gününden önce oynanan maç sayısı
            while (onceki < n && noktalar.get(onceki).getMatchDate().isBefore(t.tarih())) {
                onceki++;
            }
            if (onceki > 0 && onceki < n) {
                double x = (xs[onceki - 1] + xs[onceki]) / 2;
                dikeyler.add(new Dikey(fmt(x), "Transfer: " + TARIH.format(t.tarih()) + " → " + t.takim()));
            }
        }
        String ortY = ortalama == null ? null : fmt(y(ortalama.doubleValue(), yukseklik, bosluk));
        return new Sparkline(genislik, yukseklik, cizgi.toString(), sonuc, dikeyler, ortY);
    }

    /** Puan (1–10) → y; SVG'de y aşağı doğru büyür, yüksek puan üstte. */
    private static double y(double puan, int yukseklik, int bosluk) {
        double alanY = yukseklik - 2.0 * bosluk;
        return bosluk + alanY * (10.0 - puan) / 9.0;
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.1f", d);
    }
}
