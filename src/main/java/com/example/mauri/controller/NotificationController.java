package com.example.mauri.controller;

import com.example.mauri.enums.NotificationType;
import com.example.mauri.model.User;
import com.example.mauri.model.dto.request.SendNotificationDTO;
import com.example.mauri.model.dto.response.ConversationResponseDTO;
import com.example.mauri.model.dto.response.NotificationResponseDTO;
import com.example.mauri.service.NotificationService;
import com.example.mauri.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/rest/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final UserService userService;

    // Načítanie notifikácií prihláseného používateľa
    @GetMapping
    public ResponseEntity<Page<NotificationResponseDTO>> getMyNotifications(
            @PageableDefault() Pageable pageable) {

        return ResponseEntity.ok(
                notificationService.getMyNotifications(pageable)
        );
    }

    @GetMapping("/unread")
    public Page<NotificationResponseDTO> getMyUnreadNotifications(
            Pageable pageable
    ) {
        return notificationService.getMyUnreadNotifications(pageable);
    }

    // Počet neprečítaných notifikácií
    @GetMapping("/unread-count")
    public ResponseEntity<Long> getUnreadCount() {

        return ResponseEntity.ok(
                notificationService.getUnreadCount()
        );
    }

    // Konverzácia medzi dvomi
    @GetMapping("/conversation/{otherUserId}")
    public ResponseEntity<Page<NotificationResponseDTO>> getConversation(
            @PathVariable String otherUserId,
            Pageable pageable
    ) {
        return ResponseEntity.ok(
                notificationService.getConversation(otherUserId, pageable)
        );
    }

    // Načítanie zoznamu konverzácií prihláseného používateľa
    @GetMapping("/conversations")
    public ResponseEntity<List<ConversationResponseDTO>> getConversations() {
        return ResponseEntity.ok(notificationService.getConversations());
    }

    // Odoslanie administrátorskej správy – iba ADMIN
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/send")
    public ResponseEntity<Void> sendAdminNotification(
            @Valid @RequestBody SendNotificationDTO request) {

        User sender = userService.getAuthenticatedUserEntity();
        User recipient = userService.getUserById(request.getRecipientId());

        notificationService.sendUserNotification(
                sender,
                recipient,
                NotificationType.ADMIN_MESSAGE,
                request
        );

        return ResponseEntity.ok().build();
    }

    // Odoslanie bežnej správy – USER aj ADMIN
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @PostMapping("/send-user")
    public ResponseEntity<Void> sendUserNotification(
            @Valid @RequestBody SendNotificationDTO request) {

        User sender = userService.getAuthenticatedUserEntity();
        User recipient = userService.getUserById(request.getRecipientId());

        notificationService.sendUserNotification(
                sender,
                recipient,
                NotificationType.USER_MESSAGE,
                request
        );

        return ResponseEntity.ok().build();
    }

    // Označenie jednej notifikácie ako prečítanej
    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable String id) {

        notificationService.markAsRead(id);

        return ResponseEntity.ok().build();
    }

    // Označenie všetkých notifikácií ako prečítaných
    @PatchMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead() {

        notificationService.markAllAsRead();

        return ResponseEntity.ok().build();
    }

    // Vymazať jednu konkrétnu notifikáciu.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteNotification(@PathVariable String id) {

        notificationService.deleteNotification(id);

        return ResponseEntity.noContent().build();
    }

    // Vymazať všetky notifikácie používateľa.
    @DeleteMapping
    public ResponseEntity<Void> deleteAllNotifications() {

        notificationService.deleteAllNotifications();

        return ResponseEntity.noContent().build();
    }

    // Vymazať celú konveráciu u oboch
    @DeleteMapping("/conversations/{otherUserId}")
    public ResponseEntity<Void> deleteConversation(
            @PathVariable String otherUserId
    ) {
        notificationService.deleteConversation(otherUserId);

        return ResponseEntity.noContent().build();
    }
}
