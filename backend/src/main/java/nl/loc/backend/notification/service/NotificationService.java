package nl.loc.backend.notification.service;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import nl.loc.backend.notification.dto.NotificationPage;
import nl.loc.backend.notification.dto.NotificationResponse;
import nl.loc.backend.notification.dto.NotificationSettings;
import nl.loc.backend.notification.model.Notification;
import nl.loc.backend.notification.model.NotificationPayload;
import nl.loc.backend.notification.model.NotificationType;
import nl.loc.backend.notification.repository.NotificationRepository;
import nl.loc.backend.notification.repository.NotificationSettingRepository;
import nl.loc.backend.user.model.Comment;
import nl.loc.backend.user.repository.CommentRepository;
import nl.loc.backend.user.repository.UserAccountRepository;
import nl.loc.backend.user.service.AccountNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Slf4j
public class NotificationService {

    static final Duration RETENTION = Duration.ofDays(90);

    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository settingRepository;
    private final UserAccountRepository userAccountRepository;
    private final CommentRepository commentRepository;
    private final Clock clock;

    public NotificationService(NotificationRepository notificationRepository,
                               NotificationSettingRepository settingRepository,
                               UserAccountRepository userAccountRepository, CommentRepository commentRepository,
                               Clock clock) {
        this.notificationRepository = notificationRepository;
        this.settingRepository = settingRepository;
        this.userAccountRepository = userAccountRepository;
        this.commentRepository = commentRepository;
        this.clock = clock;
    }

    /**
     * Tells the author of the comment about the reply, unless they replied themselves, their account is gone,
     * or they turned replies off. Runs in the caller's transaction, so a failed reply leaves no notification.
     */
    public void commentReplied(Comment comment, Comment reply) {
        UUID authorId = comment.getUserId();
        if (authorId == null || authorId.equals(reply.getUserId())
                || !settingRepository.isEnabled(authorId, NotificationType.COMMENT_REPLY)) {
            return;
        }
        NotificationPayload payload = new NotificationPayload(comment.getEventId(), comment.getId(), reply.getId(),
                reply.isOfficial());
        notificationRepository.save(new Notification(authorId, NotificationType.COMMENT_REPLY, payload,
                clock.instant()));
    }

    public NotificationPage notifications(UUID userId, int page, int size) {
        Page<Notification> result = notificationRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId,
                PageRequest.of(page, size));
        Map<UUID, String> names = replierNames(result.getContent());
        return new NotificationPage(page, size, result.getTotalElements(), result.getTotalPages(),
                result.map(n -> NotificationResponse.of(n, names.get(n.getPayload().replyId()))).getContent());
    }

    // Looked up on read, not stored: a new display name shows, and a deleted account's name is gone.
    private Map<UUID, String> replierNames(List<Notification> notifications) {
        Map<UUID, UUID> authorByReply = new HashMap<>();
        commentRepository.findAllById(notifications.stream().map(n -> n.getPayload().replyId())
                        .filter(Objects::nonNull).toList())
                .forEach(reply -> {
                    if (reply.getUserId() != null) {
                        authorByReply.put(reply.getId(), reply.getUserId());
                    }
                });
        Map<UUID, String> nameByUser = new HashMap<>();
        userAccountRepository.findAllById(authorByReply.values())
                .forEach(user -> nameByUser.put(user.getId(), user.getDisplayName()));
        Map<UUID, String> names = new HashMap<>();
        authorByReply.forEach((reply, user) -> names.put(reply, nameByUser.get(user)));
        return names;
    }

    public long unreadCount(UUID userId) {
        return notificationRepository.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        notificationRepository.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found."))
                .markRead(clock.instant());
    }

    @Transactional
    public void markAllRead(UUID userId) {
        notificationRepository.markAllRead(userId, clock.instant());
    }

    public NotificationSettings settings(UUID userId) {
        return new NotificationSettings(settingRepository.findAll(userId));
    }

    @Transactional
    public NotificationSettings updateSettings(UUID userId, Map<NotificationType, Boolean> enabled) {
        // the token stays valid until it expires, even if the account was deleted in the meantime
        if (!userAccountRepository.existsById(userId)) {
            throw new AccountNotFoundException();
        }
        enabled.forEach((type, on) -> settingRepository.save(userId, type, on));
        return settings(userId);
    }

    @Scheduled(cron = "0 45 3 * * *", zone = "Europe/Amsterdam")
    @Transactional
    public void deleteOld() {
        int deleted = notificationRepository.deleteCreatedBefore(clock.instant().minus(RETENTION));
        log.info("Deleted {} notifications older than {} days", deleted, RETENTION.toDays());
    }
}
