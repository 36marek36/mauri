package com.example.mauri.controller;

import com.example.mauri.model.dto.create.CreateAvailabilityDTO;
import com.example.mauri.model.dto.response.AvailabilityResponseDTO;
import com.example.mauri.service.AvailabilityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/rest/availability")
@RequiredArgsConstructor
@Slf4j
public class AvailabilityController {
    private final AvailabilityService availabilityService;

    // Moje dostupnosti
    @GetMapping("/my")
    public ResponseEntity<List<AvailabilityResponseDTO>> getMyAvailability() {
        return ResponseEntity.ok(availabilityService.getMyAvailability());
    }

    // Verejné dostupnosti
    @GetMapping
    public ResponseEntity<List<AvailabilityResponseDTO>> getAllAvailability() {
        return ResponseEntity.ok(availabilityService.getAllAvailability());
    }

    // Všetky dostupnosti v databáze
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/all")
    public ResponseEntity<List<AvailabilityResponseDTO>> getAllAvailabilityFromDatabase() {
        return ResponseEntity.ok(availabilityService.getAllAvailabilityFromDatabase());
    }

    // Vytvorenie dostupnosti
    @PostMapping
    public ResponseEntity<AvailabilityResponseDTO> createAvailability(@Valid @RequestBody CreateAvailabilityDTO dto) {
        AvailabilityResponseDTO response = availabilityService.createAvailability(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // Vymazanie dostupnosti
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteAvailability(@PathVariable String id) {
        availabilityService.deleteAvailability(id);
        return ResponseEntity.noContent().build();
    }
}
