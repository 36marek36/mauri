package com.example.mauri.service;

import com.example.mauri.model.dto.create.CreateMatchScheduleDTO;
import com.example.mauri.model.dto.update.UpdateMatchScheduleDTO;
import com.example.mauri.model.dto.response.MatchScheduleDTO;

import java.util.List;

public interface MatchScheduleService {

    List<MatchScheduleDTO> getTodaySchedules();

    List<MatchScheduleDTO> getUpcomingSchedules();

    MatchScheduleDTO getMatchSchedule(String matchId);

    MatchScheduleDTO scheduleMatch(String matchId, CreateMatchScheduleDTO request);

    MatchScheduleDTO updateMatchSchedule(String matchId, UpdateMatchScheduleDTO request);

    void cancelSchedule(String matchId);

    void  cleanUpSchedules();
}
