package com.example.mauri.service.impl;

import com.example.mauri.enums.MatchStatus;
import com.example.mauri.enums.MatchType;
import com.example.mauri.exception.ExcelExportException;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.model.*;
import com.example.mauri.model.dto.request.ExcelExportDTO;
import com.example.mauri.repository.*;
import com.example.mauri.service.MatchExportService;
import com.example.mauri.util.ParticipantNameUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.*;

import java.awt.Color;

import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchExportServiceBean implements MatchExportService {

    private final MatchRepository matchRepository;
    private final VolleyMatchRepository volleyMatchRepository;
    private final LeagueRepository leagueRepository;
    private final VolleyLeagueRepository volleyLeagueRepository;
    private final SeasonRepository seasonRepository;


    // =====================================================
    // EXPORT SINGLE LEAGUE
    // =====================================================

    @Override
    @Transactional
    public ExcelExportDTO exportMatches(
            String leagueId,
            List<MatchStatus> statuses,
            MatchType matchType
    ) {
        League league = leagueRepository.findById(leagueId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Liga nebola nájdená.")
                );

        List<Match> matches =
                matchRepository.findByLeagueIdAndStatusInAndMatchTypeOrderByRoundNumberAsc(
                        leagueId,
                        statuses,
                        matchType
                );

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle roundHeaderStyle = createRoundHeaderStyle(workbook);

            createLeagueSheet(
                    workbook,
                    league,
                    matches,
                    headerStyle,
                    roundHeaderStyle,
                    null
            );

            workbook.write(output);

            String fileName = "Tenisova_liga_"
                    + createSafeFileName(league.getName())
                    + ".xlsx";

            log.info(
                    "Excel export vytvorený: liga='{}', status='{}', matches={}, fileName='{}'",
                    league.getName(),
                    statuses,
                    matches.size(),
                    fileName
            );

            return new ExcelExportDTO(fileName, output.toByteArray());

        } catch (IOException e) {
            throw new ExcelExportException(
                    "Nepodarilo sa vytvoriť Excel súbor.",
                    e
            );
        }
    }

    // =====================================================
    // EXPORT WHOLE SEASON
    // =====================================================

    @Override
    @Transactional
    public ExcelExportDTO exportSeasonMatches(String seasonId) {

        Season season = seasonRepository.findById(seasonId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Sezóna nebola nájdená.")
                );

        List<League> leagues =
                leagueRepository.findAllBySeasonId(seasonId);

        Set<String> leagueIds = leagues.stream()
                .map(League::getId)
                .collect(Collectors.toSet());

        List<Match> allMatches = leagueIds.isEmpty()
                ? List.of()
                : matchRepository.findByLeagueIdIn(leagueIds);

        Map<String, List<Match>> matchesByLeague =
                allMatches.stream()
                        .collect(Collectors.groupingBy(Match::getLeagueId));

        List<VolleyLeague> volleyLeagues =
                volleyLeagueRepository.findAllBySeason_Id(seasonId);

        Set<String> volleyLeagueIds = volleyLeagues.stream()
                .map(VolleyLeague::getId)
                .collect(Collectors.toSet());

        List<VolleyMatch> allVolleyMatches = volleyLeagueIds.isEmpty()
                ? List.of()
                : volleyMatchRepository.findByVolleyLeagueIdIn(volleyLeagueIds);

        Map<String, List<VolleyMatch>> volleyMatchesByLeague =
                allVolleyMatches.stream()
                        .collect(Collectors.groupingBy(VolleyMatch::getVolleyLeagueId));

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle roundHeaderStyle = createRoundHeaderStyle(workbook);

            Set<String> usedSheetNames = new HashSet<>();

            if (leagues.isEmpty() && volleyLeagues.isEmpty()) {
                Sheet sheet = workbook.createSheet("Bez líg");
                sheet.createRow(0).createCell(0)
                        .setCellValue("Sezóna neobsahuje žiadne ligy.");
            }

            for (League league : leagues) {

                List<Match> matches = new ArrayList<>(
                        matchesByLeague.getOrDefault(
                                league.getId(),
                                Collections.emptyList()
                        )
                );

                matches.sort(
                        Comparator.comparing(
                                Match::getRoundNumber,
                                Comparator.nullsLast(Comparator.naturalOrder())
                        )
                );

                String leagueType = league.getLeagueType() == MatchType.SINGLES
                        ? "Dvojhra"
                        : "Štvorhra";

                String sheetName = createUniqueSheetName(
                        leagueType + " - " + league.getName(),
                        usedSheetNames
                );

                createLeagueSheet(
                        workbook,
                        league,
                        matches,
                        headerStyle,
                        roundHeaderStyle,
                        sheetName
                );
            }

            for (VolleyLeague league : volleyLeagues) {

                List<VolleyMatch> matches = new ArrayList<>(
                        volleyMatchesByLeague.getOrDefault(
                                league.getId(),
                                Collections.emptyList()
                        )
                );

                matches.sort(
                        Comparator.comparing(
                                VolleyMatch::getRoundNumber,
                                Comparator.nullsLast(Comparator.naturalOrder())
                        )
                );

                String sheetName = createUniqueSheetName(
                        "Volejbal - " + league.getName(),
                        usedSheetNames
                );

                createVolleyLeagueSheet(
                        workbook,
                        league,
                        matches,
                        headerStyle,
                        roundHeaderStyle,
                        sheetName
                );
            }

            workbook.write(output);

            String fileName = "Sportova_sezona_" + season.getYear() + ".xlsx";

            log.info(
                    "Excel export sezóny vytvorený: year={}, tennisLeagues={}, tennisMatches={}, volleyballLeagues={}, volleyballMatches={}, fileName='{}'",
                    season.getYear(),
                    leagues.size(),
                    allMatches.size(),
                    volleyLeagues.size(),
                    allVolleyMatches.size(),
                    fileName
            );

            return new ExcelExportDTO(
                    fileName,
                    output.toByteArray()
            );

        } catch (IOException e) {
            throw new ExcelExportException(
                    "Nepodarilo sa vytvoriť Excel súbor sezóny.",
                    e
            );
        }
    }

