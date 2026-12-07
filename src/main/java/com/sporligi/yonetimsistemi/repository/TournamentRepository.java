package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Tournament;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TournamentRepository extends JpaRepository<Tournament, Long> {

    /** Verilen günü tarih aralığına alan turnuvalar; NULL tarih o tarafta sınırsız sayılır. */
    @Query("""
            SELECT t FROM Tournament t
             WHERE (t.startDate IS NULL OR t.startDate <= :gun)
               AND (t.endDate IS NULL OR t.endDate >= :gun)
             ORDER BY t.startDate ASC NULLS FIRST, t.id ASC
            """)
    List<Tournament> findActiveOn(@Param("gun") LocalDate gun);

    /** Başlangıcı verilen günden önce (veya o gün) olan turnuvalardan en yenisi. */
    Optional<Tournament> findFirstByStartDateLessThanEqualOrderByStartDateDescIdDesc(LocalDate gun);

    /** Seçim listesi için: en yeni turnuva üstte. */
    List<Tournament> findAllByOrderByStartDateDescIdDesc();
}
