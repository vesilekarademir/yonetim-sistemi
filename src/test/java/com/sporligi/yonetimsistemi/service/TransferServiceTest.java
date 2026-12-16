package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KadroForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TransferService (15. adım): transfer, kadroya ekleme, kadrodan çıkarma. "Bugün" GUN = 10.01.2027.
 * Temel veri: oyuncu 1 A'dan 05.01.2027'de ayrıldı (takımsız); oyuncu 2 A'da 01.12.2026'dan beri, forma 9.
 */
class TransferServiceTest extends VeritabaniTestiTemel {

    @TestConfiguration
    static class SabitSaat {
        @Bean
        @Primary
        Clock sabitSaat() {
            return Clock.fixed(GUN.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    @Autowired
    private TransferService transferService;

    private static KadroForm form(Long takim, Integer forma, LocalDate tarih) {
        KadroForm f = new KadroForm();
        f.setTakimId(takim);
        f.setForma(forma);
        f.setTarih(tarih);
        return f;
    }

    private static LocalDate ocak(int gun) {
        return LocalDate.of(2027, 1, gun);
    }

    /** Oyuncu 2'nin A adına istatistiği olan bir maç (A–B, Lig). */
    private void aAdinaIstatistik(LocalDate tarih) {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, tarih, SAAT14);
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals) VALUES (?, 2, 1, 0)", mac);
    }

    private List<String> kayitlar(long oyuncu) {
        return jdbc.queryForList("""
                SELECT team_id || ':' || jersey_number || ':' || joined_at || ':' || COALESCE(left_at::text, '-')
                  FROM team_players WHERE player_id = ? ORDER BY joined_at, id""", String.class, oyuncu);
    }

    // ------------------------------------------------------------------ transfer

    @Test
    @DisplayName("Transfer: eski kaydın ayrılışı ve yeni kaydın katılışı aynı gün, tek transaction")
    void transferBasarili() {
        transferService.transfer(OYUNCU_AKTIF, form(B, 10, ocak(8)));
        assertThat(kayitlar(OYUNCU_AKTIF)).containsExactly("1:9:2026-12-01:2027-01-08", "2:10:2027-01-08:-");
    }

    @Test
    @DisplayName("Transfer günü bugün olabilir; eski takımdaki forma numarası serbest kalır")
    void bugunTransfer() {
        transferService.transfer(OYUNCU_AKTIF, form(B, 9, GUN));
        assertThat(kayitlar(OYUNCU_AKTIF)).last().isEqualTo("2:9:2027-01-10:-");
        transferService.kadroyaEkle(OYUNCU_AYRILMIS, form(A, 9, GUN));   // A'da 9 artık boş
    }

