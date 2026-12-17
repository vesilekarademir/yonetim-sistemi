package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.FormOzeti;
import com.sporligi.yonetimsistemi.dto.KadroKaydi;
import com.sporligi.yonetimsistemi.dto.Sparkline;
import com.sporligi.yonetimsistemi.dto.OyuncuForm;
import com.sporligi.yonetimsistemi.dto.OyuncuListeSatiri;
import com.sporligi.yonetimsistemi.dto.OyuncuMacIstatistigi;
import com.sporligi.yonetimsistemi.dto.OyuncuSezonToplami;
import com.sporligi.yonetimsistemi.entity.Player;
import com.sporligi.yonetimsistemi.repository.PlayerRepository;
import com.sporligi.yonetimsistemi.repository.TeamPlayerRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Oyuncu ekleme, düzenleme ve oyuncu ekranlarının okumaları (14. adım).
 * Kadro değişiklikleri (kadroya ekleme, kadrodan çıkarma, transfer) TransferService'tedir.
 */
@Service
@Transactional
public class OyuncuService {

    /** Büyük sparkline boyutları (piksel). */
    static final int BUYUK_G = 560, BUYUK_Y = 120, BUYUK_BOSLUK = 8;

    private final PlayerRepository playerRepository;
    private final TeamPlayerRepository teamPlayerRepository;
    private final DbErrorTranslator dbErrorTranslator;
    private final TransferService transferService;
    private final java.time.Clock clock;

    public OyuncuService(PlayerRepository playerRepository, TeamPlayerRepository teamPlayerRepository,
                         DbErrorTranslator dbErrorTranslator, TransferService transferService, java.time.Clock clock) {
        this.transferService = transferService;
        this.clock = clock;
        this.playerRepository = playerRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    // ------------------------------------------------------------------ okuma

    /** arama: ad/soyad/öğrenci no parçası (boş veya null: hepsi); takimId: aktif takım (null: hepsi). */
    @Transactional(readOnly = true)
    public List<OyuncuListeSatiri> liste(String arama, Long takimId) {
        String a = arama == null ? "" : arama.trim();
        return playerRepository.oyuncuListesi(a, takimId == null ? 0L : takimId);
    }

    @Transactional(readOnly = true)
    public Optional<Player> bul(Long id) {
        return playerRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<KadroKaydi> takimGecmisi(Long id) {
        return teamPlayerRepository.oyuncuGecmisi(id);
    }

    @Transactional(readOnly = true)
    public List<OyuncuMacIstatistigi> macIstatistikleri(Long id) {
        return playerRepository.macIstatistikleri(id);
    }

    @Transactional(readOnly = true)
    public List<OyuncuSezonToplami> sezonToplamlari(Long id) {
        return playerRepository.sezonToplamlari(id);
    }

    /** Form özeti (ortalamalar ve trend SQL'de). */
    @Transactional(readOnly = true)
    public FormOzeti formOzeti(Long id) {
        return playerRepository.formOzeti(id);
    }

    /**
     * Oyuncu detayındaki büyük sparkline: maç maç puanlar, transfer günleri (ilk takımdan sonraki katılışlar)
     * ve sezon ortalaması çizgisi. Puanlı maç yoksa null.
     */
    @Transactional(readOnly = true)
    public Sparkline sparkline(Long id, FormOzeti ozet) {
        List<KadroKaydi> gecmis = teamPlayerRepository.oyuncuGecmisi(id);
        List<Sparkline.Transfer> transferler = gecmis.stream().skip(1)
                .map(k -> new Sparkline.Transfer(k.getJoinedAt(), k.getTakim())).toList();
        return Sparkline.olustur(playerRepository.formNoktalari(id), transferler,
                ozet == null ? null : ozet.getSezonOrtalamasi(), BUYUK_G, BUYUK_Y, BUYUK_BOSLUK);
    }

    // ------------------------------------------------------------------ yazma

    public Player olustur(OyuncuForm form) {
        String no = bosIseNull(form.getOgrenciNo());
        noKontrol(no, 0L);
        Player p = kaydet(Player.builder()
                .firstName(temiz(form.getAd()))
                .lastName(temiz(form.getSoyad()))
                .studentNumber(no)
                .build());
        if (form.getTakimId() != null) {
            // Aynı transaction: kadro kuralı (forma çakışması vb.) geçmezse oyuncu da oluşmaz.
            var kadro = new com.sporligi.yonetimsistemi.dto.KadroForm();
            kadro.setTakimId(form.getTakimId());
            kadro.setForma(form.getForma());
            kadro.setTarih(java.time.LocalDate.now(clock));
            transferService.kadroyaEkle(p.getId(), kadro);
        }
        return p;
    }

    public Player guncelle(Long id, OyuncuForm form) {
        Player p = playerRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Oyuncu bulunamadı: " + id));
        String no = bosIseNull(form.getOgrenciNo());
        noKontrol(no, id);
        p.setFirstName(temiz(form.getAd()));
        p.setLastName(temiz(form.getSoyad()));
        p.setStudentNumber(no);
        return kaydet(p);
    }

    // ------------------------------------------------------------------ yardımcılar

    private void noKontrol(String no, Long haric) {
        if (no != null && playerRepository.existsByStudentNumberAndIdNot(no, haric)) {
            throw new BusinessRuleException(DbErrorTranslator.OGRENCI_NO_MESAJ);
        }
    }

    private Player kaydet(Player p) {
        try {
            return playerRepository.saveAndFlush(p);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    private static String temiz(String s) {
        return s == null ? null : s.trim().replaceAll("\\s+", " ");
    }

    private static String bosIseNull(String s) {
        String t = temiz(s);
        return t == null || t.isEmpty() ? null : t;
    }
}
