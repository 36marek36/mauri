package com.example.mauri.model.dto.response;

import com.example.mauri.enums.Court;
import com.example.mauri.enums.MatchType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MatchScheduleDTO {

    private String id;

    private String matchId;

    private LocalDate scheduledDate;

    private LocalTime startTime;

    private LocalTime endTime;

    private Court court;

    private MatchType matchType;

    private String leagueId;

    private String leagueName;

    private String homePlayerName;

    private String awayPlayerName;

    private String homeTeamName;

    private String awayTeamName;
}
