package com.sporligi.yonetimsistemi.service;

import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Veritabanı trigger ve kısıt hatalarını Türkçe iş kuralı mesajına çevirir.
 *
 * Trigger hata kodları V3, V5, V6, V7, V8 ve V9 migrationlarındaki RAISE ... USING ERRCODE değerleridir.
 * Kısıt ihlallerinde (23505 tekillik, 23514 CHECK, 23503 yabancı anahtar) mesaj kısıtın adına göre seçilir.
 * PostgreSQL sürücüsü runtime scope'ta olduğu için yalnızca java.sql.SQLException ve
 * Hibernate'in ConstraintViolationException'ı kullanılır.
 */
@Component
public class DbErrorTranslator {

    static final String SL001_MESAJ = "Takımlardan biri bu turnuvada aynı gün başka bir maça çıkıyor.";
    static final String SL002_MESAJ = "İstatistik girilen takım bu maçta oynamıyor.";
    static final String SL003_MESAJ = "Oyuncu maç tarihinde bu takımın kadrosunda değil ya da maçın tarihi atanmamış.";
    static final String SAHA_DOLU_MESAJ = "Saha bu tarih ve saatte dolu.";
    static final String TURNUVA_ADI_MESAJ = "Bu adla bir turnuva zaten var.";
    static final String TURNUVA_TARIH_MESAJ = "Bitiş tarihi başlangıç tarihinden önce olamaz.";
    static final String TURNUVA_SPOR_MESAJ = "Spor türü futbol, basketbol veya voleybol olmalıdır.";
    static final String TURNUVA_MACI_VAR_MESAJ = "Turnuvanın maçı olduğu için silinemez.";
    static final String SL004_MESAJ = "Fikstür oluşturulduğu için başvurular kapandı.";
    static final String SL005_MESAJ = "Bu başvuru durumu değişikliği yapılamaz.";
    static final String SL006_MESAJ = "Takımlardan biri bu turda zaten başka bir maça çıkıyor.";
    static final String SL007_MESAJ = "Seçilen saha bu turnuvanın spor türüne uygun değil.";
    static final String SL008_MESAJ = "Basketbol maçı berabere bitemez.";
    static final String SL009_MESAJ = "Voleybolda skor set sayısıdır; geçerli sonuçlar 3-0, 3-1, 3-2 ve tersleridir.";
    static final String SL010_MESAJ = "Oyuncuların gol/sayı toplamı takım skoruna eşit olmalı.";
    static final String SL011_MESAJ = "Saha bu saatte dolu: bu dilimde bir maç var.";
    static final String SL012_MESAJ = "Saha bu saatte randevulu; maç bu saate planlanamaz.";
    static final String RANDEVU_DOLU_MESAJ = "Saha bu saatte dolu: başka bir randevu var.";
    static final String RANDEVU_SAAT_MESAJ = "Randevu saati 09:00 ile 21:00 arasında tam saat olmalı.";
    static final String RANDEVU_AMAC_MESAJ = "Açıklama 3–100 karakter olmalı.";
    static final String ISTEK_VAR_MESAJ = "Bu saat için zaten onay bekleyen bir isteğiniz var.";
    static final String OYUNCU_HESAPTA_MESAJ = "Bu oyuncu başka bir öğrenci hesabına bağlı.";
    static final String PUAN_ADIMI_MESAJ = "Performans puanı 0,5 adımlarla girilmeli (ör. 6, 6,5, 7).";
    static final String TAKIM_ADI_MESAJ = "Bu adla bir takım zaten var.";
    static final String OGRENCI_NO_MESAJ = "Bu öğrenci numarasıyla kayıtlı bir oyuncu zaten var.";
    static final String SAHA_ADI_MESAJ = "Bu adla bir saha zaten var.";
    static final String SAHA_KAPASITE_MESAJ = "Kapasite sıfırdan büyük olmalı.";
    static final String FORMA_DOLU_MESAJ = "Bu forma numarası takımda başka bir aktif oyuncuda.";
    static final String AKTIF_KAYIT_MESAJ = "Oyuncu zaten bir takımın aktif kadrosunda.";
    static final String KADRO_TARIH_MESAJ = "Ayrılış tarihi katılış tarihinden önce olamaz.";
    static final String FORMA_ARALIK_MESAJ = "Forma numarası 0 ile 99 arasında olmalı.";
    static final String ZATEN_BASVURMUS_MESAJ = "Bu takım bu turnuvaya zaten başvurmuş.";
    static final String BASVURU_KARAR_MESAJ =
            "Başvuru kaydı tutarsız: bekleyen başvuruda karar bilgisi, onaylı başvuruda gerekçe olamaz.";

