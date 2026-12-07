package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.entity.*;
import com.sporligi.yonetimsistemi.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

    private final TeamRepository teamRepository;
    private final PlayerRepository playerRepository;
    private final VenueRepository venueRepository;
    private final TournamentRepository tournamentRepository;
    private final MatchRepository matchRepository;
    private final MatchResultRepository matchResultRepository;

    public DataInitializer(TeamRepository teamRepository,
                           PlayerRepository playerRepository,
                           VenueRepository venueRepository,
                           TournamentRepository tournamentRepository,
                           MatchRepository matchRepository,
                           MatchResultRepository matchResultRepository) {
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
        this.venueRepository = venueRepository;
        this.tournamentRepository = tournamentRepository;
        this.matchRepository = matchRepository;
        this.matchResultRepository = matchResultRepository;
    }

    @Override
    public void run(String... args) {
        if (teamRepository.count() > 0) {
            return;
        }

        // 1. Sahalar (Venues)
        Venue v1 = venueRepository.save(Venue.builder().name("Merkez Halı Saha").campusLocation("Ana Kampüs").capacity(100).build());
        Venue v2 = venueRepository.save(Venue.builder().name("Kapalı Spor Salonu").campusLocation("Batı Kampüs").capacity(500).build());

        // 2. Turnuva (Tournament)
        Tournament tournament = tournamentRepository.save(Tournament.builder()
                .name("2026 Rektörlük Bahar Futbol Turnuvası")
                .sportType("Futbol")
                .startDate(LocalDate.now().minusDays(10))
                .endDate(LocalDate.now().plusDays(20))
                .build());

        // 3. Takımlar (Teams)
        Team t1 = teamRepository.save(Team.builder().name("Mühendislik FK").facultyOrCity("Mühendislik Fakültesi").build());
        Team t2 = teamRepository.save(Team.builder().name("İktisat Spor").facultyOrCity("İİBF").build());
        Team t3 = teamRepository.save(Team.builder().name("Tıp Gücü").facultyOrCity("Tıp Fakültesi").build());
        Team t4 = teamRepository.save(Team.builder().name("Fen Kaplanları").facultyOrCity("Fen Edebiyat").build());

        // 4. Oyuncular ve Kadro (Players & TeamPlayers)
        Player p1 = playerRepository.save(Player.builder().firstName("Ahmet").lastName("Yılmaz").studentNumber("2021001").build());
        Player p2 = playerRepository.save(Player.builder().firstName("Mehmet").lastName("Kaya").studentNumber("2021002").build());

        TeamPlayer tp1 = TeamPlayer.builder().team(t1).player(p1).jerseyNumber(10).isActive(true).build();
        TeamPlayer tp2 = TeamPlayer.builder().team(t2).player(p2).jerseyNumber(9).isActive(true).build();
        t1.getTeamPlayers().add(tp1);
        t2.getTeamPlayers().add(tp2);
        teamRepository.saveAll(List.of(t1, t2));

        // 5. Maçlar ve Sonuçlar (Matches & MatchResults)
        Match m1 = matchRepository.save(Match.builder()
                .tournament(tournament)
                .homeTeam(t1)
                .awayTeam(t2)
                .venue(v1)
                .matchDate(LocalDate.now().minusDays(3))
                .matchTime(LocalTime.of(15, 0))
                .status("COMPLETED")
                .build());

        matchResultRepository.save(MatchResult.builder()
                .match(m1)
                .homeScore(3)
                .awayScore(1)
                .build());

        Match m2 = matchRepository.save(Match.builder()
                .tournament(tournament)
                .homeTeam(t3)
                .awayTeam(t4)
                .venue(v2)
                .matchDate(LocalDate.now().minusDays(2))
                .matchTime(LocalTime.of(17, 0))
                .status("COMPLETED")
                .build());

        matchResultRepository.save(MatchResult.builder()
                .match(m2)
                .homeScore(2)
                .awayScore(2)
                .build());
    }
}