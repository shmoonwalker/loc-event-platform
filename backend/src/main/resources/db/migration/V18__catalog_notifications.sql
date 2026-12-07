ALTER TABLE notification DROP CONSTRAINT notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check CHECK (type IN (
    'COMMENT_REPLY', 'SAVED_EVENT_CHANGED', 'SAVED_EVENT_REMINDER', 'FOLLOWED_ORGANIZER_NEW_EVENT'));

ALTER TABLE notification_setting DROP CONSTRAINT notification_setting_type_check;
ALTER TABLE notification_setting ADD CONSTRAINT notification_setting_type_check CHECK (type IN (
    'COMMENT_REPLY', 'SAVED_EVENT_CHANGED', 'SAVED_EVENT_REMINDER', 'FOLLOWED_ORGANIZER_NEW_EVENT'));

-- the same change never notifies a member twice; NULL (comment replies) never conflicts
ALTER TABLE notification ADD COLUMN dedupe_key text;
CREATE UNIQUE INDEX notification_dedupe_idx ON notification (user_id, type, dedupe_key);

-- how far the backend has read publication.change_log
CREATE TABLE notification_cursor (
    name           text   PRIMARY KEY,
    last_sequence  bigint NOT NULL
);
