package com.example.mauri.repository;

import com.example.mauri.enums.MatchType;
import com.example.mauri.model.Availability;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface AvailabilityRepository extends JpaRepository<Availability, String> {

    // Všetky termíny konkrétneho hráča alebo tímu
    List<Availability> findByOwnerId(String ownerId);

    // Všetky termíny podľa typu zápasu
    List<Availability> findByMatchType(MatchType matchType);

    // Všetky budúce termíny konkrétneho vlastníka
    List<Availability> findByOwnerIdAndAvailableDateGreaterThanEqualOrderByAvailableDateAsc(
            String ownerId,
            LocalDate date
    );

    // Všetky verejné budúce termíny
    List<Availability> findByAvailableDateGreaterThanEqualOrderByAvailableDateAsc(
            LocalDate date
    );

    // Vymazanie starých termínov
    long deleteByAvailableDateLessThan(LocalDate date);
}
