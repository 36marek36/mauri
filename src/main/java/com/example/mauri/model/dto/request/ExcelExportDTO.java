package com.example.mauri.model.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class ExcelExportDTO {
    private String fileName;
    private byte[] content;
}
