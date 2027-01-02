package com.example.mauri.service;

import com.example.mauri.enums.NotificationType;
import com.example.mauri.model.User;
import com.example.mauri.model.dto.request.SendNotificationDTO;
import com.example.mauri.model.dto.response.ConversationResponseDTO;
import com.example.mauri.model.dto.response.NotificationResponseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface NotificationService {

    void sendNotification(
            User sender,
            User recipient,
            NotificationType type,
            String title,
            String message,
            String targetUrl,
            String referenceId);

    void sendUserNotification(
            User sender,
            User recipient,
            NotificationType type,
            SendNotificationDTO request);

    Page<NotificationResponseDTO> getMyNotifications(Pageable pageable);

    Page<NotificationResponseDTO> getMyUnreadNotifications(Pageable pageable);

    long getUnreadCount();

    void markAsRead(String notificationId);

    void markAllAsRead();

    void deleteNotification(String notificationId);

    void deleteAllNotifications();

    Page<NotificationResponseDTO> getConversation(
            String otherUserId,
            Pageable pageable
    );

    List<ConversationResponseDTO> getConversations();

    void deleteConversation(String otherUserId);

    void cleanUpNotifications();
}
