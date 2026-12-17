package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KadroForm;
import com.sporligi.yonetimsistemi.entity.Player;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.entity.TeamPlayer;
import com.sporligi.yonetimsistemi.repository.PlayerRepository;
import com.sporligi.yonetimsistemi.repository.TeamPlayerRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * Kadro değişiklikleri (15. adım): kadroya ekleme, kadrodan çıkarma ve transfer.
 *
 * Transfer tek transaction'dır: eski kaydın left_at değeri D, yeni kaydın joined_at değeri D olur.
 * Eski kayıt önce kapatılıp flush edilir; Hibernate INSERT'leri UPDATE'lerden önce yazdığı için aksi halde
 * yeni kayıt ux_team_players_active_player'a takılırdı (o an iki aktif kayıt olurdu).
 *
 * Eşzamanlılık: her işlem oyuncu satırını FOR UPDATE ile kilitler (PlayerRepository.kilitliBul). Aynı oyuncuya
 * eşzamanlı iki transferde ikincisi bekler, kilidi aldığında yeni aktif kaydı görür ve kuralları ona göre
 * denetler. ux_team_players_active_player ve ux_team_players_active_jersey son savunmadır.
 *
 * "Bugün" Clock bean'inden okunur (testlerde sabit saat).
 */
@Service
@Transactional
public class TransferService {

    static final DateTimeFormatter TARIH = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    static final String TAKIM_SECIN = "Takım seçin.";
    static final String FORMA_GEREKLI = "Forma numarası gerekli.";
    static final String AKTIF_TAKIM_YOK = "Oyuncunun aktif takımı yok; önce kadroya ekleyin.";
    static final String AYNI_TAKIM = "Hedef takım oyuncunun şu anki takımından farklı olmalı.";

    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final TeamPlayerRepository teamPlayerRepository;
    private final DbErrorTranslator dbErrorTranslator;
    private final Clock clock;

    public TransferService(PlayerRepository playerRepository, TeamRepository teamRepository,
                           TeamPlayerRepository teamPlayerRepository, DbErrorTranslator dbErrorTranslator,
                           Clock clock) {
        this.playerRepository = playerRepository;
        this.teamRepository = teamRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.dbErrorTranslator = dbErrorTranslator;
        this.clock = clock;
    }

    /** Takımı olmayan oyuncuyu bir takımın kadrosuna ekler (katılış günü form.tarih). */
    /**
     * Takım sayfasındaki "Kadroya oyuncu ekle": oyuncu takımsızsa kadroya ekler, başka takımdaysa
     * aynı tarihle transfer eder. Kurallar ve kilitler kadroyaEkle / transfer ile aynıdır.
     */
    public TeamPlayer kadroyaAl(Long oyuncuId, KadroForm form) {
        return teamPlayerRepository.findByPlayerIdAndLeftAtIsNull(oyuncuId).isPresent()
                ? transfer(oyuncuId, form)
                : kadroyaEkle(oyuncuId, form);
    }

    public TeamPlayer kadroyaEkle(Long oyuncuId, KadroForm form) {
        Player oyuncu = kilitliOyuncu(oyuncuId);
        Team takim = takim(form.getTakimId());
        int forma = forma(form.getForma());
        LocalDate tarih = form.getTarih();

        Optional<TeamPlayer> aktif = teamPlayerRepository.findByPlayerIdAndLeftAtIsNull(oyuncuId);
        if (aktif.isPresent()) {
            throw new BusinessRuleException("Oyuncu zaten " + aktif.get().getTeam().getName()
                    + " kadrosunda; başka takıma geçmesi için transfer kullanın.");
        }
        ileriOlmasin(tarih, "Katılış");
        Optional<LocalDate> sonAyrilis = teamPlayerRepository.sonAyrilis(oyuncuId);
        if (sonAyrilis.isPresent() && tarih.isBefore(sonAyrilis.get())) {
            throw new BusinessRuleException("Katılış tarihi oyuncunun son ayrılış tarihinden ("
                    + TARIH.format(sonAyrilis.get()) + ") önce olamaz.");
        }
        formaBos(takim, forma);
        return yeniKayit(oyuncu, takim, forma, tarih);
    }

    /** Oyuncuyu aktif takımından çıkarır (ayrılış günü tarih; o gün artık takımda sayılmaz). */
    public void kadrodanCikar(Long oyuncuId, LocalDate tarih) {
        kilitliOyuncu(oyuncuId);
        TeamPlayer aktif = teamPlayerRepository.findByPlayerIdAndLeftAtIsNull(oyuncuId)
                .orElseThrow(() -> new BusinessRuleException("Oyuncunun aktif takımı yok."));
        if (tarih == null) {
            throw new BusinessRuleException("Ayrılış tarihi gerekli.");
        }
        if (!tarih.isAfter(aktif.getJoinedAt())) {
            throw new BusinessRuleException("Ayrılış tarihi oyuncunun takıma katılış tarihinden ("
                    + TARIH.format(aktif.getJoinedAt()) + ") sonra olmalı.");
        }
        ileriOlmasin(tarih, "Ayrılış");
        sonrakiIstatistikYok(oyuncuId, aktif.getTeam(), tarih, "ayrılış");
        kapat(aktif, tarih);
    }

