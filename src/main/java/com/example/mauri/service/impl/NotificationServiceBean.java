package com.example.mauri.service.impl;

import com.example.mauri.enums.NotificationType;
import com.example.mauri.enums.Role;
import com.example.mauri.exception.ResourceNotFoundException;
import com.example.mauri.mapper.NotificationMapper;
import com.example.mauri.model.Notification;
import com.example.mauri.model.User;
import com.example.mauri.model.dto.request.SendNotificationDTO;
import com.example.mauri.model.dto.response.ConversationResponseDTO;
import com.example.mauri.model.dto.response.NotificationResponseDTO;
import com.example.mauri.repository.NotificationRepository;
import com.example.mauri.service.NotificationService;
import com.example.mauri.service.UserService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceBean implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationMapper notificationMapper;
    private final UserService userService;

    @Override
    @Transactional
    public void sendNotification(User sender, User recipient, NotificationType type, String title, String message, String targetUrl, String referenceId) {

        // Kontrola príjemcu
        if (recipient == null) {
            throw new IllegalArgumentException("Recipient cannot be null");
        }

        // Kontrola odosielateľa
        if (sender != null && sender.getId().equals(recipient.getId())) {
            throw new IllegalArgumentException(
                    "You cannot send a notification to yourself"
            );
        }


        Notification notification = Notification.builder()
                .sender(sender)
                .recipient(recipient)
                .type(type)
                .title(title)
                .message(message)
                .targetUrl(targetUrl)
                .referenceId(referenceId)
                .build();

        notificationRepository.save(notification);
    }

    @Override
    @Transactional
    public void sendUserNotification(User sender, User recipient, NotificationType type, SendNotificationDTO request) {
        String title = request.getTitle();

        if (type != NotificationType.ADMIN_MESSAGE &&
                type != NotificationType.USER_MESSAGE) {
            throw new IllegalArgumentException("Invalid notification type");
        }

        if (title == null || title.isBlank()) {
            title = type == NotificationType.ADMIN_MESSAGE
                    ? "Správa od administrátora"
                    : "Nová správa";
        } else {
            title = title.trim();
        }

        String targetUrl = "/messages?userId=" + sender.getId();

        sendNotification(
                sender,
                recipient,
                type,
                title,
                request.getMessage(),
                targetUrl,
                null
        );
    }

    @Override
    @Transactional
    public Page<NotificationResponseDTO> getMyNotifications(Pageable pageable) {
        User user = userService.getAuthenticatedUserEntity();

        return notificationRepository
                .findByRecipient_IdOrderByCreatedAtDesc(user.getId(), pageable)
                .map(notificationMapper::mapToDTO);
    }

    @Override
    public Page<NotificationResponseDTO> getMyUnreadNotifications(Pageable pageable) {
        User currentUser = userService.getAuthenticatedUserEntity();

        return notificationRepository
                .findByRecipientIdAndReadFalse(
                        currentUser.getId(),
                        pageable
                )
                .map(notificationMapper::mapToDTO);
    }

    @Override
    @Transactional
    public long getUnreadCount() {

        User user = userService.getAuthenticatedUserEntity();

        return notificationRepository.countByRecipient_IdAndReadFalse(user.getId());
    }

    @Override
    @Transactional
    public void markAsRead(String notificationId) {
        User user = userService.getAuthenticatedUserEntity();

        Notification notification = notificationRepository
                .findByIdAndRecipient_Id(notificationId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        if (!notification.isRead()) {
            notification.setRead(true);
            notification.setReadAt(LocalDateTime.now());

            notificationRepository.save(notification);
        }
    }

    @Override
    @Transactional
    public void markAllAsRead() {
        User user = userService.getAuthenticatedUserEntity();

        notificationRepository.markAllAsRead(user.getId());
    }

    @Override
    @Transactional
    public void deleteNotification(String notificationId) {

        User user = userService.getAuthenticatedUserEntity();

        long deleted;

        if (user.getRole() == Role.ADMIN) {
            deleted = notificationRepository.deleteNotificationById(notificationId);
        } else {
            deleted = notificationRepository.deleteByIdAndRecipient_Id(notificationId, user.getId());
        }
        if (deleted == 0) {
            throw new ResourceNotFoundException("Notification not found");
        }
    }

    @Override
    @Transactional
    public void deleteAllNotifications() {
        User user = userService.getAuthenticatedUserEntity();
        notificationRepository.deleteByRecipient_Id(user.getId());
    }

    @Override
    @Transactional
    public Page<NotificationResponseDTO> getConversation(String otherUserId, Pageable pageable) {
        User currentUser = userService.getAuthenticatedUserEntity();

        User otherUser = userService.getUserById(otherUserId);

        if (currentUser.getId().equals(otherUser.getId())) {
            throw new IllegalArgumentException(
                    "You cannot open a conversation with yourself"
            );
        }

        return notificationRepository.findConversation(
                currentUser.getId(),
                otherUser.getId(),
                pageable
        ).map(notificationMapper::mapToDTO);
    }

    @Override
    @Transactional
    public List<ConversationResponseDTO> getConversations() {
        User currentUser = userService.getAuthenticatedUserEntity();

        List<String> userIds =
                notificationRepository.findConversationUserIds(currentUser.getId());

        List<NotificationType> messageTypes = List.of(
                NotificationType.ADMIN_MESSAGE,
                NotificationType.USER_MESSAGE
        );

        List<ConversationResponseDTO> conversations = new ArrayList<>();

        for (String userId : userIds) {

            User otherUser = userService.getUserById(userId);

            List<Notification> messages =
                    notificationRepository.findConversationMessages(
                            currentUser.getId(),
                            userId
                    );

            if (messages.isEmpty()) {
                continue;
            }

            Notification lastMessage = messages.getFirst();

            long unreadCount = notificationRepository.countBySender_IdAndRecipient_IdAndReadFalseAndTypeIn(
                    userId,
                    currentUser.getId(),
                    messageTypes
            );

            conversations.add(
                    ConversationResponseDTO.builder()
                            .userId(otherUser.getId())
                            .username(otherUser.getUsername())
                            .lastMessage(lastMessage.getMessage())
                            .lastMessageAt(lastMessage.getCreatedAt())
                            .unreadCount(unreadCount)
                            .build()
            );
        }

        conversations.sort(Comparator.comparing(ConversationResponseDTO::getLastMessageAt).reversed());

        return conversations;
    }

    @Override
    @Transactional
    public void deleteConversation(String otherUserId) {
        User currentUser = userService.getAuthenticatedUserEntity();

        User otherUser = userService.getUserById(otherUserId);

        if (currentUser.getId().equals(otherUser.getId())) {
            throw new IllegalArgumentException(
                    "You cannot delete a conversation with yourself"
            );
        }

        int deleted = notificationRepository.deleteConversation(
                currentUser.getId(),
                otherUser.getId()
        );

        if (deleted == 0) {
            throw new ResourceNotFoundException("Conversation not found");
        }
    }

    @Override
    @Scheduled(cron = "0 0 0 * * *", zone = "Europe/Bratislava")
    @Transactional
    public void cleanUpNotifications() {
        log.info("Starting cleanup of old user messages...");

        LocalDateTime expirationDate = LocalDateTime.now(ZoneId.of("Europe/Bratislava")).minusDays(5);

        long deleted = notificationRepository.deleteByTypeAndCreatedAtBefore(
                NotificationType.USER_MESSAGE,
                expirationDate
        );

        log.info("Cleanup of old user messages completed. Deleted {} messages older than '{}'.",deleted,expirationDate);
    }
}
