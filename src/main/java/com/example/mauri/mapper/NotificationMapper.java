package com.example.mauri.mapper;

import com.example.mauri.model.Notification;
import com.example.mauri.model.dto.response.NotificationResponseDTO;
import org.springframework.stereotype.Component;

@Component
public class NotificationMapper {

    public NotificationResponseDTO mapToDTO(Notification notification) {

        return NotificationResponseDTO.builder()
                .id(notification.getId())
                .senderId(notification.getSender() != null ? notification.getSender().getId() : null)
                .senderUsername(
                        notification.getSender() != null
                                ? notification.getSender().getUsername()
                                : null
                )
                .type(notification.getType())
                .title(notification.getTitle())
                .message(notification.getMessage())
                .targetUrl(notification.getTargetUrl())
                .referenceId(notification.getReferenceId())
                .read(notification.isRead())
                .createdAt(notification.getCreatedAt())
                .readAt(notification.getReadAt())
                .build();
    }
}
