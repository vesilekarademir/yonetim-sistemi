package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.MacKarti;
import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.StandingRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Turnuva bazlı puan tablosu. Hesap tamamen StandingRepository'deki native SQL'dedir.
 */
@Service
@Transactional(readOnly = true)
public class StandingService {

    private final StandingRepository standingRepository;
    private final TournamentRepository tournamentRepository;

    public StandingService(StandingRepository standingRepository, TournamentRepository tournamentRepository) {
        this.standingRepository = standingRepository;
        this.tournamentRepository = tournamentRepository;
    }

    public List<PuanSatiri> puanDurumu(Long turnuvaId) {
        return standingRepository.puanDurumu(turnuvaId);
    }

    public Optional<MacKarti> siradakiMac(Long turnuvaId, LocalDate bugun) {
        return standingRepository.siradakiMac(turnuvaId, bugun);
    }

    public List<MacKarti> sonSonuclar(Long turnuvaId) {
        return standingRepository.sonSonuclar(turnuvaId);
    }

    /**
     * Ana sayfada gösterilecek turnuva:
     * 1) bugünü tarih aralığına alan ilk turnuva (başlangıç tarihi, sonra id sırasıyla),
     * 2) yoksa başlangıç tarihi en yakın geçmişte olan turnuva,
     * 3) o da yoksa boş.
     * NULL başlangıç/bitiş tarihi o tarafta sınırsız sayılır.
     */
    public Optional<Tournament> varsayilanTurnuva(LocalDate bugun) {
        List<Tournament> aktif = tournamentRepository.findActiveOn(bugun);
        if (!aktif.isEmpty()) {
            return Optional.of(aktif.get(0));
        }
        return tournamentRepository.findFirstByStartDateLessThanEqualOrderByStartDateDescIdDesc(bugun);
    }
}
