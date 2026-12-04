// Package channels runs Channels: one-way updates that anyone can find and
// follow. The owner posts; followers read and react. Posts are meant for
// everyone who follows, so unlike chats they are stored as plain text, and
// the app says so. Followers stay private: the owner only sees a count.
package channels

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/mahmudultopu/novachat/server/internal/auth"
	"github.com/mahmudultopu/novachat/server/internal/chat"
	"github.com/mahmudultopu/novachat/server/internal/httpx"
)

const (
	maxNameRunes  = 60
	maxDescRunes  = 500
	maxPostRunes  = 4000
	maxEmojiRunes = 8
	// MaxOwned is how many channels one person can run.
	MaxOwned  = 10
	pageSize  = 50
	maxSearch = 30
)

type Channel struct {
	ID          string    `json:"id"`
	Name        string    `json:"name"`
	Description string    `json:"description"`
	CreatedAt   time.Time `json:"created_at"`
	Followers   int       `json:"followers"`
	// Mine: you run this channel. Following: you follow it.
	Mine      bool `json:"mine"`
	Following bool `json:"following"`
	// LastPostAt is when the newest post went up, for sorting the list.
	LastPostAt *time.Time `json:"last_post_at,omitempty"`
}

type Post struct {
	ID        string         `json:"id"`
	ChannelID string         `json:"channel_id"`
	Body      string         `json:"body"`
	CreatedAt time.Time      `json:"created_at"`
	Reactions map[string]int `json:"reactions"`
	// MyReaction is the emoji you reacted with, if any.
	MyReaction string `json:"my_reaction,omitempty"`
}

var (
	errNotFound  = errors.New("channel not found")
	errForbidden = errors.New("only the channel's owner can do that")
)

type Handlers struct {
	DB   *pgxpool.Pool
	Hub  *chat.Hub
	Auth *auth.Handlers
}

func (h *Handlers) Register(mux *http.ServeMux) {
	req := func(f http.HandlerFunc) http.Handler { return h.Auth.Require(f) }
	mux.Handle("POST /v1/channels", req(h.create))
	mux.Handle("GET /v1/channels", req(h.list))
	mux.Handle("GET /v1/channels/search", req(h.search))
	mux.Handle("GET /v1/channels/{id}", req(h.get))
	mux.Handle("PATCH /v1/channels/{id}", req(h.update))
	mux.Handle("DELETE /v1/channels/{id}", req(h.remove))
	mux.Handle("PUT /v1/channels/{id}/follow", req(h.follow))
	mux.Handle("DELETE /v1/channels/{id}/follow", req(h.unfollow))
	mux.Handle("GET /v1/channels/{id}/posts", req(h.posts))
	mux.Handle("POST /v1/channels/{id}/posts", req(h.post))
	mux.Handle("DELETE /v1/channels/{id}/posts/{post}", req(h.deletePost))
	mux.Handle("PUT /v1/channels/{id}/posts/{post}/reaction", req(h.react))
}

const channelCols = `c.id::text, c.name, c.description, c.created_at,
	(SELECT count(*) FROM channel_followers f WHERE f.channel_id = c.id)::int,
	c.owner_id = $1,
	EXISTS (SELECT 1 FROM channel_followers f WHERE f.channel_id = c.id AND f.user_id = $1),
	(SELECT max(p.created_at) FROM channel_posts p WHERE p.channel_id = c.id)`

func scanChannels(rows pgx.Rows) ([]Channel, error) {
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Channel, error) {
		var c Channel
		err := row.Scan(&c.ID, &c.Name, &c.Description, &c.CreatedAt, &c.Followers, &c.Mine, &c.Following, &c.LastPostAt)
		return c, err
	})
}

func (h *Handlers) load(ctx context.Context, id, me string) (Channel, error) {
	if !auth.IsUUID(id) {
		return Channel{}, errNotFound
	}
	rows, err := h.DB.Query(ctx, `SELECT `+channelCols+` FROM channels c WHERE c.id = $2`, me, id)
	if err != nil {
		return Channel{}, err
	}
	list, err := scanChannels(rows)
	if err != nil {
		return Channel{}, err
	}
	if len(list) == 0 {
		return Channel{}, errNotFound
	}
	return list[0], nil
}

