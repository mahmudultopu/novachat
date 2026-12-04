-- Communities bring related groups together under one name, with an
-- announcements feed that reaches everyone in any of its groups. Group
-- chats stay end-to-end encrypted as before; announcements are written by
-- the community's owner for all its members, and stored like channel posts.
CREATE TABLE communities (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name        text NOT NULL,
    description text NOT NULL DEFAULT '',
    owner_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- A group belongs to at most one community.
CREATE TABLE community_groups (
    community_id uuid NOT NULL REFERENCES communities (id) ON DELETE CASCADE,
    group_id     uuid NOT NULL UNIQUE REFERENCES groups (id) ON DELETE CASCADE,
    added_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (community_id, group_id)
);

CREATE TABLE community_announcements (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    community_id uuid NOT NULL REFERENCES communities (id) ON DELETE CASCADE,
    body         text NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX community_announcements_idx ON community_announcements (community_id, created_at DESC);
