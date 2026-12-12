package com.example.mauri.service.impl;

import com.example.mauri.enums.MatchType;
import com.example.mauri.enums.Role;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.mapper.AvailabilityMapper;
import com.example.mauri.model.Availability;
import com.example.mauri.model.Player;
import com.example.mauri.model.Team;
import com.example.mauri.model.User;
import com.example.mauri.model.dto.create.CreateAvailabilityDTO;
import com.example.mauri.model.dto.response.AvailabilityResponseDTO;
import com.example.mauri.repository.AvailabilityRepository;
import com.example.mauri.repository.TeamRepository;
import com.example.mauri.repository.UserRepository;
import com.example.mauri.service.AvailabilityService;
import com.example.mauri.service.TeamService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AvailabilityServiceBean implements AvailabilityService {

    private final AvailabilityRepository availabilityRepository;
    private final AvailabilityMapper availabilityMapper;
    private final UserRepository userRepository;
    private final TeamService teamService;
    private final TeamRepository teamRepository;

    @Override
    public AvailabilityResponseDTO createAvailability(
            CreateAvailabilityDTO dto) {

        // Kontrola času
        if (!dto.getEndTime().isAfter(dto.getStartTime())) {
            throw new IllegalArgumentException(
                    "Koncový čas musí byť väčší ako začiatočný."
            );
        }

        // Kontrola dátumu
        if (dto.getAvailableDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException(
                    "Nie je možné vytvoriť dostupnosť v minulosti."
            );
        }

        // Overenie vlastníka a získanie overeného ownerId
        String ownerId = validateOwner(
                dto.getMatchType(),
                dto.getOwnerId()
        );

        Availability availability = Availability.builder()
                .id(UUID.randomUUID().toString())
                .matchType(dto.getMatchType())
                .ownerId(ownerId)
                .availableDate(dto.getAvailableDate())
                .startTime(dto.getStartTime())
                .endTime(dto.getEndTime())
                .build();

        Availability saved = availabilityRepository.save(availability);

        return availabilityMapper.mapToDTO(saved);
    }

    @Override
    public List<AvailabilityResponseDTO> getMyAvailability() {
        User user = getCurrentUser();

        Player player = user.getPlayer();

        if (player == null) {
            throw new AccessDeniedException("Používateľ nemá priradeného hráča.");
        }

        // Osobné dostupnosti
        List<Availability> availabilities = new ArrayList<>(availabilityRepository
                .findByOwnerIdAndAvailableDateGreaterThanEqualOrderByAvailableDateAsc(
                        player.getId(),
                        LocalDate.now())
        );

        // Tímy, v ktorých hráč figuruje
        List<Team> teams = teamRepository.findByPlayer1IdOrPlayer2Id(player.getId(), player.getId());

        // Dostupnosti všetkých tímov hráča
        for (Team team : teams) {

            List<Availability> teamAvailabilities = availabilityRepository
                    .findByOwnerIdAndAvailableDateGreaterThanEqualOrderByAvailableDateAsc(
                            team.getId(),
                            LocalDate.now()
                    );
            availabilities.addAll(teamAvailabilities);
        }

        return filterExpiredAvailability(availabilities)
                .stream()
                .sorted(Comparator
                        .comparing(Availability::getAvailableDate)
                        .thenComparing(Availability::getStartTime))
                .map(availabilityMapper::mapToDTO)
                .toList();
    }

    @Override
    public List<AvailabilityResponseDTO> getAllAvailability() {
        List<Availability> availabilities = availabilityRepository
                .findByAvailableDateGreaterThanEqualOrderByAvailableDateAsc(
                        LocalDate.now());

        return filterExpiredAvailability(availabilities)
                .stream()
                .sorted(Comparator
                        .comparing(Availability::getAvailableDate)
                        .thenComparing(Availability::getStartTime))
                .map(availabilityMapper::mapToDTO)
                .toList();
    }

    @Override
    public List<AvailabilityResponseDTO> getAllAvailabilityFromDatabase() {
        return availabilityRepository.findAll()
                .stream()
                .sorted(Comparator
                        .comparing(Availability::getAvailableDate)
                        .thenComparing(Availability::getStartTime))
                .map(availabilityMapper::mapToDTO)
                .toList();
    }

    @Override
    public void deleteAvailability(String id) {
        Availability availability = availabilityRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Dostupnosť neexistuje."));

        User user = getCurrentUser();

        // Admin môže vymazať ľubovoľnú dostupnosť
        if (!user.getRole().equals(Role.ADMIN)) {

            // Bežný používateľ môže vymazať iba svoju
            // dostupnosť alebo dostupnosť svojho tímu
            validateOwner(availability.getMatchType(), availability.getOwnerId());
        }
        availabilityRepository.delete(availability);
    }

    @Override
    @Scheduled(cron = "0 0 0 * * *", zone = "Europe/Bratislava")
    @Transactional
    public void cleanUpAvailability() {

        log.info("Starting cleanup of expired availabilities...");

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Bratislava"));

        long deleted = availabilityRepository.deleteByAvailableDateLessThan(today);

        log.info("Cleanup of expired availabilities completed. Deleted {} records before date '{}'.", deleted, today);
    }

    private String validateOwner(MatchType matchType, String ownerId) {

        User user = getCurrentUser();
        Player player = user.getPlayer();

        if (player == null) {
            throw new AccessDeniedException(
                    "Používateľ nemá priradeného hráča."
            );
        }

        if (matchType == MatchType.SINGLES) {

            if (!player.getId().equals(ownerId)) {
                throw new AccessDeniedException(
                        "Nemôžete vytvárať dostupnosť za iného hráča."
                );
            }

            return ownerId;

        } else if (matchType == MatchType.DOUBLES) {

            Team team = teamService.getTeamById(ownerId);

            boolean isMember =
                    player.getId().equals(team.getPlayer1().getId())
                            || player.getId().equals(team.getPlayer2().getId());

            if (!isMember) {
                throw new AccessDeniedException(
                        "Nie ste členom vybraného tímu."
                );
            }

            return ownerId;
        }

        throw new IllegalArgumentException("Neznámy typ zápasu.");
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Používateľ neexistuje"));
    }

    private List<Availability> filterExpiredAvailability(
            List<Availability> availabilities) {

        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();

        return availabilities.stream()
                .filter(availability -> {
                    if (availability.getAvailableDate().isAfter(today)) {
                        return true;
                    }
                    return availability.getEndTime().isAfter(now);
                })
                .toList();
    }
}
