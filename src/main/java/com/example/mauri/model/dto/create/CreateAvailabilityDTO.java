package com.example.mauri.model.dto.create;

import com.example.mauri.enums.MatchType;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateAvailabilityDTO {

    @NotNull
    MatchType matchType;

    @NotBlank
    String ownerId;

    @NotNull
    @FutureOrPresent
    LocalDate availableDate;

    @NotNull
    LocalTime startTime;

    @NotNull
    LocalTime endTime;
}

