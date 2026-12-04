-- Channels: one-way updates that anyone can follow. Unlike chats they are
-- not end-to-end encrypted, because a post is meant for everyone who
-- follows. Followers stay private: a channel's owner sees how many there
-- are, never who.
CREATE TABLE channels (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name        text NOT NULL,
    description text NOT NULL DEFAULT '',
    owner_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX channels_owner_idx ON channels (owner_id);

CREATE TABLE channel_followers (
    channel_id  uuid NOT NULL REFERENCES channels (id) ON DELETE CASCADE,
    user_id     uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    followed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (channel_id, user_id)
);
CREATE INDEX channel_followers_user_idx ON channel_followers (user_id);

CREATE TABLE channel_posts (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    channel_id uuid NOT NULL REFERENCES channels (id) ON DELETE CASCADE,
    body       text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX channel_posts_channel_idx ON channel_posts (channel_id, created_at DESC);

CREATE TABLE channel_reactions (
    post_id uuid NOT NULL REFERENCES channel_posts (id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    emoji   text NOT NULL,
    PRIMARY KEY (post_id, user_id)
);
