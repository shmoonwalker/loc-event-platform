CREATE TABLE notification (
    id          uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    type        varchar(32) NOT NULL CHECK (type IN ('COMMENT_REPLY')),
    payload     jsonb       NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    read_at     timestamptz
);

-- the inbox, newest first
CREATE INDEX notification_user_id_created_at_idx ON notification (user_id, created_at DESC, id DESC);
-- the unread count for the header bell
CREATE INDEX notification_unread_idx ON notification (user_id) WHERE read_at IS NULL;

-- no row means the type is on
CREATE TABLE notification_setting (
    user_id  uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    type     varchar(32) NOT NULL CHECK (type IN ('COMMENT_REPLY')),
    enabled  boolean     NOT NULL,
    PRIMARY KEY (user_id, type)
);
