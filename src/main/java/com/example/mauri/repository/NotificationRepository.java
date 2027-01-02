package com.example.mauri.repository;

import com.example.mauri.enums.NotificationType;
import com.example.mauri.model.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, String> {

    // Načítanie upozornení konkrétneho používateľa
    Page<Notification> findByRecipient_IdOrderByCreatedAtDesc(String recipientId, Pageable pageable);

    // Počet neprečítaných upozornení
    long countByRecipient_IdAndReadFalse(String recipientId);

    // Vyhľadanie konkrétnej notifikácie používateľa
    Optional<Notification> findByIdAndRecipient_Id(String id, String recipientId);

    // Označenie všetkých upozornení ako prečítaných
    @Modifying
    @Query("""
                UPDATE notifications n
                SET n.read = true,
                    n.readAt = CURRENT_TIMESTAMP
                WHERE n.recipient.id = :recipientId
                  AND n.read = false
            """)
    void markAllAsRead(@Param("recipientId") String recipientId);

    // Vymazať jednu konkrétnu notifikáciu.
    long deleteByIdAndRecipient_Id(String id, String recipientId);

    @Modifying
    @Query("DELETE FROM notifications n WHERE n.id = :id")
    int deleteNotificationById(@Param("id") String id);

    // Vymazať všetky notifikácie používateľa.
    void deleteByRecipient_Id(String recipientId);

    // História komunikácie medzi dvoma používateľmi
    @Query("""
                SELECT n FROM notifications n
                WHERE (
                    (n.sender.id = :userId AND n.recipient.id = :otherUserId)
                    OR
                    (n.sender.id = :otherUserId AND n.recipient.id = :userId)
                )
                ORDER BY n.createdAt DESC
            """)
    Page<Notification> findConversation(
            @Param("userId") String userId,
            @Param("otherUserId") String otherUserId,
            Pageable pageable
    );

    // zoznam používateľov, s ktorými má prihlásený používateľ komunikáciu
    @Query("""
                SELECT DISTINCT
                    CASE
                        WHEN n.sender.id = :userId THEN n.recipient.id
                        ELSE n.sender.id
                    END
                FROM notifications n
                WHERE n.sender.id = :userId
                   OR n.recipient.id = :userId
            """)
    List<String> findConversationUserIds(@Param("userId") String userId);

    // Získanie poslednej správy medzi dvoma používateľmi
    @Query("""
                SELECT n
                FROM notifications n
                WHERE (
                    (n.sender.id = :userId AND n.recipient.id = :otherUserId)
                    OR
                    (n.sender.id = :otherUserId AND n.recipient.id = :userId)
                )
                AND n.type IN (
                    com.example.mauri.enums.NotificationType.ADMIN_MESSAGE,
                    com.example.mauri.enums.NotificationType.USER_MESSAGE
                )
                ORDER BY n.createdAt DESC
            """)
    List<Notification> findConversationMessages(
            @Param("userId") String userId,
            @Param("otherUserId") String otherUserId
    );

    // Počet neprečítaných správ od konkrétneho používateľ
    long countBySender_IdAndRecipient_IdAndReadFalseAndTypeIn(
            String senderId,
            String recipientId,
            Collection<NotificationType> types
    );

    Page<Notification> findByRecipientIdAndReadFalse(
            String recipientId,
            Pageable pageable
    );

    // Mazanie konverzacie v oboch smeroch
    @Modifying
    @Query("""
    DELETE FROM notifications n
    WHERE (
        (n.sender.id = :userId AND n.recipient.id = :otherUserId)
        OR
        (n.sender.id = :otherUserId AND n.recipient.id = :userId)
    )
    AND n.type IN (
        com.example.mauri.enums.NotificationType.ADMIN_MESSAGE,
        com.example.mauri.enums.NotificationType.USER_MESSAGE
    )
""")
    int deleteConversation(
            @Param("userId") String userId,
            @Param("otherUserId") String otherUserId
    );

    // Automaticke mazanie
    long deleteByTypeAndCreatedAtBefore(
            NotificationType type,
            LocalDateTime dateTime
    );
}
