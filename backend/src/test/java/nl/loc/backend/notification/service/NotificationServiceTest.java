package nl.loc.backend.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import nl.loc.backend.notification.model.Notification;
import nl.loc.backend.notification.model.NotificationPayload;
import nl.loc.backend.notification.model.NotificationType;
import nl.loc.backend.notification.repository.NotificationRepository;
import nl.loc.backend.notification.repository.NotificationSettingRepository;
import nl.loc.backend.user.model.Comment;
import nl.loc.backend.user.repository.CommentRepository;
import nl.loc.backend.user.repository.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class NotificationServiceTest {
    private static final Instant NOW = Instant.parse("2030-06-07T16:00:00Z");
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final NotificationSettingRepository settings = mock(NotificationSettingRepository.class);
    private final NotificationService service = new NotificationService(notifications, settings,
            mock(UserAccountRepository.class), mock(CommentRepository.class), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void replyNotifiesTheCommentAuthorWithWhatTheFrontendLinksTo() {
        when(settings.isEnabled(ALICE, NotificationType.COMMENT_REPLY)).thenReturn(true);
        Comment comment = saved(Comment.topLevel(EVENT_ID, ALICE, "Is there parking?", NOW));
        Comment reply = saved(comment.reply(BOB, "Yes", NOW));

        service.commentReplied(comment, reply);

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(ALICE);
        assertThat(saved.getValue().getType()).isEqualTo(NotificationType.COMMENT_REPLY);
        assertThat(saved.getValue().getPayload())
                .isEqualTo(new NotificationPayload(EVENT_ID, comment.getId(), reply.getId(), false));
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().isRead()).isFalse();
    }

    @Test
    void officialReplyIsMarkedOfficial() {
        when(settings.isEnabled(ALICE, NotificationType.COMMENT_REPLY)).thenReturn(true);
        Comment comment = saved(Comment.topLevel(EVENT_ID, ALICE, "Is there parking?", NOW));

        service.commentReplied(comment, saved(comment.officialReply(BOB, "Yes", NOW)));

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(saved.capture());
        assertThat(saved.getValue().getPayload().official()).isTrue();
    }

    @Test
    void replyingToYourOwnCommentCreatesNothing() {
        when(settings.isEnabled(ALICE, NotificationType.COMMENT_REPLY)).thenReturn(true);
        Comment comment = saved(Comment.topLevel(EVENT_ID, ALICE, "Is there parking?", NOW));

        service.commentReplied(comment, saved(comment.reply(ALICE, "Found it", NOW)));

        verify(notifications, never()).save(any());
    }

    @Test
    void replyToACommentWhoseAuthorIsGoneCreatesNothing() {
        Comment comment = saved(Comment.topLevel(EVENT_ID, null, "Is there parking?", NOW));

        service.commentReplied(comment, saved(comment.reply(BOB, "Yes", NOW)));

        verify(notifications, never()).save(any());
    }

    @Test
    void replyCreatesNothingWhenTheAuthorTurnedRepliesOff() {
        when(settings.isEnabled(ALICE, NotificationType.COMMENT_REPLY)).thenReturn(false);
        Comment comment = saved(Comment.topLevel(EVENT_ID, ALICE, "Is there parking?", NOW));

        service.commentReplied(comment, saved(comment.reply(BOB, "Yes", NOW)));

        verify(notifications, never()).save(any());
    }

    @Test
    void cleanupDeletesNotificationsOlderThanNinetyDays() {
        service.deleteOld();

        verify(notifications).deleteCreatedBefore(Instant.parse("2030-03-09T16:00:00Z"));
    }

    private static Comment saved(Comment comment) {
        ReflectionTestUtils.setField(comment, "id", UUID.randomUUID());
        return comment;
    }
}
