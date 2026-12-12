package com.example.mauri.service.impl;

import com.example.mauri.enums.Court;
import com.example.mauri.enums.MatchCategory;
import com.example.mauri.enums.MatchStatus;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.model.League;
import com.example.mauri.model.Match;
import com.example.mauri.model.MatchSchedule;
import com.example.mauri.model.dto.create.CreateMatchScheduleDTO;
import com.example.mauri.model.dto.update.UpdateMatchScheduleDTO;
import com.example.mauri.model.dto.response.MatchScheduleDTO;
import com.example.mauri.repository.LeagueRepository;
import com.example.mauri.repository.MatchRepository;
import com.example.mauri.repository.MatchScheduleRepository;
import com.example.mauri.service.MatchScheduleService;
import com.example.mauri.util.ParticipantNameUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchScheduleServiceBean implements MatchScheduleService {

    private final MatchScheduleRepository matchScheduleRepository;
    private final MatchRepository matchRepository;
    private final LeagueRepository leagueRepository;


    @Override
    public List<MatchScheduleDTO> getTodaySchedules() {
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Bratislava"));
        return mapSchedules(
                matchScheduleRepository
                        .findByScheduledDateOrderByStartTimeAsc(today)
        );
    }

    @Override
    public List<MatchScheduleDTO> getUpcomingSchedules() {
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Bratislava"));
        return mapSchedules(
                matchScheduleRepository
                        .findByScheduledDateGreaterThanOrderByScheduledDateAscStartTimeAsc(today)
        );
    }

    @Override
    public MatchScheduleDTO getMatchSchedule(String matchId) {
        Optional<MatchSchedule> scheduleOptional =
                matchScheduleRepository.findByMatchId(matchId);

        if (scheduleOptional.isEmpty()) {
            return null;
        }

        MatchSchedule schedule = scheduleOptional.get();

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found with id: " + matchId));

        return mapToDTO(schedule, match);
    }

    @Override
    @Transactional
    public MatchScheduleDTO scheduleMatch(String matchId, CreateMatchScheduleDTO request) {
        // Načítanie zápasu
        Match match = getLeagueMatch(matchId);

        // Kontrola existujúceho plánovania
        if (matchScheduleRepository.findByMatchId(matchId).isPresent()) {
            throw new IllegalStateException(
                    "Match is already scheduled.");
        }

        // Kontrola dátumu
        if (request.getScheduledDate().isBefore(LocalDate.now(
                ZoneId.of("Europe/Bratislava")))) {
            throw new IllegalArgumentException(
                    "Scheduled date cannot be in the past.");
        }

        // Kontrola obsadenosti kurtu
        validateCourtAvailability(
                request.getCourt(),
                request.getScheduledDate(),
                request.getStartTime(),
                request.getEndTime(),
                null
        );

        // Vytvorenie plánovania
        MatchSchedule schedule = new MatchSchedule();

        schedule.setMatchId(matchId);
        schedule.setScheduledDate(request.getScheduledDate());
        schedule.setStartTime(request.getStartTime());
        schedule.setEndTime(request.getEndTime());
        schedule.setCourt(request.getCourt());

        MatchSchedule savedSchedule =
                matchScheduleRepository.save(schedule);

        log.info("Match '{}' scheduled for {} at {} on {}.",
                matchId,
                request.getScheduledDate(),
                request.getStartTime(),
                request.getCourt());

        return mapToDTO(savedSchedule, match);
    }

    @Override
    @Transactional
    public MatchScheduleDTO updateMatchSchedule(String matchId, UpdateMatchScheduleDTO request) {
        Match match = getLeagueMatch(matchId);

        MatchSchedule schedule = matchScheduleRepository.findByMatchId(matchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No schedule found for match: " + matchId));

        LocalDate newDate = request.getScheduledDate() != null
                ? request.getScheduledDate()
                : schedule.getScheduledDate();

        LocalTime newStartTime = request.getStartTime() != null
                ? request.getStartTime()
                : schedule.getStartTime();

        LocalTime newEndTime = request.getEndTime() != null
                ? request.getEndTime()
                : schedule.getEndTime();

        Court newCourt = request.getCourt() != null
                ? request.getCourt()
                : schedule.getCourt();

        if (newDate.isBefore(LocalDate.now(ZoneId.of("Europe/Bratislava")))) {
            throw new IllegalArgumentException(
                    "Scheduled date cannot be in the past.");
        }

        validateCourtAvailability(
                newCourt,
                newDate,
                newStartTime,
                newEndTime,
                matchId
        );

        schedule.setScheduledDate(newDate);
        schedule.setStartTime(newStartTime);
        schedule.setEndTime(newEndTime);
        schedule.setCourt(newCourt);

        MatchSchedule savedSchedule = matchScheduleRepository.save(schedule);

        log.info("Schedule updated for match '{}'.", matchId);

        return mapToDTO(savedSchedule, match);
    }

    @Override
    @Transactional
    public void cancelSchedule(String matchId) {
        MatchSchedule schedule = matchScheduleRepository.findByMatchId(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("No Match Schedule found for match with id: " + matchId));

        matchScheduleRepository.delete(schedule);
        log.info("Match schedule cancelled for match with id: {}", matchId);
    }

    @Override
    @Scheduled(cron = "0 0 0 * * *", zone = "Europe/Bratislava")
    @Transactional
    public void cleanUpSchedules() {
        log.info("Starting cleanup of expired match schedules...");

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Bratislava"));

        long deleted = matchScheduleRepository.deleteByScheduledDateLessThanEqual(today);

        log.info("Cleanup of expired match schedules completed. Deleted {} records up to date '{}'.", deleted, today);

    }

    //Pomocná metóda na kontrolu zápasu
    private Match getLeagueMatch(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("No Match found with id: " + matchId));
        if (match.getMatchCategory() != MatchCategory.LEAGUE) {
            throw new IllegalStateException("Only league matches can be scheduled.");
        }
        if (match.getStatus() != MatchStatus.CREATED) {
            throw new IllegalStateException("Only created matches can be scheduled.");
        }
        return match;
    }

    //Pomocná metóda na kontrolu obsadenosti kurtu
    private void validateCourtAvailability(
            Court court,
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            String matchId) {

        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException(
                    "End time must be after start time.");
        }

        boolean occupied = matchScheduleRepository.existsOverlappingSchedule(
                court,
                date,
                startTime,
                endTime,
                matchId
        );

        if (occupied) {
            throw new IllegalStateException(
                    "Selected court is already occupied during this time.");
        }
    }

    //Mapovanie do DTO
    private MatchScheduleDTO mapToDTO(MatchSchedule matchSchedule, Match match) {

        League league = leagueRepository.findById(match.getLeagueId())
                .orElseThrow(() -> new ResourceNotFoundException("No League found with id: " + match.getLeagueId()));


        return MatchScheduleDTO.builder()
                .id(matchSchedule.getId())
                .matchId(match.getId())
                .scheduledDate(matchSchedule.getScheduledDate())
                .startTime(matchSchedule.getStartTime())
                .endTime(matchSchedule.getEndTime())
                .court(matchSchedule.getCourt())
                .matchType(match.getMatchType())
                .leagueId(league.getId())
                .leagueName(league.getName())
                .homePlayerName(match.getHomePlayer() != null
                        ? ParticipantNameUtils.buildPlayerName(match.getHomePlayer())
                        : null)
                .awayPlayerName(match.getAwayPlayer() != null
                        ? ParticipantNameUtils.buildPlayerName(match.getAwayPlayer())
                        : null)
                .homeTeamName(match.getHomeTeam() != null
                        ? ParticipantNameUtils.buildTeamName(match.getHomeTeam())
                        : null)
                .awayTeamName(match.getAwayTeam() != null
                        ? ParticipantNameUtils.buildTeamName(match.getAwayTeam())
                        : null)
                .build();
    }

    // Pomocná metóda na mapovanie existujúcich plánovaní
    private List<MatchScheduleDTO> mapSchedules(
            List<MatchSchedule> schedules) {

        return schedules.stream()
                .map(schedule -> {

                    Match match = matchRepository.findById(schedule.getMatchId())
                            .orElse(null);

                    if (match == null) {
                        return null;
                    }

                    return mapToDTO(schedule, match);
                })
                .filter(Objects::nonNull)
                .toList();
    }

}
