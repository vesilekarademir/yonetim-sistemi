package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.StandingDTO;
import com.sporligi.yonetimsistemi.entity.MatchResult;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.MatchResultRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class StandingService {

    private final TeamRepository teamRepository;
    private final MatchResultRepository matchResultRepository;

    public StandingService(TeamRepository teamRepository, MatchResultRepository matchResultRepository) {
        this.teamRepository = teamRepository;
        this.matchResultRepository = matchResultRepository;
    }

    public List<StandingDTO> calculateStandings() {
        List<Team> teams = teamRepository.findAll();
        List<MatchResult> results = matchResultRepository.findAll();

        Map<Long, StandingDTO> table = new HashMap<>();

        for (Team t : teams) {
            table.put(t.getId(), new StandingDTO(
                    t.getId(),
                    t.getName(),
                    t.getFacultyOrCity(),
                    0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L
            ));
        }

        // Biten maç sonuçlarını tara ve istatistikleri topla (Aggregate)
        for (MatchResult r : results) {
            Long homeId = r.getMatch().getHomeTeam().getId();
            Long awayId = r.getMatch().getAwayTeam().getId();

            StandingDTO home = table.get(homeId);
            StandingDTO away = table.get(awayId);

            if (home == null || away == null) continue;

            int hScore = r.getHomeScore();
            int aScore = r.getAwayScore();

            // Oynanan maç ve goller
            home.setPlayed(home.getPlayed() + 1);
            away.setPlayed(away.getPlayed() + 1);
            home.setGoalsFor(home.getGoalsFor() + hScore);
            home.setGoalsAgainst(home.getGoalsAgainst() + aScore);
            away.setGoalsFor(away.getGoalsFor() + aScore);
            away.setGoalsAgainst(away.getGoalsAgainst() + hScore);

            if (hScore > aScore) {
                // Ev sahibi galip
                home.setWon(home.getWon() + 1);
                home.setPoints(home.getPoints() + 3);
                away.setLost(away.getLost() + 1);
            } else if (hScore < aScore) {
                // Deplasman galip
                away.setWon(away.getWon() + 1);
                away.setPoints(away.getPoints() + 3);
                home.setLost(home.getLost() + 1);
            } else {
                // Beraberlik
                home.setDrawn(home.getDrawn() + 1);
                away.setDrawn(away.getDrawn() + 1);
                home.setPoints(home.getPoints() + 1);
                away.setPoints(away.getPoints() + 1);
            }
        }

        List<StandingDTO> standingList = new ArrayList<>(table.values());

        // Averaj hesapla ve sırala (Puana göre, eşitse averaja göre)
        for (StandingDTO s : standingList) {
            s.setGoalDifference(s.getGoalsFor() - s.getGoalsAgainst());
        }

        standingList.sort((a, b) -> {
            int cmp = Long.compare(b.getPoints(), a.getPoints());
            if (cmp != 0) return cmp;
            return Long.compare(b.getGoalDifference(), a.getGoalDifference());
        });

        return standingList;
    }
}