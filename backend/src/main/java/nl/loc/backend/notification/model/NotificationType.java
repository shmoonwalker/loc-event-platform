package nl.loc.backend.notification.model;

public enum NotificationType {
    /** Someone else replied to the member's comment, official admin replies included. */
    COMMENT_REPLY,
    /** A saved show changed date, time or place, was cancelled, is no longer available, or was hidden by an admin. */
    SAVED_EVENT_CHANGED,
    /** A saved show has a date tomorrow, Amsterdam time. */
    SAVED_EVENT_REMINDER,
    /** An organizer the member follows has a newly published show. */
    FOLLOWED_ORGANIZER_NEW_EVENT
}
