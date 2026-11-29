package com.example.mauri.service.impl;

import com.example.mauri.enums.*;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.mapper.MatchMapper;
import com.example.mauri.model.*;
import com.example.mauri.model.dto.create.CreateMatchDTO;
import com.example.mauri.model.dto.response.MatchResponseDTO;
import com.example.mauri.repository.*;
import com.example.mauri.service.*;
import jakarta.transaction.Transactional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchServiceBean implements MatchService {

    private final MatchRepository matchRepository;
    private final TeamRepository teamRepository;
    private final PlayerRepository playerRepository;
    private final LeagueRepository leagueRepository;
    private final RoundRobinPlayersService roundRobinPlayersService;
    private final RoundRobinTeamsService roundRobinTeamsService;
    private final SeasonRepository seasonRepository;
    private final MatchResultService matchResultService;
    private final MatchMapper matchMapper;
    private final MatchActivityService matchActivityService;
    private final MatchActivityRepository matchActivityRepository;
    private final PlayerRatingRepository playerRatingRepository;
    private final PlayerRatingService playerRatingService;

    @Override
    public List<MatchResponseDTO> getMatches() {
        List<Match> matches = matchRepository.findAll();
        return matches.stream()
                .map(matchMapper::mapMatchToDTO)
                .toList();
    }

    @Override
    public MatchResponseDTO getMatch(@NonNull String id) {
        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("No Match found with id: " + id));
        return matchMapper.mapMatchToDTO(match);
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    @Override
    public MatchResponseDTO createMatch(CreateMatchDTO createMatchDTO) {
        Match match = Match.builder()
                .id(UUID.randomUUID().toString())
                .matchType(createMatchDTO.getMatchType())
                .matchCategory(MatchCategory.FRIENDLY)
                .leagueId(createMatchDTO.getLeagueId())
                .build();

        switch (createMatchDTO.getMatchType()) {
            case SINGLES -> {
                match.setHomePlayer(playerRepository.findById(createMatchDTO.getPlayer1Id())
                        .orElseThrow(() -> new ResourceNotFoundException("No Player found with id: " + createMatchDTO.getPlayer1Id())));
                match.setAwayPlayer(playerRepository.findById(createMatchDTO.getPlayer2Id())
                        .orElseThrow(() -> new ResourceNotFoundException("No Player found with id: " + createMatchDTO.getPlayer2Id())));
            }
            case DOUBLES -> {
                match.setHomeTeam(teamRepository.findById(createMatchDTO.getTeam1Id())
                        .orElseThrow(() -> new ResourceNotFoundException("No Team found with id: " + createMatchDTO.getTeam1Id())));
                match.setAwayTeam(teamRepository.findById(createMatchDTO.getTeam2Id())
                        .orElseThrow(() -> new ResourceNotFoundException("No Team found with id: " + createMatchDTO.getTeam2Id())));
            }
            default -> throw new IllegalArgumentException("Unsupported MatchType: " + createMatchDTO.getMatchType());
        }
        match = matchRepository.save(match);
        return matchMapper.mapMatchToDTO(match);
    }

    @Override
    public void deleteMatch(@NonNull String id) {
        if (!matchRepository.existsById(id)) {
            throw new ResourceNotFoundException("No Match found with id: " + id);
        }
        matchRepository.deleteById(id);
    }

    @Override
    @Transactional
    public Match addResult(String matchId, MatchResult matchResult) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("No Match found with id: " + matchId));

        // Kontrola sezóny pri ligových zápasoch
        if (match.getMatchCategory() == MatchCategory.LEAGUE) {
            League league = leagueRepository.findById(match.getLeagueId())
                    .orElseThrow(() -> new ResourceNotFoundException("No League found with id: " + match.getLeagueId()));

            Season season = league.getSeason();

            if (season.getStatus() == SeasonStatus.FINISHED) {
                throw new IllegalStateException("Sezóna je ukončená, úpravy nie sú povolené.");
            }
        }

        if (match.getMatchCategory() == MatchCategory.FRIENDLY
                && match.getStatus().isCompleted()) {

            throw new IllegalStateException(
                    "Výsledok schváleného priateľského zápasu už nie je možné upravovať."
            );
        }

        boolean ratingWasCalculated = match.isRatingCalculated();

        // Ak už bol rating vypočítaný,
        // vrátime hráčov na stav pred týmto zápasom.
        if (ratingWasCalculated) {
            restoreRatingsBeforeMatch(match);
            match.setRatingCalculated(false);
        }

        // Spracovanie výsledku
        MatchResult finalResult = matchResultService.processResult(match, matchResult);
        match.setResult(finalResult);

        // Určenie stavu zápasu
        // FRIENDLY zápasy čakajú na schválenie
        if (match.getMatchCategory() == MatchCategory.FRIENDLY) {
            match.setStatus(MatchStatus.PENDING_APPROVAL);
        } else if (finalResult.getScratchedId() != null) {
            match.setStatus(MatchStatus.SCRATCHED);
        } else {
            match.setStatus(MatchStatus.FINISHED);
        }

        Match savedMatch = matchRepository.save(match);

        // Rating vypočítame iba pre dokončený zápas.
        if (savedMatch.getStatus() == MatchStatus.FINISHED) {
            playerRatingService.updateRatingsAfterMatch(savedMatch.getId());
        }

        // Aktivitu vytvoríme okamžite iba pri ligových zápasoch.
        // Priateľské zápasy čakajú na schválenie.
        if (savedMatch.getMatchCategory() == MatchCategory.LEAGUE) {
            matchActivityService.createActivity(savedMatch.getId());
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String username = authentication.getName();

        log.info("{} added/updated result for match '{}', status={}", username, savedMatch.getId(), savedMatch.getStatus());

        return savedMatch;
    }

    @Override
    @Transactional
    public List<MatchResponseDTO> generateMatchesForLeague(String leagueId) {
//        log.info("Začiatok generovania zápasov pre ligu s ID: {}", leagueId);

        League league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new ResourceNotFoundException("No League found with id: " + leagueId));

        if (matchRepository.existsByLeagueId(leagueId)) {
            throw new IllegalStateException("Zápasy pre ligu '" + league.getName() + "' už existujú!");
        }

        MatchType type = league.getLeagueType();
        List<Match> matches;

        switch (type) {
            case SINGLES -> {
                List<Player> players = league.getPlayers();
                if (players.size() < 2) {
                    throw new IllegalStateException("Liga '" + league.getName() + "' musí obsahovať aspoň 2 hráčov.");
                }
                matches = roundRobinPlayersService.generateMatches(new ArrayList<>(players), leagueId, type);
            }
            case DOUBLES -> {
                List<Team> teams = league.getTeams();
                if (teams.size() < 2) {
                    throw new IllegalStateException("Liga '" + league.getName() + "' musí obsahovať aspoň 2 tímy.");
                }
                matches = roundRobinTeamsService.generateMatches(new ArrayList<>(teams), leagueId, type);
            }
            default -> throw new UnsupportedOperationException("Nepodporovaný typ zápasu: " + type);
        }

        matches.forEach(match -> match.setMatchCategory(MatchCategory.LEAGUE));

        matchRepository.saveAll(matches);

        league.setStatus(LeagueStatus.ACTIVE);
        leagueRepository.save(league);

        log.info("Úspešne vygenerovaných {} zápasov pre ligu '{}'", matches.size(), league.getName());

        return matches.stream()
                .map(matchMapper::mapMatchToDTO)
                .toList();
    }

    @Override
    public Map<Integer, List<MatchResponseDTO>> getMatchesGroupedByRound(String leagueId) {
        List<Match> matches = matchRepository.findByLeagueId(leagueId);

        return matches.stream()
                .map(matchMapper::mapMatchToDTO) // najprv mapuješ na DTO
                .collect(Collectors.groupingBy(MatchResponseDTO::getRoundNumber)); // potom group-by
    }

    @Transactional
    @Override
    public void cancelResult(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No Match found with id: " + matchId));

        // Obnovenie ratingov podľa typu zápasu
        if (match.isRatingCalculated()) {
            restoreRatingsBeforeMatch(match);
            match.setRatingCalculated(false);
        }

        // Zrušenie výsledku
        match.setStatus(MatchStatus.CREATED);
        match.setResult(null);
        match.setRatingCalculated(false);

        // Vymazanie pôvodných ratingov dvojhry
        match.setHomePlayerRatingBefore(null);
        match.setAwayPlayerRatingBefore(null);

        // Vymazanie pôvodných double ratingov štvorhry
        match.setHomeTeamPlayer1DoubleRatingBefore(null);
        match.setHomeTeamPlayer2DoubleRatingBefore(null);
        match.setAwayTeamPlayer1DoubleRatingBefore(null);
        match.setAwayTeamPlayer2DoubleRatingBefore(null);

        matchRepository.save(match);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        String username = authentication.getName();

        log.info("{} cancelled result for match '{}'", username, match.getId());

        matchActivityRepository.deleteByMatchId(matchId);
    }

    @Override
    public List<MatchResponseDTO> getMatchesForPlayerInActiveSeason(String playerId, MatchStatus status) {
        List<String> leagueIds = getActiveSeasonLeagueIds();
        if (leagueIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<Match> matches = matchRepository.findByPlayerStatusAndLeagueIds(playerId, status, leagueIds);
        return matches.stream()
                .map(matchMapper::mapMatchToDTO)
                .toList();
    }

    @Override
    public List<MatchResponseDTO> getMatchesForTeamInActiveSeason(String teamId, MatchStatus status) {
        List<String> leagueIds = getActiveSeasonLeagueIds();
        if (leagueIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<Match> matches = matchRepository.findByTeamStatusAndLeagueIds(teamId, status, leagueIds);
        return matches.stream()
                .map(matchMapper::mapMatchToDTO)
                .toList();
    }

    @Transactional
    @Override
    public void recalculateLeague(String leagueId) {
        List<Match> matches = matchRepository.findByLeagueId(leagueId);
        for (Match match : matches) {
            if (match.getStatus() != MatchStatus.FINISHED) {
                continue;
            }
            MatchResult result = match.getResult();
            if (result == null) {
                continue;
            }
            matchResultService.recalculate(match, result);
        }
        matchRepository.saveAll(matches);
    }

    @Override
    public int migrateMatchCategory() {
        List<Match> matches =
                matchRepository.findByMatchCategoryIsNullAndLeagueIdIsNotNull();

        matches.forEach(match ->
                match.setMatchCategory(MatchCategory.LEAGUE)
        );

        matchRepository.saveAll(matches);

        return matches.size();
    }

    @Override
    public Page<MatchResponseDTO> getFriendlyMatches(MatchType matchType, int page, int size) {

        Pageable pageable = PageRequest.of(page, size);

        return matchRepository
                .findByMatchCategoryAndMatchTypeOrderByCreatedAtDesc(MatchCategory.FRIENDLY, matchType, pageable)
                .map(matchMapper::mapMatchToDTO);
    }

    @Override
    @Transactional
    public Match approveResult(String matchId) {

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No Match found with id: " + matchId));

        if (match.getStatus() != MatchStatus.PENDING_APPROVAL) {
            throw new IllegalStateException(
                    "Match is not waiting for approval.");
        }

        if (match.getResult() == null) {
            throw new IllegalStateException(
                    "Match has no result.");
        }

        // Skrečovaný zápas nepotrebuje výpočet ratingu
        if (match.getResult().getScratchedId() != null) {
            match.setStatus(MatchStatus.SCRATCHED);
        } else {
            match.setStatus(MatchStatus.FINISHED);
        }

        Match savedMatch = matchRepository.save(match);

        if (savedMatch.getStatus() == MatchStatus.FINISHED
                && !savedMatch.isRatingCalculated()) {

            playerRatingService.updateRatingsAfterMatch(savedMatch.getId());
        }

        matchActivityService.createActivity(savedMatch.getId());

        log.info("Result approved for match '{}', status={}",
                savedMatch.getId(), savedMatch.getStatus());

        return savedMatch;
    }

    @Override
    @Transactional
    public void rejectResult(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No Match found with id: " + matchId));

        if (match.getStatus() != MatchStatus.PENDING_APPROVAL) {
            throw new IllegalStateException(
                    "Match is not waiting for approval.");
        }

        deleteMatch(matchId);

        log.info("Result rejected and match '{}' deleted.", matchId);

    }

    @Override
    public List<MatchResponseDTO> getCreatedMatchesByLeagueId(String leagueId, MatchType matchType) {
        return matchRepository.findByLeagueIdAndStatusAndMatchTypeOrderByRoundNumberAsc(leagueId,MatchStatus.CREATED, matchType)
                .stream()
                .map(matchMapper::mapMatchToDTO)
                .collect(Collectors.toList());
    }

    private List<String> getActiveSeasonLeagueIds() {
        Season activeSeason = seasonRepository.findByStatus(SeasonStatus.ACTIVE).orElse(null);

        if (activeSeason == null) {
            return new ArrayList<>();
        }

        List<String> leagueIds = new ArrayList<>();
        for (League league : activeSeason.getLeagues()) {
            leagueIds.add(league.getId());
        }
        return leagueIds;
    }

    private void restoreRatingsBeforeMatch(Match match) {
        if (match.getMatchType() == MatchType.SINGLES) {
            restoreSingleRatingsBeforeMatch(match);
        } else if (match.getMatchType() == MatchType.DOUBLES) {
            restoreDoubleRatingsBeforeMatch(match);
        } else {
            throw new IllegalArgumentException(
                    "Nepodporovaný typ zápasu: " + match.getMatchType()
            );
        }
    }

    private void restoreSingleRatingsBeforeMatch(Match match) {

        if (match.getHomePlayerRatingBefore() == null || match.getAwayPlayerRatingBefore() == null) {
            throw new IllegalStateException("Zápas nemá uložené ratingy hráčov pred zápasom.");
        }

        Player homePlayer = match.getHomePlayer();
        Player awayPlayer = match.getAwayPlayer();

        if (homePlayer == null || awayPlayer == null) {
            throw new IllegalStateException("Zápas nemá oboch hráčov.");
        }

        PlayerRating homePlayerRating = getPlayerRating(homePlayer.getId());

        PlayerRating awayPlayerRating = getPlayerRating(awayPlayer.getId());

        homePlayerRating.setRating(match.getHomePlayerRatingBefore());
        homePlayerRating.setRatingChange(0);

        awayPlayerRating.setRating(match.getAwayPlayerRatingBefore());
        awayPlayerRating.setRatingChange(0);

        playerRatingRepository.save(homePlayerRating);
        playerRatingRepository.save(awayPlayerRating);
    }

    private void restoreDoubleRatingsBeforeMatch(Match match) {

        if (match.getHomeTeamPlayer1DoubleRatingBefore() == null
                || match.getHomeTeamPlayer2DoubleRatingBefore() == null
                || match.getAwayTeamPlayer1DoubleRatingBefore() == null
                || match.getAwayTeamPlayer2DoubleRatingBefore() == null) {
            throw new IllegalStateException(
                    "Zápas nemá uložené double ratingy hráčov pred zápasom.");
        }

        Team homeTeam = match.getHomeTeam();
        Team awayTeam = match.getAwayTeam();

        if (homeTeam == null || awayTeam == null
                || homeTeam.getPlayer1() == null
                || homeTeam.getPlayer2() == null
                || awayTeam.getPlayer1() == null
                || awayTeam.getPlayer2() == null) {
            throw new IllegalStateException(
                    "Doubles zápas nemá všetkých štyroch hráčov.");
        }

        PlayerRating homePlayer1Rating = getPlayerRating(
                homeTeam.getPlayer1().getId());

        PlayerRating homePlayer2Rating = getPlayerRating(
                homeTeam.getPlayer2().getId());

        PlayerRating awayPlayer1Rating = getPlayerRating(
                awayTeam.getPlayer1().getId());

        PlayerRating awayPlayer2Rating = getPlayerRating(
                awayTeam.getPlayer2().getId());

        homePlayer1Rating.setDoubleRating(
                match.getHomeTeamPlayer1DoubleRatingBefore());
        homePlayer1Rating.setDoubleRatingChange(0);

        homePlayer2Rating.setDoubleRating(
                match.getHomeTeamPlayer2DoubleRatingBefore());
        homePlayer2Rating.setDoubleRatingChange(0);

        awayPlayer1Rating.setDoubleRating(
                match.getAwayTeamPlayer1DoubleRatingBefore());
        awayPlayer1Rating.setDoubleRatingChange(0);

        awayPlayer2Rating.setDoubleRating(
                match.getAwayTeamPlayer2DoubleRatingBefore());
        awayPlayer2Rating.setDoubleRatingChange(0);

        playerRatingRepository.save(homePlayer1Rating);
        playerRatingRepository.save(homePlayer2Rating);
        playerRatingRepository.save(awayPlayer1Rating);
        playerRatingRepository.save(awayPlayer2Rating);
    }

    private PlayerRating getPlayerRating(String playerId) {
        return playerRatingRepository.findByPlayerId(playerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Rating hráča neexistuje: " + playerId));
    }

}
