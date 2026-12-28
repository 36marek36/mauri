package com.example.mauri.service.impl;

import com.example.mauri.enums.MatchStatus;
import com.example.mauri.enums.MatchType;
import com.example.mauri.exception.ExcelExportException;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.model.*;
import com.example.mauri.model.dto.request.ExcelExportDTO;
import com.example.mauri.repository.LeagueRepository;
import com.example.mauri.repository.MatchRepository;
import com.example.mauri.repository.SeasonRepository;
import com.example.mauri.service.MatchExportService;
import com.example.mauri.util.ParticipantNameUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
    private final LeagueRepository leagueRepository;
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

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle roundHeaderStyle = createRoundHeaderStyle(workbook);

            Set<String> usedSheetNames = new HashSet<>();

            if (leagues.isEmpty()) {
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

                String sheetName = createUniqueSheetName(
                        league.getName(),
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

            workbook.write(output);

            String fileName = "Tenisova_liga_" + season.getYear() + ".xlsx";

            log.info(
                    "Excel export sezóny vytvorený: year={}, leagues={}, matches={}, fileName='{}'",
                    season.getYear(),
                    leagues.size(),
                    allMatches.size(),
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
                "Domáci",
                "Hostia",
                "Výsledok",
                "Stav"
        };

        int rowIndex = 0;

        // =================================================
        // TITLE
        // =================================================

        Row titleRow = sheet.createRow(rowIndex++);
        titleRow.setHeightInPoints(32);

        Cell titleCell = titleRow.createCell(0);
        titleCell.setCellValue("TENISOVÁ LIGA");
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
        subtitleRow.setHeightInPoints(25);

        Cell subtitleCell = subtitleRow.createCell(0);

        String leagueTitle = league.getName();

        if (league.getSeason() != null
                && league.getSeason().getYear() != null) {
            leagueTitle += " – sezóna " + league.getSeason().getYear();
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

            Row emptyRow = sheet.createRow(rowIndex);

            Cell emptyCell = emptyRow.createCell(0);
            emptyCell.setCellValue("Žiadne zápasy");
            emptyCell.setCellStyle(subtitleStyle);

            sheet.setColumnWidth(0, 5000);

            return;
        }

        // =================================================
        // MATCH DATA
        // =================================================

        Integer currentRound = null;
        int matchCounter = 0;

        for (Match match : matches) {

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
            row.setHeightInPoints(22);

            CellStyle rowStyle = matchCounter % 2 == 0
                    ? evenRowStyle
                    : oddRowStyle;

            // Home
            Cell homeCell = row.createCell(0);

            homeCell.setCellValue(
                    getParticipantName(
                            match.getHomePlayer(),
                            match.getHomeTeam()
                    )
            );

            homeCell.setCellStyle(rowStyle);

            // Away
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
                                && winnerId.equals(match.getHomePlayer().getId()))
                                ||
                                (match.getHomeTeam() != null
                                        && winnerId.equals(match.getHomeTeam().getId()));

                boolean awayWinner =
                        (match.getAwayPlayer() != null
                                && winnerId.equals(match.getAwayPlayer().getId()))
                                ||
                                (match.getAwayTeam() != null
                                        && winnerId.equals(match.getAwayTeam().getId()));

                CellStyle winnerRowStyle = matchCounter % 2 == 0
                        ? evenWinnerStyle
                        : oddWinnerStyle;

                if (homeWinner) {
                    homeCell.setCellStyle(winnerRowStyle);
                } else if (awayWinner) {
                    awayCell.setCellStyle(winnerRowStyle);
                }
            }

            // Result
            Cell resultCell = row.createCell(2);

            resultCell.setCellValue(
                    getResult(match.getResult())
            );

            resultCell.setCellStyle(
                    matchCounter % 2 == 0
                            ? evenResultStyle
                            : oddResultStyle
            );

            // Status
            Cell statusCell = row.createCell(3);

            statusCell.setCellValue(
                    enumValue(match.getStatus())
            );

            statusCell.setCellStyle(
                    matchCounter % 2 == 0
                            ? evenStatusStyle
                            : oddStatusStyle
            );

            matchCounter++;
        }

        // =================================================
        // COLUMN WIDTH
        // =================================================

        sheet.setColumnWidth(0, 7500);
        sheet.setColumnWidth(1, 7500);
        sheet.setColumnWidth(2, 4500);
        sheet.setColumnWidth(3, 4500);

        // =================================================
        // PRINT SETTINGS
        // =================================================

        PrintSetup printSetup = sheet.getPrintSetup();

        printSetup.setLandscape(true);
        printSetup.setFitWidth((short) 1);
        printSetup.setFitHeight((short) 0);

        sheet.setFitToPage(true);

        sheet.setMargin(Sheet.LeftMargin, 0.3);
        sheet.setMargin(Sheet.RightMargin, 0.3);
        sheet.setMargin(Sheet.TopMargin, 0.5);
        sheet.setMargin(Sheet.BottomMargin, 0.5);
    }

    // =====================================================
    // STYLES
    // =====================================================

    // Hlavička tabuľky
    private CellStyle createHeaderStyle(Workbook workbook) {

        CellStyle style = workbook.createCellStyle();

        Font font = workbook.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        font.setFontHeightInPoints((short) 11);

        style.setFont(font);

        style.setFillForegroundColor(
                IndexedColors.DARK_BLUE.getIndex()
        );

        style.setFillPattern(
                FillPatternType.SOLID_FOREGROUND
        );

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        style.setBorderBottom(BorderStyle.THIN);
        style.setBottomBorderColor(IndexedColors.WHITE.getIndex());

        return style;
    }

    // Nadpis kola
    private CellStyle createRoundHeaderStyle(Workbook workbook) {

        CellStyle style = workbook.createCellStyle();

        Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 13);
        font.setColor(IndexedColors.DARK_GREEN.getIndex());

        style.setFont(font);

        style.setFillForegroundColor(
                IndexedColors.LIGHT_GREEN.getIndex()
        );

        style.setFillPattern(
                FillPatternType.SOLID_FOREGROUND
        );

        style.setAlignment(HorizontalAlignment.LEFT);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Hlavný titulok:
    private CellStyle createTitleStyle(Workbook workbook) {

        CellStyle style = workbook.createCellStyle();

        Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 20);
        font.setColor(IndexedColors.WHITE.getIndex());

        style.setFont(font);

        style.setFillForegroundColor(
                IndexedColors.DARK_BLUE.getIndex()
        );

        style.setFillPattern(
                FillPatternType.SOLID_FOREGROUND
        );

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Podnadpis – názov ligy a sezóna:
    private CellStyle createSubtitleStyle(Workbook workbook) {

        CellStyle style = workbook.createCellStyle();

        Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 13);
        font.setColor(IndexedColors.DARK_BLUE.getIndex());

        style.setFont(font);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // Striedavé riadky zápasov:
    private CellStyle createMatchRowStyle(
            Workbook workbook,
            boolean alternate
    ) {

        CellStyle style = workbook.createCellStyle();

        style.setVerticalAlignment(VerticalAlignment.CENTER);

        style.setFillForegroundColor(
                alternate
                        ? IndexedColors.GREY_25_PERCENT.getIndex()
                        : IndexedColors.WHITE.getIndex()
        );

        style.setFillPattern(
                FillPatternType.SOLID_FOREGROUND
        );

        style.setBorderBottom(BorderStyle.HAIR);

        return style;
    }

    // Výsledok – zvýraznený a centrovaný:
    private CellStyle createResultStyle(
            Workbook workbook,
            boolean alternate
    ) {
        CellStyle style = createMatchRowStyle(workbook, alternate);

        Font font = workbook.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.DARK_BLUE.getIndex());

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
        CellStyle style = createMatchRowStyle(workbook, alternate);

        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);

        return style;
    }

    // štýl pre víťaza
    private CellStyle createWinnerStyle(
            Workbook workbook,
            CellStyle baseStyle
    ) {

        CellStyle style = workbook.createCellStyle();
        style.cloneStyleFrom(baseStyle);

        Font originalFont = workbook.getFontAt(
                baseStyle.getFontIndex()
        );

        Font font = workbook.createFont();

        font.setBold(true);
        font.setFontName(originalFont.getFontName());
        font.setFontHeight(originalFont.getFontHeight());
        font.setColor(originalFont.getColor());
        font.setItalic(originalFont.getItalic());
        font.setUnderline(originalFont.getUnderline());
        font.setStrikeout(originalFont.getStrikeout());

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
}