// =====================================================
// CREATE LEAGUE SHEET
// =====================================================

    private void createLeagueSheet(
            Workbook workbook,
            League league,
            List<Match> matches,
            CellStyle headerStyle,
            CellStyle roundHeaderStyle,
            String sheetName
    ) {

        if (sheetName == null) {
            sheetName = WorkbookUtil.createSafeSheetName(
                    league.getName()
            );
        }

        Sheet sheet = workbook.createSheet(sheetName);

        // =================================================
        // STYLES
        // =================================================

        CellStyle titleStyle = createTitleStyle(workbook);
        CellStyle subtitleStyle = createSubtitleStyle(workbook);

        CellStyle evenRowStyle = createMatchRowStyle(workbook, false);
        CellStyle oddRowStyle = createMatchRowStyle(workbook, true);

        CellStyle evenResultStyle = createResultStyle(workbook, false);
        CellStyle oddResultStyle = createResultStyle(workbook, true);

        CellStyle evenStatusStyle = createStatusStyle(workbook, false);
        CellStyle oddStatusStyle = createStatusStyle(workbook, true);

        CellStyle evenWinnerStyle = createWinnerStyle(workbook, evenRowStyle);
        CellStyle oddWinnerStyle = createWinnerStyle(workbook, oddRowStyle);

        String[] columns = {
                "Domáci",
                "Hostia",
                "Výsledok",
                "Stav"
        };

        int rowIndex = 0;

        // =================================================
        // MAIN TITLE
        // =================================================

        Row titleRow = sheet.createRow(rowIndex++);
        titleRow.setHeightInPoints(42);

        for (int i = 0; i < columns.length; i++) {
            Cell cell = titleRow.createCell(i);

            cell.setCellStyle(titleStyle);

            if (i == 0) {
                cell.setCellValue("🎾 TENISOVÁ LIGA");
            }
        }

        sheet.addMergedRegion(
                new CellRangeAddress(
                        titleRow.getRowNum(),
                        titleRow.getRowNum(),
                        0,
                        columns.length - 1
                )
        );

        // =================================================
        // SUBTITLE
        // =================================================

        Row subtitleRow = sheet.createRow(rowIndex++);
        subtitleRow.setHeightInPoints(30);

        String leagueType = league.getLeagueType() == MatchType.SINGLES
                ? "Dvojhra"
                : "Štvorhra";

        String leagueTitle = leagueType + " - " + league.getName();

        if (league.getSeason() != null
                && league.getSeason().getYear() != null) {

            leagueTitle += "  |  SEZÓNA "
                    + league.getSeason().getYear();
        }

        for (int i = 0; i < columns.length; i++) {

            Cell cell = subtitleRow.createCell(i);

            cell.setCellStyle(subtitleStyle);

            if (i == 0) {
                cell.setCellValue(leagueTitle);
            }
        }

        sheet.addMergedRegion(
                new CellRangeAddress(
                        subtitleRow.getRowNum(),
                        subtitleRow.getRowNum(),
                        0,
                        columns.length - 1
                )
        );

        // Prázdny priestor medzi titulkom a zápasmi
        rowIndex++;

        // =================================================
        // EMPTY LEAGUE
        // =================================================

        if (matches.isEmpty()) {

            Row emptyRow = sheet.createRow(rowIndex++);
            emptyRow.setHeightInPoints(30);

            for (int i = 0; i < columns.length; i++) {

                Cell cell = emptyRow.createCell(i);

                cell.setCellStyle(subtitleStyle);

                if (i == 0) {
                    cell.setCellValue("Zatiaľ neboli naplánované žiadne zápasy.");
                }
            }

            sheet.addMergedRegion(
                    new CellRangeAddress(
                            emptyRow.getRowNum(),
                            emptyRow.getRowNum(),
                            0,
                            columns.length - 1
                    )
            );

        } else {

            // =================================================
            // MATCH DATA
            // =================================================

            Integer currentRound = null;
            int matchCounter = 0;

            for (Match match : matches) {

                // =============================================
                // NEW ROUND
                // =============================================

                if (!Objects.equals(currentRound, match.getRoundNumber())) {

                    currentRound = match.getRoundNumber();

                    // Round title
                    Row roundRow = sheet.createRow(rowIndex++);
                    roundRow.setHeightInPoints(30);

                    for (int i = 0; i < columns.length; i++) {

                        Cell cell = roundRow.createCell(i);
                        cell.setCellStyle(roundHeaderStyle);

                        if (i == 0) {

                            cell.setCellValue(
                                    currentRound != null
                                            ? "KOLO " + currentRound
                                            : "ZÁPASY BEZ KOLA"
                            );
                        }
                    }

                    sheet.addMergedRegion(
                            new CellRangeAddress(
                                    roundRow.getRowNum(),
                                    roundRow.getRowNum(),
                                    0,
                                    columns.length - 1
                            )
                    );

                    // =========================================
                    // TABLE HEADER
                    // =========================================

                    Row header = sheet.createRow(rowIndex++);
                    header.setHeightInPoints(28);

                    for (int i = 0; i < columns.length; i++) {

                        Cell cell = header.createCell(i);
                        cell.setCellValue(columns[i]);
                        cell.setCellStyle(headerStyle);
                    }

                    matchCounter = 0;
                }

                // =============================================
                // MATCH ROW
                // =============================================

                Row row = sheet.createRow(rowIndex++);
                row.setHeightInPoints(27);

                boolean alternate = matchCounter % 2 != 0;

                CellStyle rowStyle = alternate
                        ? oddRowStyle
                        : evenRowStyle;

                CellStyle resultStyle = alternate
                        ? oddResultStyle
                        : evenResultStyle;

                CellStyle statusStyle = alternate
                        ? oddStatusStyle
                        : evenStatusStyle;

                // =============================================
                // HOME
                // =============================================

                Cell homeCell = row.createCell(0);

                homeCell.setCellValue(
                        getParticipantName(
                                match.getHomePlayer(),
                                match.getHomeTeam()
                        )
                );

                homeCell.setCellStyle(rowStyle);

                // =============================================
                // AWAY
                // =============================================

                Cell awayCell = row.createCell(1);

                awayCell.setCellValue(
                        getParticipantName(
                                match.getAwayPlayer(),
                                match.getAwayTeam()
                        )
                );

                awayCell.setCellStyle(rowStyle);

                // =============================================
                // WINNER HIGHLIGHT
                // =============================================

                if (match.getResult() != null
                        && match.getResult().getWinnerId() != null) {

                    String winnerId = match.getResult().getWinnerId();

                    boolean homeWinner =
                            (match.getHomePlayer() != null
                                    && winnerId.equals(
                                    match.getHomePlayer().getId()
                            ))
                                    ||
                                    (match.getHomeTeam() != null
                                            && winnerId.equals(
                                            match.getHomeTeam().getId()
                                    ));

                    boolean awayWinner =
                            (match.getAwayPlayer() != null
                                    && winnerId.equals(
                                    match.getAwayPlayer().getId()
                            ))
                                    ||
                                    (match.getAwayTeam() != null
                                            && winnerId.equals(
                                            match.getAwayTeam().getId()
                                    ));

                    CellStyle winnerStyle = alternate
                            ? oddWinnerStyle
                            : evenWinnerStyle;

                    if (homeWinner) {
                        homeCell.setCellStyle(winnerStyle);
                    } else if (awayWinner) {
                        awayCell.setCellStyle(winnerStyle);
                    }
                }

                // =============================================
                // RESULT
                // =============================================

                Cell resultCell = row.createCell(2);

                resultCell.setCellValue(
                        getResult(match.getResult())
                );

                resultCell.setCellStyle(resultStyle);

                // =============================================
                // STATUS
                // =============================================

                Cell statusCell = row.createCell(3);

                statusCell.setCellValue(
                        enumValue(match.getStatus())
                );

                statusCell.setCellStyle(statusStyle);

                matchCounter++;
            }
        }


        // =================================================
        // COLUMN WIDTH
        // =================================================

        configureColumnWidths(sheet, 40, 40, 20, 17);

        configureSheet(
                workbook,
                sheet,
                columns.length,
                rowIndex - 1
        );
    }

    private void createVolleyLeagueSheet(
            Workbook workbook,
            VolleyLeague league,
            List<VolleyMatch> matches,
            CellStyle headerStyle,
            CellStyle roundHeaderStyle,
            String sheetName
    ) {

        Sheet sheet = workbook.createSheet(sheetName);

        // Styles
        CellStyle titleStyle = createTitleStyle(workbook);
        CellStyle subtitleStyle = createSubtitleStyle(workbook);

        CellStyle evenRowStyle = createMatchRowStyle(workbook, false);
        CellStyle oddRowStyle = createMatchRowStyle(workbook, true);

        CellStyle evenResultStyle = createResultStyle(workbook, false);
        CellStyle oddResultStyle = createResultStyle(workbook, true);

        CellStyle evenStatusStyle = createStatusStyle(workbook, false);
        CellStyle oddStatusStyle = createStatusStyle(workbook, true);

        CellStyle evenWinnerStyle = createWinnerStyle(workbook, evenRowStyle);
        CellStyle oddWinnerStyle = createWinnerStyle(workbook, oddRowStyle);

        String[] columns = {
                "Domáci tím",
                "Hostia",
                "Výsledok",
                "Stav"
        };

        int rowIndex = 0;

        // =================================================
        // TITLE
        // =================================================

        Row titleRow = sheet.createRow(rowIndex++);
        titleRow.setHeightInPoints(42);

        Cell titleCell = titleRow.createCell(0);
        titleCell.setCellValue("🏐 VOLEJBALOVÁ LIGA");
        titleCell.setCellStyle(titleStyle);

        sheet.addMergedRegion(
                new CellRangeAddress(
                        titleRow.getRowNum(),
                        titleRow.getRowNum(),
                        0,
                        columns.length - 1
                )
        );

        // =================================================
        // SUBTITLE
        // =================================================

        Row subtitleRow = sheet.createRow(rowIndex++);
        subtitleRow.setHeightInPoints(30);

        Cell subtitleCell = subtitleRow.createCell(0);

        String leagueTitle = league.getName();

        if (league.getSeason() != null
                && league.getSeason().getYear() != null) {
            leagueTitle += "  |  SEZÓNA " + league.getSeason().getYear();
        }

        subtitleCell.setCellValue(leagueTitle);
        subtitleCell.setCellStyle(subtitleStyle);

        sheet.addMergedRegion(
                new CellRangeAddress(
                        subtitleRow.getRowNum(),
                        subtitleRow.getRowNum(),
                        0,
                        columns.length - 1
                )
        );

        rowIndex++;

        // =================================================
        // EMPTY LEAGUE
        // =================================================

        if (matches.isEmpty()) {

            Row emptyRow = sheet.createRow(rowIndex++);
            emptyRow.setHeightInPoints(30);

            for (int i = 0; i < columns.length; i++) {

                Cell cell = emptyRow.createCell(i);

                cell.setCellStyle(subtitleStyle);

                if (i == 0) {
                    cell.setCellValue(
                            "Zatiaľ neboli naplánované žiadne zápasy."
                    );
                }
            }

            sheet.addMergedRegion(
                    new CellRangeAddress(
                            emptyRow.getRowNum(),
                            emptyRow.getRowNum(),
                            0,
                            columns.length - 1
                    )
            );

        } else {

            // =================================================
            // MATCH DATA
            // =================================================

            Integer currentRound = null;
            int matchCounter = 0;

            for (VolleyMatch match : matches) {

                if (!Objects.equals(currentRound, match.getRoundNumber())) {

                    currentRound = match.getRoundNumber();

                    // Round title
                    Row roundRow = sheet.createRow(rowIndex++);
                    roundRow.setHeightInPoints(25);

                    Cell roundCell = roundRow.createCell(0);

                    roundCell.setCellValue(
                            currentRound != null
                                    ? currentRound + ". KOLO"
                                    : "BEZ KOLA"
                    );

                    roundCell.setCellStyle(roundHeaderStyle);

                    sheet.addMergedRegion(
                            new CellRangeAddress(
                                    roundRow.getRowNum(),
                                    roundRow.getRowNum(),
                                    0,
                                    columns.length - 1
                            )
                    );

                    // Table header
                    Row header = sheet.createRow(rowIndex++);
                    header.setHeightInPoints(23);

                    for (int i = 0; i < columns.length; i++) {
                        Cell cell = header.createCell(i);
                        cell.setCellValue(columns[i]);
                        cell.setCellStyle(headerStyle);
                    }

                    matchCounter = 0;
                }

                // Match row
                Row row = sheet.createRow(rowIndex++);
                row.setHeightInPoints(30);

                boolean alternate = matchCounter % 2 != 0;

                CellStyle rowStyle = alternate
                        ? oddRowStyle
                        : evenRowStyle;

                // Home team
                Cell homeCell = row.createCell(0);

                homeCell.setCellValue(
                        match.getHomeTeam() != null
                                ? match.getHomeTeam().getName()
                                : ""
                );

                homeCell.setCellStyle(rowStyle);

                // Away team
                Cell awayCell = row.createCell(1);

                awayCell.setCellValue(
                        match.getAwayTeam() != null
                                ? match.getAwayTeam().getName()
                                : ""
                );

                awayCell.setCellStyle(rowStyle);

                // Winner highlight
                if (match.getResult() != null
                        && match.getResult().getWinnerId() != null) {

                    String winnerId = match.getResult().getWinnerId();

                    boolean homeWinner =
                            match.getHomeTeam() != null
                                    && winnerId.equals(match.getHomeTeam().getId());

                    boolean awayWinner =
                            match.getAwayTeam() != null
                                    && winnerId.equals(match.getAwayTeam().getId());

                    CellStyle winnerStyle = alternate
                            ? oddWinnerStyle
                            : evenWinnerStyle;

                    if (homeWinner) {
                        homeCell.setCellStyle(winnerStyle);
                    } else if (awayWinner) {
                        awayCell.setCellStyle(winnerStyle);
                    }
                }

                // Result
                Cell resultCell = row.createCell(2);

                resultCell.setCellValue(getVolleyResult(match.getResult()));

                resultCell.setCellStyle(
                        alternate ? oddResultStyle : evenResultStyle
                );

                // Status
                Cell statusCell = row.createCell(3);

                statusCell.setCellValue(enumValue(match.getStatus()));

                statusCell.setCellStyle(
                        alternate ? oddStatusStyle : evenStatusStyle
                );

                matchCounter++;
            }
        }

        // =================================================
        // COLUMN WIDTH
        // =================================================

        configureColumnWidths(sheet, 30, 30, 45, 17);

        configureSheet(
                workbook,
                sheet,
                columns.length,
                rowIndex - 1
        );
    }

    // =====================================================
    // STYLES
    // =====================================================

    private XSSFColor rgb(int red, int green, int blue) {
        return new XSSFColor(
                new Color(red, green, blue),
                new DefaultIndexedColorMap()
        );
    }

    // Hlavička tabuľky
    private CellStyle createHeaderStyle(Workbook workbook) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setColor(rgb(255, 255, 255));
        font.setFontHeightInPoints((short) 11);
        font.setFontName("Aptos");

        style.setFont(font);

        style.setFillForegroundColor(rgb(23, 37, 84));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        style.setBorderBottom(BorderStyle.MEDIUM);
        style.setBottomBorderColor(rgb(13, 148, 136));

        style.setWrapText(true);

        return style;
    }

    // Nadpis kola
    private CellStyle createRoundHeaderStyle(Workbook workbook) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 12);
        font.setColor(rgb(23, 37, 84));
        font.setFontName("Aptos");

        style.setFont(font);

        style.setFillForegroundColor(rgb(224, 242, 254));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        style.setAlignment(HorizontalAlignment.LEFT);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        style.setBorderBottom(BorderStyle.THIN);
        style.setBottomBorderColor(rgb(13, 148, 136));

        return style;
    }

    // Hlavný titulok:
    private CellStyle createTitleStyle(Workbook workbook) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 20);
        font.setColor(rgb(255, 255, 255));
        font.setFontName("Aptos Display");

        style.setFont(font);

        style.setFillForegroundColor(rgb(23, 37, 84));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Podnadpis – názov ligy a sezóna:
    private CellStyle createSubtitleStyle(Workbook workbook) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 13);
        font.setColor(rgb(71, 85, 105));
        font.setFontName("Aptos");

        style.setFont(font);

        style.setFillForegroundColor(rgb(241, 245, 249));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Striedavé riadky zápasov:
    private CellStyle createMatchRowStyle(
            Workbook workbook,
            boolean alternate
    ) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();

        style.setVerticalAlignment(VerticalAlignment.CENTER);

        style.setFillForegroundColor(
                alternate
                        ? rgb(239, 246, 255)
                        : rgb(255, 255, 255)
        );

        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

        style.setBorderBottom(BorderStyle.HAIR);
        style.setBottomBorderColor(rgb(226, 232, 240));

        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);

        style.setLeftBorderColor(rgb(241, 245, 249));
        style.setRightBorderColor(rgb(241, 245, 249));

        return style;
    }

    // Výsledok – zvýraznený a centrovaný:
    private CellStyle createResultStyle(
            Workbook workbook,
            boolean alternate
    ) {

        XSSFCellStyle style = (XSSFCellStyle) createMatchRowStyle(
                workbook,
                alternate
        );

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setColor(rgb(23, 58, 94));
        font.setFontHeightInPoints((short) 11);
        font.setFontName("Aptos");

        style.setFont(font);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Stav zápasu:
    private CellStyle createStatusStyle(
            Workbook workbook,
            boolean alternate
    ) {

        XSSFCellStyle style = (XSSFCellStyle) createMatchRowStyle(
                workbook,
                alternate
        );

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 10);
        font.setColor(rgb(71, 85, 105));
        font.setFontName("Aptos");

        style.setFont(font);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // štýl pre víťaza
    private CellStyle createWinnerStyle(
            Workbook workbook,
            CellStyle baseStyle
    ) {

        XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();
        style.cloneStyleFrom(baseStyle);

        XSSFFont font = (XSSFFont) workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 11);
        font.setFontName("Aptos");
        font.setColor(rgb(21, 128, 61));

        style.setFont(font);

        return style;
    }

    // =====================================================
    // PARTICIPANT NAME
    // =====================================================

    private String getParticipantName(Player player, Team team) {

        if (team != null) {
            return ParticipantNameUtils.buildTeamName(team);
        }

        if (player != null) {
            return ParticipantNameUtils.buildPlayerName(player);
        }

        return "";
    }

    // =====================================================
    // MATCH RESULT
    // =====================================================

    private String getResult(MatchResult result) {

        if (result == null) {
            return "";
        }

        if (result.getSetScores() != null
                && !result.getSetScores().isEmpty()) {

            return result.getSetScores().stream()
                    .sorted(
                            Comparator.comparing(
                                    SetScore::getSetNumber,
                                    Comparator.nullsLast(
                                            Comparator.naturalOrder()
                                    )
                            )
                    )
                    .map(set ->
                            valueOrEmpty(set.getScore1())
                                    + ":"
                                    + valueOrEmpty(set.getScore2())
                    )
                    .collect(Collectors.joining(", "));
        }

        if (result.getScore1() != null || result.getScore2() != null) {

            return valueOrEmpty(result.getScore1())
                    + ":"
                    + valueOrEmpty(result.getScore2());
        }

        return "";
    }

    private String getVolleyResult(VolleyMatchResult result) {

        if (result == null) {
            return "";
        }

        StringBuilder output = new StringBuilder();

        if (result.getHomeTeamScore() != null
                && result.getAwayTeamScore() != null) {

            output.append(result.getHomeTeamScore())
                    .append(":")
                    .append(result.getAwayTeamScore());
        }

        if (result.getSetScores() != null
                && !result.getSetScores().isEmpty()) {

            List<SetScore> sets = result.getSetScores().stream()
                    .sorted(
                            Comparator.comparing(
                                    SetScore::getSetNumber,
                                    Comparator.nullsLast(Comparator.naturalOrder())
                            )
                    )
                    .toList();

            String setResults = sets.stream()
                    .map(set -> set.getScore1() + ":" + set.getScore2())
                    .collect(Collectors.joining(", "));

            if (!output.isEmpty()) {
                output.append(" (").append(setResults).append(")");
            } else {
                output.append(setResults);
            }
        }

        return output.toString();
    }

    // =====================================================
    // SHEET NAME
    // =====================================================

    private String createUniqueSheetName(
            String originalName,
            Set<String> usedNames
    ) {

        String baseName = WorkbookUtil.createSafeSheetName(
                originalName != null && !originalName.isBlank()
                        ? originalName
                        : "Liga"
        );

        String candidate = baseName;
        int counter = 2;

        while (!usedNames.add(candidate)) {

            String suffix = " (" + counter++ + ")";

            int maxBaseLength = 31 - suffix.length();

            candidate = baseName.substring(
                    0,
                    Math.min(baseName.length(), maxBaseLength)
            ) + suffix;
        }

        return candidate;
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private String enumValue(Enum<?> value) {
        return value != null ? value.name() : "";
    }

    private String valueOrEmpty(Integer value) {
        return value != null ? value.toString() : "";
    }

    private String createSafeFileName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    // =====================================================
// SHEET SETTINGS
// =====================================================

    private void configureSheet(
            Workbook workbook,
            Sheet sheet,
            int columnCount,
            int lastRowIndex
    ) {

        // Sheet settings
        sheet.setDisplayGridlines(false);
        sheet.setZoom(90);

        // Freeze panes
        sheet.createFreezePane(0, 2);

        // Print settings
        PrintSetup printSetup = sheet.getPrintSetup();

        printSetup.setLandscape(true);
        printSetup.setFitWidth((short) 1);
        printSetup.setFitHeight((short) 0);

        sheet.setFitToPage(true);

        sheet.setMargin(Sheet.LeftMargin, 0.3);
        sheet.setMargin(Sheet.RightMargin, 0.3);
        sheet.setMargin(Sheet.TopMargin, 0.5);
        sheet.setMargin(Sheet.BottomMargin, 0.5);

        // Repeat title rows when printing
        sheet.setRepeatingRows(
                new CellRangeAddress(0, 1, -1, -1)
        );

        // Print area
        workbook.setPrintArea(
                workbook.getSheetIndex(sheet),
                0,
                columnCount - 1,
                0,
                lastRowIndex
        );
    }

    private void configureColumnWidths(
            Sheet sheet,
            int... widths
    ) {
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i] * 256);
        }
    }
}
