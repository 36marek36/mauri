package com.example.mauri.model.dto.response;

import com.example.mauri.enums.NotificationType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class NotificationResponseDTO {

    private String id;

    private String senderId;

    private String senderUsername;

    private NotificationType type;

    private String title;

    private String message;

    private String targetUrl;

    private String referenceId;

    private boolean read;

    private LocalDateTime createdAt;

    private LocalDateTime readAt;
}
