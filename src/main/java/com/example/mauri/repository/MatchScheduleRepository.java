package com.example.mauri.repository;

import com.example.mauri.enums.Court;
import com.example.mauri.model.MatchSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface MatchScheduleRepository extends JpaRepository<MatchSchedule, String> {
    Optional<MatchSchedule> findByMatchId(String matchId);

    @Query("""
    SELECT COUNT(s) > 0
    FROM MatchSchedule s
    WHERE s.court = :court
      AND s.scheduledDate = :date
      AND s.startTime < :endTime
      AND s.endTime > :startTime
      AND (:matchId IS NULL OR s.matchId <> :matchId)
""")
    boolean existsOverlappingSchedule(
            @Param("court") Court court,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime,
            @Param("matchId") String matchId
    );

    List<MatchSchedule> findByScheduledDateOrderByStartTimeAsc(
            LocalDate scheduledDate
    );

    List<MatchSchedule> findByScheduledDateGreaterThanOrderByScheduledDateAscStartTimeAsc(
            LocalDate date
    );

    void deleteByScheduledDateLessThanEqual(LocalDate scheduledDate);
}
