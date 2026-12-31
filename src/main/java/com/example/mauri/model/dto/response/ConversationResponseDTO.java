package com.example.mauri.model.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class ConversationResponseDTO {

    private String userId;

    private String username;

    private String lastMessage;

    private LocalDateTime lastMessageAt;

    private long unreadCount;
}
