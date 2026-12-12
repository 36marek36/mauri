package com.example.mauri.mapper;

import com.example.mauri.enums.MatchType;
import com.example.mauri.model.Availability;
import com.example.mauri.model.Player;
import com.example.mauri.model.Team;
import com.example.mauri.model.dto.response.AvailabilityResponseDTO;
import com.example.mauri.service.PlayerService;
import com.example.mauri.service.TeamService;
import com.example.mauri.util.ParticipantNameUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AvailabilityMapper {

    private final PlayerService playerService;
    private final TeamService teamService;

    public AvailabilityResponseDTO mapToDTO(Availability availability) {

        String ownerName;

        if (availability.getMatchType() ==  MatchType.SINGLES) {
            Player player = playerService.getPlayer(availability.getOwnerId());
            ownerName = ParticipantNameUtils.buildPlayerName(player);
        }
        else {
            Team team = teamService.getTeamById(availability.getOwnerId());
            ownerName = ParticipantNameUtils.buildTeamShortName(team);
        }


        return AvailabilityResponseDTO.builder()
                .id(availability.getId())
                .matchType(availability.getMatchType())
                .ownerId(availability.getOwnerId())
                .ownerName(ownerName)
                .availableDate(availability.getAvailableDate())
                .startTime(availability.getStartTime())
                .endTime(availability.getEndTime())
                .build();
    }
}
