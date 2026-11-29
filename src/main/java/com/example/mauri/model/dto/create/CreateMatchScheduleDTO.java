package com.example.mauri.model.dto.create;

import com.example.mauri.enums.Court;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
public class CreateMatchScheduleDTO {

    @NotNull
    private LocalDate scheduledDate;

    @NotNull
    private LocalTime startTime;

    @NotNull
    private LocalTime endTime;

    @NotNull
    private Court court;
}
