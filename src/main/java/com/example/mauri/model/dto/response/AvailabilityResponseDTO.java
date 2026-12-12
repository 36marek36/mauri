package com.example.mauri.model.dto.response;

import com.example.mauri.enums.MatchType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AvailabilityResponseDTO {
    private String id;

    private MatchType matchType;

    private String ownerId;

    private String ownerName;

    private LocalDate availableDate;

    private LocalTime startTime;

    private LocalTime endTime;
}
