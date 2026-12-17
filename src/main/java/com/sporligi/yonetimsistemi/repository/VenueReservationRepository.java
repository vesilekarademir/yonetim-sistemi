package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.DoluSlot;
import com.sporligi.yonetimsistemi.dto.RandevuSatiri;
import com.sporligi.yonetimsistemi.entity.VenueReservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

/** Saha randevuları (22. adım). Doluluk kuralları V12'deki kısıt ve trigger'larla aynıdır. */
public interface VenueReservationRepository extends JpaRepository<VenueReservation, Long> {

    /** Sahanın verilen saat diliminde aktif randevusu var mı? (dilim = tam saat; 14:30 → 14:00) */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM venue_reservations r
                            WHERE r.venue_id = :sahaId
                              AND r.reservation_date = :tarih
                              AND r.status = 'AKTIF'
                              AND r.start_time = make_time(CAST(EXTRACT(hour FROM CAST(:saat AS time)) AS int), 0, 0))
            """, nativeQuery = true)
    boolean aktifRandevuVar(@Param("sahaId") Long sahaId, @Param("tarih") LocalDate tarih,
                            @Param("saat") LocalTime saat);

    /** Randevu dilimindeki iptal edilmemiş maç ("Ev – Deplasman"); yoksa boş. Mesajda gösterilir. */
    @Query(value = """
            SELECT ev.name || ' – ' || dep.name
              FROM matches m
              JOIN teams ev  ON ev.id = m.home_team_id
              JOIN teams dep ON dep.id = m.away_team_id
             WHERE m.venue_id = :sahaId
               AND m.match_date = :tarih
               AND m.match_time IS NOT NULL
               AND m.status <> 'IPTAL'
               AND make_time(CAST(EXTRACT(hour FROM m.match_time) AS int), 0, 0) = :saat
             ORDER BY m.match_time
             LIMIT 1
            """, nativeQuery = true)
    Optional<String> dilimdekiMac(@Param("sahaId") Long sahaId, @Param("tarih") LocalDate tarih,
                                  @Param("saat") LocalTime saat);

    /**
     * Randevu listesi: kullanici null ise hepsi (ADMIN), değilse yalnızca o kullanıcının (ad, büyük-küçük harf gözetmeden). Önce gelecek aktif
     * randevular (en yakın üstte), sonra geçmiş ve iptal edilenler (en yeni üstte).
     */
    @Query(value = """
            SELECT r.id AS "id", v.id AS "sahaId", v.name AS "saha",
                   r.reservation_date AS "tarih", r.start_time AS "saat", r.purpose AS "amac",
                   u.username AS "kullanici", r.status AS "durum", r.created_at AS "olusturma",
                   (r.reservation_date + r.start_time) <= CAST(:simdi AS timestamp) AS "gecmis"
              FROM venue_reservations r
              JOIN venues v ON v.id = r.venue_id
              JOIN users u  ON u.id = r.user_id
             WHERE CAST(:kullanici AS varchar) IS NULL OR lower(u.username) = lower(CAST(:kullanici AS varchar))
             ORDER BY (r.status = 'AKTIF' AND (r.reservation_date + r.start_time) > CAST(:simdi AS timestamp)) DESC,
                      CASE WHEN r.status = 'AKTIF' AND (r.reservation_date + r.start_time) > CAST(:simdi AS timestamp)
                           THEN r.reservation_date + r.start_time END ASC,
                      r.reservation_date DESC, r.start_time DESC, r.id DESC
            """, nativeQuery = true)
    List<RandevuSatiri> liste(@Param("kullanici") String kullanici, @Param("simdi") LocalDateTime simdi);

    /** İptal için satır kilidi: aynı randevuya eşzamanlı iki iptal tek sonuç verir. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM VenueReservation r JOIN FETCH r.user JOIN FETCH r.venue WHERE r.id = :id")
    Optional<VenueReservation> kilitliBul(@Param("id") Long id);

    /** Otomatik planlama: tarih aralığındaki aktif randevuların dilimleri (DoluSlot olarak). */
    @Query(value = """
            SELECT r.venue_id AS "venueId", r.reservation_date AS "matchDate", r.start_time AS "matchTime"
              FROM venue_reservations r
             WHERE r.status = 'AKTIF'
               AND r.reservation_date BETWEEN :baslangic AND :bitis
            """, nativeQuery = true)
    List<DoluSlot> aktifDilimler(@Param("baslangic") LocalDate baslangic, @Param("bitis") LocalDate bitis);

    /** Sahanın bütün randevuları (iptal dahil): fk_venue_reservations_venue silmeyi engeller. */
    @Query(value = "SELECT COUNT(*) FROM venue_reservations WHERE venue_id = :sahaId", nativeQuery = true)
    long sahaRandevuSayisi(@Param("sahaId") Long sahaId);
}
