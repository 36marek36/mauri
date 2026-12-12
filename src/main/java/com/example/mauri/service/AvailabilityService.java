package com.example.mauri.service;

import com.example.mauri.model.dto.create.CreateAvailabilityDTO;
import com.example.mauri.model.dto.response.AvailabilityResponseDTO;

import java.util.List;

public interface AvailabilityService {
    AvailabilityResponseDTO createAvailability(CreateAvailabilityDTO dto);
    List<AvailabilityResponseDTO> getMyAvailability();
    List<AvailabilityResponseDTO> getAllAvailability();
    List<AvailabilityResponseDTO> getAllAvailabilityFromDatabase();
    void deleteAvailability(String id);
    void cleanUpAvailability();
}