    /** Kısıt ihlali SQLState'leri: tekillik, CHECK, yabancı anahtar. */
    private static final Set<String> KISIT_IHLALI = Set.of("23505", "23514", "23503");

    /** Tanınan kısıtlar ve Türkçe mesajları. */
    private static final Map<String, String> KISIT_MESAJLARI = Map.ofEntries(
            Map.entry("ux_matches_venue_slot", SAHA_DOLU_MESAJ),
            Map.entry("ux_tournaments_name", TURNUVA_ADI_MESAJ),
            Map.entry("ck_tournaments_dates", TURNUVA_TARIH_MESAJ),
            Map.entry("ck_tournaments_sport_type", TURNUVA_SPOR_MESAJ),
            Map.entry("fk_matches_tournament", TURNUVA_MACI_VAR_MESAJ),
            Map.entry("uq_tournament_teams", ZATEN_BASVURMUS_MESAJ),
            Map.entry("ck_tournament_teams_review", BASVURU_KARAR_MESAJ),
            Map.entry("ck_player_match_stats_rating_step", PUAN_ADIMI_MESAJ),
            Map.entry("uq_teams_name", TAKIM_ADI_MESAJ),
            Map.entry("uq_players_student_number", OGRENCI_NO_MESAJ),
            Map.entry("ux_team_players_active_jersey", FORMA_DOLU_MESAJ),
            Map.entry("ux_team_players_active_player", AKTIF_KAYIT_MESAJ),
            Map.entry("ck_team_players_period", KADRO_TARIH_MESAJ),
            Map.entry("ck_team_players_jersey", FORMA_ARALIK_MESAJ),
            Map.entry("uq_venues_name", SAHA_ADI_MESAJ),
            Map.entry("ck_venues_capacity", SAHA_KAPASITE_MESAJ),
            Map.entry("ux_venue_reservations_slot", RANDEVU_DOLU_MESAJ),
            Map.entry("ck_venue_reservations_hour", RANDEVU_SAAT_MESAJ),
            Map.entry("ck_venue_reservations_purpose", RANDEVU_AMAC_MESAJ),
            Map.entry("ux_venue_reservations_pending_user", ISTEK_VAR_MESAJ),
            Map.entry("ux_users_player_approved", OYUNCU_HESAPTA_MESAJ));

    /** Tanınan bir hata ise Türkçe mesajlı istisnayı, değilse boş döner. */
    public Optional<BusinessRuleException> translate(Throwable error) {
        String constraintName = null;
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof org.hibernate.exception.ConstraintViolationException cve
                    && cve.getConstraintName() != null) {
                constraintName = cve.getConstraintName();
            }
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                switch (state) {
                    case "SL001": return Optional.of(new BusinessRuleException(SL001_MESAJ, error));
                    case "SL002": return Optional.of(new BusinessRuleException(SL002_MESAJ, error));
                    case "SL003": return Optional.of(new BusinessRuleException(SL003_MESAJ, error));
                    case "SL004": return Optional.of(new BusinessRuleException(SL004_MESAJ, error));
                    case "SL005": return Optional.of(new BusinessRuleException(SL005_MESAJ, error));
                    case "SL006": return Optional.of(new BusinessRuleException(SL006_MESAJ, error));
                    case "SL007": return Optional.of(new BusinessRuleException(SL007_MESAJ, error));
                    case "SL008": return Optional.of(new BusinessRuleException(SL008_MESAJ, error));
                    case "SL009": return Optional.of(new BusinessRuleException(SL009_MESAJ, error));
                    case "SL010": return Optional.of(new BusinessRuleException(SL010_MESAJ, error));
                    case "SL011": return Optional.of(new BusinessRuleException(SL011_MESAJ, error));
                    case "SL012": return Optional.of(new BusinessRuleException(SL012_MESAJ, error));
                    default:
                        if (KISIT_IHLALI.contains(state)) {
                            Optional<String> mesaj = kisitMesaji(constraintName, String.valueOf(sql.getMessage()));
                            if (mesaj.isPresent()) {
                                return Optional.of(new BusinessRuleException(mesaj.get(), error));
                            }
                        }
                        break;
                }
            }
        }
        return Optional.empty();
    }

    /** Önce Hibernate'in bulduğu kısıt adına, bulunamazsa sürücü mesajında geçen ada bakar. */
    private static Optional<String> kisitMesaji(String constraintName, String surucuMesaji) {
        if (constraintName != null && KISIT_MESAJLARI.containsKey(constraintName)) {
            return Optional.of(KISIT_MESAJLARI.get(constraintName));
        }
        return KISIT_MESAJLARI.entrySet().stream()
                .filter(e -> surucuMesaji.contains("\"" + e.getKey() + "\""))
                .map(Map.Entry::getValue)
                .findFirst();
    }
}