    /**
     * Transfer: aktif kaydın left_at'i ve yeni kaydın joined_at'i form.tarih olur.
     * Kurallar: aktif takım var; hedef farklı; tarih katılıştan sonra ve bugünden ileri değil;
     * forma hedef takımda boş; tarih ve sonrasında eski takım adına istatistik yok.
     */
    public TeamPlayer transfer(Long oyuncuId, KadroForm form) {
        Player oyuncu = kilitliOyuncu(oyuncuId);
        TeamPlayer aktif = teamPlayerRepository.findByPlayerIdAndLeftAtIsNull(oyuncuId)
                .orElseThrow(() -> new BusinessRuleException(AKTIF_TAKIM_YOK));
        Team hedef = takim(form.getTakimId());
        int forma = forma(form.getForma());
        LocalDate tarih = form.getTarih();

        if (hedef.getId().equals(aktif.getTeam().getId())) {
            throw new BusinessRuleException(AYNI_TAKIM);
        }
        if (!tarih.isAfter(aktif.getJoinedAt())) {
            throw new BusinessRuleException("Transfer tarihi oyuncunun " + aktif.getTeam().getName()
                    + " takımına katılış tarihinden (" + TARIH.format(aktif.getJoinedAt()) + ") sonra olmalı.");
        }
        ileriOlmasin(tarih, "Transfer");
        formaBos(hedef, forma);
        sonrakiIstatistikYok(oyuncuId, aktif.getTeam(), tarih, "transfer");

        kapat(aktif, tarih);
        return yeniKayit(oyuncu, hedef, forma, tarih);
    }

    // ------------------------------------------------------------------ yardımcılar

    private Player kilitliOyuncu(Long id) {
        return playerRepository.kilitliBul(id).orElseThrow(() -> new BusinessRuleException("Oyuncu bulunamadı: " + id));
    }

    private Team takim(Long id) {
        if (id == null) {
            throw new BusinessRuleException(TAKIM_SECIN);
        }
        return teamRepository.findById(id).orElseThrow(() -> new BusinessRuleException("Takım bulunamadı: " + id));
    }

    private static int forma(Integer forma) {
        if (forma == null) {
            throw new BusinessRuleException(FORMA_GEREKLI);
        }
        if (forma < 0 || forma > 99) {
            throw new BusinessRuleException(DbErrorTranslator.FORMA_ARALIK_MESAJ);
        }
        return forma;
    }

    private void ileriOlmasin(LocalDate tarih, String ne) {
        if (tarih == null) {
            throw new BusinessRuleException(ne + " tarihi gerekli.");
        }
        LocalDate bugun = LocalDate.now(clock);
        if (tarih.isAfter(bugun)) {
            throw new BusinessRuleException(ne + " tarihi bugünden (" + TARIH.format(bugun) + ") ileri olamaz.");
        }
    }

    private void formaBos(Team takim, int forma) {
        if (teamPlayerRepository.existsByTeamIdAndJerseyNumberAndLeftAtIsNull(takim.getId(), forma)) {
            throw new BusinessRuleException(forma + " numaralı forma " + takim.getName()
                    + " takımında başka bir aktif oyuncuda.");
        }
    }

    /**
     * Ayrılış günü D'de oyuncu artık eski takımda sayılmaz; D ve sonrasında eski takım adına istatistiği
     * varsa bu istatistikler kadroyla çelişir (SL003). Mesaj çelişen maçları sayar.
     */
    private void sonrakiIstatistikYok(Long oyuncuId, Team eski, LocalDate tarih, String ne) {
        List<String> maclar = teamPlayerRepository.gundenSonraIstatistikler(oyuncuId, eski.getId(), tarih);
        if (!maclar.isEmpty()) {
            throw new BusinessRuleException("Oyuncunun " + ne + " tarihi (" + TARIH.format(tarih) + ") ve sonrasında "
                    + eski.getName() + " adına istatistiği var: " + String.join(", ", maclar)
                    + ". Tarihi bu maçlardan sonraya alın ya da istatistikleri düzeltin.");
        }
    }

    private void kapat(TeamPlayer aktif, LocalDate tarih) {
        aktif.setLeftAt(tarih);
        try {
            teamPlayerRepository.saveAndFlush(aktif);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    private TeamPlayer yeniKayit(Player oyuncu, Team takim, int forma, LocalDate tarih) {
        try {
            return teamPlayerRepository.saveAndFlush(TeamPlayer.builder()
                    .player(oyuncu).team(takim).jerseyNumber(forma).joinedAt(tarih).build());
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }
}
