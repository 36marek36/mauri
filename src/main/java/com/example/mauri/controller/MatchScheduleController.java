package com.example.mauri.controller;

import com.example.mauri.model.dto.create.CreateMatchScheduleDTO;
import com.example.mauri.model.dto.update.UpdateMatchScheduleDTO;
import com.example.mauri.model.dto.response.MatchScheduleDTO;
import com.example.mauri.service.MatchScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/rest/match-schedules")
@RequiredArgsConstructor
public class MatchScheduleController {
    private final MatchScheduleService matchScheduleService;

    @GetMapping("/today")
    public List<MatchScheduleDTO> getTodaySchedules() {
        return matchScheduleService.getTodaySchedules();
    }

    @GetMapping("/upcoming")
    public List<MatchScheduleDTO> getUpcomingSchedules() {
        return matchScheduleService.getUpcomingSchedules();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{matchId}")
    public MatchScheduleDTO getMatchSchedule(@PathVariable String matchId) {
        return matchScheduleService.getMatchSchedule(matchId);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{matchId}")
    public MatchScheduleDTO scheduleMatch(@PathVariable String matchId, @Valid @RequestBody CreateMatchScheduleDTO request) {
        return matchScheduleService.scheduleMatch(matchId, request);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{matchId}")
    public MatchScheduleDTO updateSchedule(@PathVariable String matchId, @RequestBody UpdateMatchScheduleDTO request) {
        return matchScheduleService.updateMatchSchedule(matchId, request);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{matchId}")
    public void cancelSchedule(@PathVariable String matchId) {
        matchScheduleService.cancelSchedule(matchId);
    }
}
