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
import org.springframework.security.access.AccessDeniedException;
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
    private final UserRepository userRepository;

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
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No Match found with id: " + matchId));

        // Kontrola sezóny pri ligových zápasoch
        if (match.getMatchCategory() == MatchCategory.LEAGUE) {

            League league = leagueRepository.findById(match.getLeagueId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "No League found with id: " + match.getLeagueId()));

            Season season = league.getSeason();

            if (season.getStatus() == SeasonStatus.FINISHED) {
                throw new IllegalStateException(
                        "Sezóna je ukončená, úpravy nie sú povolené.");
            }
        }

        // Získanie aktuálneho používateľa
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        String username = authentication.getName();

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found: " + username));

        // Kontrola administrátorských oprávnení
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMIN"));

        // Získanie ID hráča, ak je používateľ prepojený s hráčom
        String playerId = user.getPlayer() != null
                ? user.getPlayer().getId()
                : null;

        // Priateľské zápasy a bežní používatelia vyžadujú hráčske konto
        if (playerId == null &&
                (!isAdmin || match.getMatchCategory() == MatchCategory.FRIENDLY)) {

            throw new AccessDeniedException(
                    "User is not associated with a player.");
        }

        // Kontrola účasti v zápase
        // Admin môže zadávať ligové výsledky aj bez účasti v zápase.
        if (!isAdmin || match.getMatchCategory() == MatchCategory.FRIENDLY) {
            validateMatchParticipant(match, playerId);
        }

        // Kontrola priateľského zápasu
        if (match.getMatchCategory() == MatchCategory.FRIENDLY) {

            if (match.getStatus().isCompleted()) {
                throw new IllegalStateException(
                        "Výsledok schváleného priateľského zápasu už nie je možné upravovať.");
            }

            if (match.getStatus() == MatchStatus.PENDING_APPROVAL) {

                // Výsledok môže upraviť ktorýkoľvek hráč
                // z tímu, ktorý ho pôvodne zadal.
                validateSubmittingTeam(match, playerId);

            } else if (match.getStatus() != MatchStatus.CREATED) {

                throw new IllegalStateException(
                        "Result of this match cannot be modified.");
            }
        }

        // Kontrola, či už bol rating vypočítaný
        boolean ratingWasCalculated = match.isRatingCalculated();

        // Obnovenie ratingov pred zápasom
        if (ratingWasCalculated) {
            restoreRatingsBeforeMatch(match);
            match.setRatingCalculated(false);
        }

        // Spracovanie výsledku
        MatchResult finalResult =
                matchResultService.processResult(match, matchResult);

        // Uloženie ID hráča, ktorý naposledy zadal alebo upravil výsledok
        // Pri adminovi bez priradeného hráča zostane submittedBy null.
        finalResult.setSubmittedBy(playerId);

        match.setResult(finalResult);

        // Určenie stavu zápasu
        if (match.getMatchCategory() == MatchCategory.FRIENDLY) {

            match.setStatus(MatchStatus.PENDING_APPROVAL);

        } else if (finalResult.getScratchedId() != null) {

            match.setStatus(MatchStatus.SCRATCHED);

        } else {

            match.setStatus(MatchStatus.FINISHED);
        }

        Match savedMatch = matchRepository.save(match);

        // Výpočet ratingu iba pri dokončených ligových zápasoch
        if (savedMatch.getMatchCategory() == MatchCategory.LEAGUE
                && savedMatch.getStatus() == MatchStatus.FINISHED
                && !savedMatch.isRatingCalculated()) {

            playerRatingService.updateRatingsAfterMatch(savedMatch.getId());
        }

        // Aktivita okamžite iba pri ligových zápasoch
        if (savedMatch.getMatchCategory() == MatchCategory.LEAGUE) {
            matchActivityService.createActivity(savedMatch.getId());
        }

        log.info("{} added/updated result for match '{}', status={}",
                username, savedMatch.getId(), savedMatch.getStatus());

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

        if (match.getMatchCategory() != MatchCategory.FRIENDLY) {
            throw new IllegalStateException(
                    "Only friendly matches can be approved.");
        }

        if (match.getStatus() != MatchStatus.PENDING_APPROVAL) {
            throw new IllegalStateException(
                    "Match is not waiting for approval.");
        }

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        String username = authentication.getName();

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found: " + username));

        if (user.getPlayer() == null) {
            throw new AccessDeniedException(
                    "User is not associated with a player.");
        }

        String currentPlayerId = user.getPlayer().getId();

        // Schváliť môže iba hráč súperovho tímu
        validateOpponentApproval(match, currentPlayerId);

        // Určenie konečného stavu
        if (match.getResult().getScratchedId() != null) {
            match.setStatus(MatchStatus.SCRATCHED);
        } else {
            match.setStatus(MatchStatus.FINISHED);
        }

        Match savedMatch = matchRepository.save(match);

        // Rating počítame iba pri normálne dokončenom zápase
        if (savedMatch.getStatus() == MatchStatus.FINISHED
                && !savedMatch.isRatingCalculated()) {

            playerRatingService.updateRatingsAfterMatch(savedMatch.getId());
        }

        matchActivityService.createActivity(savedMatch.getId());

        log.info("{} approved result for match '{}', status={}",
                username, savedMatch.getId(), savedMatch.getStatus());

        return savedMatch;
    }

    @Override
    @Transactional
    public void rejectResult(String matchId) {

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No Match found with id: " + matchId));

        if (match.getMatchCategory() != MatchCategory.FRIENDLY) {
            throw new IllegalStateException(
                    "Only friendly matches can be rejected.");
        }

        if (match.getStatus() != MatchStatus.PENDING_APPROVAL) {
            throw new IllegalStateException(
                    "Match is not waiting for approval.");
        }

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        String username = authentication.getName();

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found: " + username));

        if (user.getPlayer() == null) {
            throw new AccessDeniedException(
                    "User is not associated with a player.");
        }

        String currentPlayerId = user.getPlayer().getId();

        // Zamietnuť môže iba hráč súperovho tímu
        validateOpponentApproval(match, currentPlayerId);

        // Odstránenie nesprávneho výsledku
        match.setResult(null);

        // Vrátenie zápasu do pôvodného stavu
        match.setStatus(MatchStatus.CREATED);

        matchRepository.save(match);

        log.info("{} rejected result for match '{}'.",
                username, matchId);
    }

    @Override
    public List<MatchResponseDTO> getCreatedMatchesByLeagueId(String leagueId, MatchType matchType) {
        return matchRepository.findByLeagueIdAndStatusAndMatchTypeOrderByRoundNumberAsc(leagueId, MatchStatus.CREATED, matchType)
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

    private void validateOpponentApproval(Match match, String currentPlayerId) {

        if (match.getResult() == null) {
            throw new IllegalStateException("Match has no result.");
        }

        String submittedBy = match.getResult().getSubmittedBy();

        if (submittedBy == null) {
            throw new IllegalStateException(
                    "Cannot approve result without knowing who submitted it.");
        }

        Set<String> homePlayerIds = new HashSet<>();
        Set<String> awayPlayerIds = new HashSet<>();

        if (match.getMatchType() == MatchType.SINGLES) {

            if (match.getHomePlayer() != null) {
                homePlayerIds.add(match.getHomePlayer().getId());
            }

            if (match.getAwayPlayer() != null) {
                awayPlayerIds.add(match.getAwayPlayer().getId());
            }

        } else if (match.getMatchType() == MatchType.DOUBLES) {

            if (match.getHomeTeam() != null) {
                if (match.getHomeTeam().getPlayer1() != null) {
                    homePlayerIds.add(match.getHomeTeam().getPlayer1().getId());
                }

                if (match.getHomeTeam().getPlayer2() != null) {
                    homePlayerIds.add(match.getHomeTeam().getPlayer2().getId());
                }
            }

            if (match.getAwayTeam() != null) {
                if (match.getAwayTeam().getPlayer1() != null) {
                    awayPlayerIds.add(match.getAwayTeam().getPlayer1().getId());
                }

                if (match.getAwayTeam().getPlayer2() != null) {
                    awayPlayerIds.add(match.getAwayTeam().getPlayer2().getId());
                }
            }
        }

        // Autor výsledku musí byť účastníkom zápasu
        boolean submittedByHome = homePlayerIds.contains(submittedBy);
        boolean submittedByAway = awayPlayerIds.contains(submittedBy);

        if (submittedByHome == submittedByAway) {
            throw new IllegalStateException(
                    "Invalid result submitter for this match.");
        }

        // Aktuálny hráč musí byť v opačnom tíme
        Set<String> opponents = submittedByHome
                ? awayPlayerIds
                : homePlayerIds;

        if (!opponents.contains(currentPlayerId)) {
            throw new AccessDeniedException(
                    "Only an opponent can approve or reject this result.");
        }
    }

    private void validateMatchParticipant(Match match, String playerId) {

        boolean isParticipant = false;

        if (match.getMatchType() == MatchType.SINGLES) {

            isParticipant =
                    (match.getHomePlayer() != null
                            && match.getHomePlayer().getId().equals(playerId))
                            ||
                            (match.getAwayPlayer() != null
                                    && match.getAwayPlayer().getId().equals(playerId));

        } else if (match.getMatchType() == MatchType.DOUBLES) {

            Team homeTeam = match.getHomeTeam();
            Team awayTeam = match.getAwayTeam();

            isParticipant =
                    (homeTeam != null &&
                            ((homeTeam.getPlayer1() != null
                                    && homeTeam.getPlayer1().getId().equals(playerId))
                                    ||
                                    (homeTeam.getPlayer2() != null
                                            && homeTeam.getPlayer2().getId().equals(playerId))))
                            ||
                            (awayTeam != null &&
                                    ((awayTeam.getPlayer1() != null
                                            && awayTeam.getPlayer1().getId().equals(playerId))
                                            ||
                                            (awayTeam.getPlayer2() != null
                                                    && awayTeam.getPlayer2().getId().equals(playerId))));
        }

        if (!isParticipant) {
            throw new AccessDeniedException(
                    "Only match participants can submit a result.");
        }
    }

    private void validateSubmittingTeam(Match match, String currentPlayerId) {

        if (match.getResult() == null) {
            throw new IllegalStateException("Match has no result.");
        }

        String submittedBy = match.getResult().getSubmittedBy();

        if (submittedBy == null) {
            throw new IllegalStateException(
                    "Cannot edit result without knowing who submitted it.");
        }

        Set<String> homePlayerIds = new HashSet<>();
        Set<String> awayPlayerIds = new HashSet<>();

        if (match.getMatchType() == MatchType.SINGLES) {

            if (match.getHomePlayer() != null) {
                homePlayerIds.add(match.getHomePlayer().getId());
            }

            if (match.getAwayPlayer() != null) {
                awayPlayerIds.add(match.getAwayPlayer().getId());
            }

        } else if (match.getMatchType() == MatchType.DOUBLES) {

            if (match.getHomeTeam() != null) {
                if (match.getHomeTeam().getPlayer1() != null) {
                    homePlayerIds.add(match.getHomeTeam().getPlayer1().getId());
                }

                if (match.getHomeTeam().getPlayer2() != null) {
                    homePlayerIds.add(match.getHomeTeam().getPlayer2().getId());
                }
            }

            if (match.getAwayTeam() != null) {
                if (match.getAwayTeam().getPlayer1() != null) {
                    awayPlayerIds.add(match.getAwayTeam().getPlayer1().getId());
                }

                if (match.getAwayTeam().getPlayer2() != null) {
                    awayPlayerIds.add(match.getAwayTeam().getPlayer2().getId());
                }
            }
        }

        boolean submittedByHome = homePlayerIds.contains(submittedBy);
        boolean submittedByAway = awayPlayerIds.contains(submittedBy);

        if (submittedByHome == submittedByAway) {
            throw new IllegalStateException(
                    "Invalid result submitter for this match.");
        }

        Set<String> submittingTeam = submittedByHome
                ? homePlayerIds
                : awayPlayerIds;

        if (!submittingTeam.contains(currentPlayerId)) {
            throw new AccessDeniedException(
                    "Only players from the submitting team can edit this result.");
        }
    }

}