    @Test
    @DisplayName("Kural: hedef takım şu anki takımdan farklı olmalı")
    void ayniTakim() {
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(A, 10, ocak(8))))
                .isInstanceOf(BusinessRuleException.class).hasMessage(TransferService.AYNI_TAKIM);
    }

    @Test
    @DisplayName("Kural: transfer tarihi mevcut katılış tarihinden sonra olmalı (aynı gün de olmaz)")
    void katilistanOnce() {
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, 10, LocalDate.of(2026, 12, 1))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("katılış tarihinden (01.12.2026) sonra olmalı");
    }

    @Test
    @DisplayName("Kural: transfer tarihi bugünden ileri olamaz")
    void ileriTarih() {
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, 10, ocak(11))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Transfer tarihi bugünden (10.01.2027) ileri olamaz.");
    }

    @Test
    @DisplayName("Kural: yeni forma numarası hedef takımda boş olmalı (ayrılmış oyuncunun numarası boş sayılır)")
    void formaDolu() {
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (2, 1, 10, '2027-01-06')");
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, 10, ocak(8))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("10 numaralı forma Takim B takımında başka bir aktif oyuncuda.");
        assertThat(kayitlar(OYUNCU_AKTIF)).containsExactly("1:9:2026-12-01:-");   // hiçbir şey değişmedi
    }

    @Test
    @DisplayName("Kural: transfer günü ve sonrasında eski takım adına istatistik varsa engellenir; mesaj maçları sayar")
    void sonrakiIstatistik() {
        aAdinaIstatistik(ocak(7));
        aAdinaIstatistik(ocak(9));
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, 10, ocak(7))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("07.01.2027 Takim A – Takim B, 09.01.2027 Takim A – Takim B");
        assertThat(kayitlar(OYUNCU_AKTIF)).hasSize(1);

        transferService.transfer(OYUNCU_AKTIF, form(B, 10, GUN));   // son maçtan sonra: geçer
        assertThat(kayitlar(OYUNCU_AKTIF)).hasSize(2);
    }

    @Test
    @DisplayName("Kural: aktif takımı olmayan oyuncu transfer edilemez; takım ve forma zorunlu, forma 0–99")
    void eksikBilgi() {
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AYRILMIS, form(B, 10, ocak(8))))
                .hasMessage(TransferService.AKTIF_TAKIM_YOK);
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(null, 10, ocak(8))))
                .hasMessage(TransferService.TAKIM_SECIN);
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, null, ocak(8))))
                .hasMessage(TransferService.FORMA_GEREKLI);
        assertThatThrownBy(() -> transferService.transfer(OYUNCU_AKTIF, form(B, 100, ocak(8))))
                .hasMessage(DbErrorTranslator.FORMA_ARALIK_MESAJ);
    }

    @Test
    @DisplayName("Eşzamanlı iki transfer: oyuncu kilidi sıraya sokar, yalnızca biri geçer, tek aktif kayıt kalır")
    void eszamanliTransfer() throws Exception {
        ExecutorService havuz = Executors.newFixedThreadPool(2);
        CountDownLatch basla = new CountDownLatch(1);
        List<String> hatalar = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> isler = new ArrayList<>();
        for (long hedef : new long[]{B, C}) {
            isler.add(havuz.submit(() -> {
                basla.await();
                try {
                    transferService.transfer(OYUNCU_AKTIF, form(hedef, 10, ocak(8)));
                } catch (BusinessRuleException e) {
                    hatalar.add(e.getMessage());
                }
                return null;
            }));
        }
        basla.countDown();
        for (Future<?> f : isler) {
            f.get(30, TimeUnit.SECONDS);
        }
        havuz.shutdown();

        assertThat(hatalar).hasSize(1);
        // İkinci işlem kilidi aldığında yeni aktif kaydı (katılış 08.01) görür
        assertThat(hatalar.get(0)).contains("katılış tarihinden (08.01.2027) sonra olmalı");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_players WHERE player_id = 2 AND left_at IS NULL", Long.class))
                .isEqualTo(1L);
        assertThat(kayitlar(OYUNCU_AKTIF)).hasSize(2);
    }

    // ------------------------------------------------------------------ kadroya ekleme

    @Test
    @DisplayName("Kadroya ekleme: takımsız oyuncu son ayrılış günü veya sonrasında eklenir")
    void kadroyaEkle() {
        transferService.kadroyaEkle(OYUNCU_AYRILMIS, form(B, 7, ocak(5)));
        assertThat(kayitlar(OYUNCU_AYRILMIS)).last().isEqualTo("2:7:2027-01-05:-");
    }

    @Test
    @DisplayName("Kadroya ekleme kuralları: aktif kaydı olan oyuncu, son ayrılıştan önceki tarih, ileri tarih, dolu forma")
    void kadroyaEkleKurallari() {
        assertThatThrownBy(() -> transferService.kadroyaEkle(OYUNCU_AKTIF, form(B, 7, ocak(8))))
                .hasMessage("Oyuncu zaten Takim A kadrosunda; başka takıma geçmesi için transfer kullanın.");
        assertThatThrownBy(() -> transferService.kadroyaEkle(OYUNCU_AYRILMIS, form(B, 7, ocak(4))))
                .hasMessage("Katılış tarihi oyuncunun son ayrılış tarihinden (05.01.2027) önce olamaz.");
        assertThatThrownBy(() -> transferService.kadroyaEkle(OYUNCU_AYRILMIS, form(B, 7, ocak(11))))
                .hasMessageContaining("ileri olamaz");
        assertThatThrownBy(() -> transferService.kadroyaEkle(OYUNCU_AYRILMIS, form(A, 9, ocak(8))))
                .hasMessage("9 numaralı forma Takim A takımında başka bir aktif oyuncuda.");
        assertThat(kayitlar(OYUNCU_AYRILMIS)).hasSize(1);
    }

    // ------------------------------------------------------------------ kadrodan çıkarma

    @Test
    @DisplayName("Kadrodan çıkarma: aktif kayıt kapanır, oyuncu takımsız kalır")
    void kadrodanCikar() {
        transferService.kadrodanCikar(OYUNCU_AKTIF, GUN);
        assertThat(kayitlar(OYUNCU_AKTIF)).containsExactly("1:9:2026-12-01:2027-01-10");
    }

    @Test
    @DisplayName("Kadrodan çıkarma kuralları: katılıştan sonra, ileri değil, sonrasında istatistik yok, aktif kayıt şart")
    void kadrodanCikarKurallari() {
        assertThatThrownBy(() -> transferService.kadrodanCikar(OYUNCU_AKTIF, LocalDate.of(2026, 12, 1)))
                .hasMessageContaining("katılış tarihinden (01.12.2026) sonra olmalı");
        assertThatThrownBy(() -> transferService.kadrodanCikar(OYUNCU_AKTIF, ocak(11)))
                .hasMessageContaining("ileri olamaz");
        aAdinaIstatistik(ocak(9));
        assertThatThrownBy(() -> transferService.kadrodanCikar(OYUNCU_AKTIF, ocak(9)))
                .hasMessageContaining("ayrılış tarihi (09.01.2027) ve sonrasında Takim A adına istatistiği var: 09.01.2027 Takim A – Takim B");
        assertThatThrownBy(() -> transferService.kadrodanCikar(OYUNCU_AYRILMIS, ocak(9)))
                .hasMessage("Oyuncunun aktif takımı yok.");
        assertThat(kayitlar(OYUNCU_AKTIF)).containsExactly("1:9:2026-12-01:-");
    }
}
