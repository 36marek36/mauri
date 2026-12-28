package com.example.mauri.service;

import com.example.mauri.enums.MatchStatus;
import com.example.mauri.enums.MatchType;
import com.example.mauri.model.dto.request.ExcelExportDTO;

import java.util.List;

public interface MatchExportService {
    ExcelExportDTO exportMatches(
            String leagueId,
            List<MatchStatus> statuses,
            MatchType matchType
    );
    ExcelExportDTO exportSeasonMatches(String seasonId);
}