func (h *Handlers) create(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Name        string `json:"name"`
		Description string `json:"description"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	name, desc, ok := valid(w, req.Name, req.Description)
	if !ok {
		return
	}
	ctx := r.Context()
	me := auth.UserID(ctx)
	var owned int
	if err := h.DB.QueryRow(ctx, `SELECT count(*) FROM channels WHERE owner_id = $1`, me).Scan(&owned); err != nil {
		internalError(w, err)
		return
	}
	if owned >= MaxOwned {
		httpx.Error(w, http.StatusConflict, "too_many_channels", "you can run up to 10 channels")
		return
	}
	var id string
	if err := h.DB.QueryRow(ctx, `INSERT INTO channels (name, description, owner_id) VALUES ($1, $2, $3) RETURNING id::text`,
		name, desc, me).Scan(&id); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusCreated)
}

// list is the channels you run or follow, the most recently active first.
func (h *Handlers) list(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	rows, err := h.DB.Query(ctx, `SELECT `+channelCols+` FROM channels c
		WHERE c.owner_id = $1 OR EXISTS (SELECT 1 FROM channel_followers f WHERE f.channel_id = c.id AND f.user_id = $1)
		ORDER BY 8 DESC NULLS LAST, c.created_at DESC`, auth.UserID(ctx))
	if err != nil {
		internalError(w, err)
		return
	}
	out, err := scanChannels(rows)
	if err != nil {
		internalError(w, err)
		return
	}
	httpx.JSON(w, http.StatusOK, out)
}

// search finds channels by name, the most followed first. With no query it
// lists the most followed channels, for browsing.
func (h *Handlers) search(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	if utf8.RuneCountInString(q) > maxNameRunes {
		q = string([]rune(q)[:maxNameRunes])
	}
	// Treat the query as plain text, not a LIKE pattern.
	pattern := "%" + strings.NewReplacer(`\`, `\\`, "%", `\%`, "_", `\_`).Replace(q) + "%"
	rows, err := h.DB.Query(ctx, `SELECT `+channelCols+` FROM channels c
		WHERE c.name ILIKE $2 OR c.description ILIKE $2
		ORDER BY 5 DESC, c.created_at DESC LIMIT $3`, auth.UserID(ctx), pattern, maxSearch)
	if err != nil {
		internalError(w, err)
		return
	}
	out, err := scanChannels(rows)
	if err != nil {
		internalError(w, err)
		return
	}
	httpx.JSON(w, http.StatusOK, out)
}

func (h *Handlers) get(w http.ResponseWriter, r *http.Request) {
	h.respond(w, r, r.PathValue("id"), http.StatusOK)
}

func (h *Handlers) update(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Name        string `json:"name"`
		Description string `json:"description"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	name, desc, ok := valid(w, req.Name, req.Description)
	if !ok {
		return
	}
	ctx := r.Context()
	id := r.PathValue("id")
	if err := h.owned(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	if _, err := h.DB.Exec(ctx, `UPDATE channels SET name = $2, description = $3 WHERE id = $1`, id, name, desc); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

func (h *Handlers) remove(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if err := h.owned(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	if _, err := h.DB.Exec(ctx, `DELETE FROM channels WHERE id = $1`, id); err != nil {
		internalError(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *Handlers) follow(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if _, err := h.load(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	if _, err := h.DB.Exec(ctx, `INSERT INTO channel_followers (channel_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING`,
		id, auth.UserID(ctx)); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

func (h *Handlers) unfollow(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if _, err := h.load(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	if _, err := h.DB.Exec(ctx, `DELETE FROM channel_followers WHERE channel_id = $1 AND user_id = $2`, id, auth.UserID(ctx)); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

// posts pages backwards through a channel, newest first. Anyone can read a
// channel before following it, like a public page.
func (h *Handlers) posts(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	me := auth.UserID(ctx)
	id := r.PathValue("id")
	if _, err := h.load(ctx, id, me); err != nil {
		writeErr(w, err)
		return
	}
	before := time.Now().Add(time.Minute)
	if b := r.URL.Query().Get("before"); b != "" {
		t, err := time.Parse(time.RFC3339Nano, b)
		if err != nil {
			httpx.Error(w, http.StatusBadRequest, "bad_before", "before must be an RFC 3339 time")
			return
		}
		before = t
	}
	limit := pageSize
	if l, err := strconv.Atoi(r.URL.Query().Get("limit")); err == nil && l > 0 && l < pageSize {
		limit = l
	}
	rows, err := h.DB.Query(ctx, `SELECT p.id::text, p.channel_id::text, p.body, p.created_at,
			COALESCE((SELECT jsonb_object_agg(emoji, n) FROM (SELECT emoji, count(*) AS n FROM channel_reactions
				WHERE post_id = p.id GROUP BY emoji) x), '{}'::jsonb),
			COALESCE((SELECT emoji FROM channel_reactions WHERE post_id = p.id AND user_id = $1), '')
		FROM channel_posts p WHERE p.channel_id = $2 AND p.created_at < $3
		ORDER BY p.created_at DESC LIMIT $4`, me, id, before, limit)
	if err != nil {
		internalError(w, err)
		return
	}
	out, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Post, error) {
		var p Post
		var reactions []byte
		if err := row.Scan(&p.ID, &p.ChannelID, &p.Body, &p.CreatedAt, &reactions, &p.MyReaction); err != nil {
			return p, err
		}
		p.Reactions = map[string]int{}
		return p, json.Unmarshal(reactions, &p.Reactions)
	})
	if err != nil {
		internalError(w, err)
		return
	}
	httpx.JSON(w, http.StatusOK, out)
}

func (h *Handlers) post(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Body string `json:"body"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	body := strings.TrimSpace(req.Body)
	switch {
	case body == "":
		httpx.Error(w, http.StatusBadRequest, "empty_post", "write something to post")
		return
	case utf8.RuneCountInString(body) > maxPostRunes:
		httpx.Error(w, http.StatusBadRequest, "post_too_long", "posts can be at most 4000 characters")
		return
	}
	ctx := r.Context()
	me := auth.UserID(ctx)
	id := r.PathValue("id")
	if err := h.owned(ctx, id, me); err != nil {
		writeErr(w, err)
		return
	}
	p := Post{ChannelID: id, Body: body, Reactions: map[string]int{}}
	if err := h.DB.QueryRow(ctx, `INSERT INTO channel_posts (channel_id, body) VALUES ($1, $2) RETURNING id::text, created_at`,
		id, body).Scan(&p.ID, &p.CreatedAt); err != nil {
		internalError(w, err)
		return
	}
	h.notify(ctx, id, me, p)
	httpx.JSON(w, http.StatusCreated, p)
}

// notify tells followers' phones that a channel has a new post, so the
// Channels list updates while the app is open.
func (h *Handlers) notify(ctx context.Context, channelID, owner string, p Post) {
	rows, err := h.DB.Query(ctx, `SELECT user_id::text FROM channel_followers WHERE channel_id = $1`, channelID)
	if err != nil {
		slog.Error("channel followers failed", "err", err)
		return
	}
	ids, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		slog.Error("channel followers failed", "err", err)
		return
	}
	frame, _ := json.Marshal(map[string]any{"type": "channel_post", "post": p})
	for _, uid := range append(ids, owner) {
		h.Hub.Publish(ctx, uid, frame)
	}
}

func (h *Handlers) deletePost(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if err := h.owned(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	post := r.PathValue("post")
	if !auth.IsUUID(post) {
		httpx.Error(w, http.StatusNotFound, "not_found", "post not found")
		return
	}
	tag, err := h.DB.Exec(ctx, `DELETE FROM channel_posts WHERE id = $1 AND channel_id = $2`, post, id)
	if err != nil {
		internalError(w, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, http.StatusNotFound, "not_found", "post not found")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// react sets your reaction to a post; an empty emoji takes it back.
// Reactions are counted, never shown with names.
func (h *Handlers) react(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Emoji string `json:"emoji"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	emoji := strings.TrimSpace(req.Emoji)
	if utf8.RuneCountInString(emoji) > maxEmojiRunes {
		httpx.Error(w, http.StatusBadRequest, "bad_emoji", "react with one emoji")
		return
	}
	ctx := r.Context()
	me := auth.UserID(ctx)
	id, post := r.PathValue("id"), r.PathValue("post")
	if !auth.IsUUID(id) || !auth.IsUUID(post) {
		httpx.Error(w, http.StatusNotFound, "not_found", "post not found")
		return
	}
	var exists bool
	if err := h.DB.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM channel_posts WHERE id = $1 AND channel_id = $2)`, post, id).Scan(&exists); err != nil {
		internalError(w, err)
		return
	}
	if !exists {
		httpx.Error(w, http.StatusNotFound, "not_found", "post not found")
		return
	}
	var err error
	if emoji == "" {
		_, err = h.DB.Exec(ctx, `DELETE FROM channel_reactions WHERE post_id = $1 AND user_id = $2`, post, me)
	} else {
		_, err = h.DB.Exec(ctx, `INSERT INTO channel_reactions (post_id, user_id, emoji) VALUES ($1, $2, $3)
			ON CONFLICT (post_id, user_id) DO UPDATE SET emoji = EXCLUDED.emoji`, post, me, emoji)
	}
	if err != nil {
		internalError(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *Handlers) owned(ctx context.Context, id, me string) error {
	c, err := h.load(ctx, id, me)
	if err != nil {
		return err
	}
	if !c.Mine {
		return errForbidden
	}
	return nil
}

func (h *Handlers) respond(w http.ResponseWriter, r *http.Request, id string, status int) {
	c, err := h.load(r.Context(), id, auth.UserID(r.Context()))
	if err != nil {
		writeErr(w, err)
		return
	}
	httpx.JSON(w, status, c)
}

func valid(w http.ResponseWriter, name, desc string) (string, string, bool) {
	name, desc = strings.TrimSpace(name), strings.TrimSpace(desc)
	switch {
	case name == "":
		httpx.Error(w, http.StatusBadRequest, "bad_name", "give the channel a name")
	case utf8.RuneCountInString(name) > maxNameRunes:
		httpx.Error(w, http.StatusBadRequest, "bad_name", "names can be at most 60 characters")
	case utf8.RuneCountInString(desc) > maxDescRunes:
		httpx.Error(w, http.StatusBadRequest, "bad_description", "descriptions can be at most 500 characters")
	default:
		return name, desc, true
	}
	return "", "", false
}

func writeErr(w http.ResponseWriter, err error) {
	switch {
	case errors.Is(err, errNotFound):
		httpx.Error(w, http.StatusNotFound, "not_found", "channel not found")
	case errors.Is(err, errForbidden):
		httpx.Error(w, http.StatusForbidden, "not_owner", err.Error())
	default:
		internalError(w, err)
	}
}

func internalError(w http.ResponseWriter, err error) {
	slog.Error("channel request failed", "err", err)
	httpx.Error(w, http.StatusInternalServerError, "internal", "something went wrong")
}
