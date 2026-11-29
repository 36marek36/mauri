package com.example.mauri.model.dto.update;

import com.example.mauri.enums.Court;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
public class UpdateMatchScheduleDTO {

    private LocalDate scheduledDate;

    private LocalTime startTime;

    private LocalTime endTime;

    private Court court;
}
