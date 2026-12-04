// Package communities groups related group chats under one name, with an
// announcements feed for everyone in them. Membership comes from the
// groups: anyone in one of a community's groups is in the community. Only
// the owner posts announcements and links groups, and only groups they are
// an admin of.
package communities

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/mahmudultopu/novachat/server/internal/auth"
	"github.com/mahmudultopu/novachat/server/internal/chat"
	"github.com/mahmudultopu/novachat/server/internal/httpx"
)

const (
	maxNameRunes = 60
	maxDescRunes = 500
	maxPostRunes = 4000
	// MaxGroups is how many groups one community can hold.
	MaxGroups = 50
	pageSize  = 50
)

type Group struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Members int    `json:"members"`
	// Joined: you're in this group, so it's in your chats.
	Joined bool `json:"joined"`
}

type Community struct {
	ID          string    `json:"id"`
	Name        string    `json:"name"`
	Description string    `json:"description"`
	CreatedAt   time.Time `json:"created_at"`
	Mine        bool      `json:"mine"`
	// Members counts different people across all its groups.
	Members int     `json:"members"`
	Groups  []Group `json:"groups"`
}

type Announcement struct {
	ID          string    `json:"id"`
	CommunityID string    `json:"community_id"`
	Body        string    `json:"body"`
	CreatedAt   time.Time `json:"created_at"`
}

var (
	errNotFound  = errors.New("community not found")
	errForbidden = errors.New("only the community's owner can do that")
)

type badRequest struct{ code, msg string }

func (e badRequest) Error() string { return e.msg }

type Handlers struct {
	DB   *pgxpool.Pool
	Hub  *chat.Hub
	Auth *auth.Handlers
}

func (h *Handlers) Register(mux *http.ServeMux) {
	req := func(f http.HandlerFunc) http.Handler { return h.Auth.Require(f) }
	mux.Handle("POST /v1/communities", req(h.create))
	mux.Handle("GET /v1/communities", req(h.list))
	mux.Handle("GET /v1/communities/{id}", req(h.get))
	mux.Handle("PATCH /v1/communities/{id}", req(h.update))
	mux.Handle("DELETE /v1/communities/{id}", req(h.remove))
	mux.Handle("PUT /v1/communities/{id}/groups/{group}", req(h.addGroup))
	mux.Handle("DELETE /v1/communities/{id}/groups/{group}", req(h.removeGroup))
	mux.Handle("GET /v1/communities/{id}/announcements", req(h.announcements))
	mux.Handle("POST /v1/communities/{id}/announcements", req(h.announce))
}

// load returns the community as userID sees it. Only its owner and people
// in its groups can see it.
func (h *Handlers) load(ctx context.Context, id, userID string) (Community, error) {
	if !auth.IsUUID(id) {
		return Community{}, errNotFound
	}
	var c Community
	var owner string
	err := h.DB.QueryRow(ctx, `SELECT id::text, name, description, created_at, owner_id::text,
			(SELECT count(DISTINCT m.user_id) FROM group_members m JOIN community_groups cg ON cg.group_id = m.group_id
				WHERE cg.community_id = c.id)::int
		FROM communities c WHERE id = $1`, id).Scan(&c.ID, &c.Name, &c.Description, &c.CreatedAt, &owner, &c.Members)
	if errors.Is(err, pgx.ErrNoRows) {
		return Community{}, errNotFound
	}
	if err != nil {
		return Community{}, err
	}
	c.Mine = owner == userID
	rows, err := h.DB.Query(ctx, `SELECT g.id::text, g.name,
			(SELECT count(*) FROM group_members m WHERE m.group_id = g.id)::int,
			EXISTS (SELECT 1 FROM group_members m WHERE m.group_id = g.id AND m.user_id = $2)
		FROM community_groups cg JOIN groups g ON g.id = cg.group_id
		WHERE cg.community_id = $1 ORDER BY cg.added_at`, id, userID)
	if err != nil {
		return Community{}, err
	}
	c.Groups, err = pgx.CollectRows(rows, pgx.RowToStructByPos[Group])
	if err != nil {
		return Community{}, err
	}
	if !c.Mine && !anyJoined(c.Groups) {
		return Community{}, errNotFound
	}
	return c, nil
}

func anyJoined(gs []Group) bool {
	for _, g := range gs {
		if g.Joined {
			return true
		}
	}
	return false
}

func (h *Handlers) create(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Name        string   `json:"name"`
		Description string   `json:"description"`
		Groups      []string `json:"groups"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	name, desc, ok := valid(w, req.Name, req.Description)
	if !ok {
		return
	}
	if len(req.Groups) > MaxGroups {
		httpx.Error(w, http.StatusBadRequest, "too_many_groups", "a community can have at most 50 groups")
		return
	}
	ctx := r.Context()
	me := auth.UserID(ctx)
	tx, err := h.DB.Begin(ctx)
	if err != nil {
		internalError(w, err)
		return
	}
	defer tx.Rollback(ctx)
	var id string
	if err := tx.QueryRow(ctx, `INSERT INTO communities (name, description, owner_id) VALUES ($1, $2, $3) RETURNING id::text`,
		name, desc, me).Scan(&id); err != nil {
		internalError(w, err)
		return
	}
	for _, g := range req.Groups {
		if err := link(ctx, tx, id, g, me); err != nil {
			writeErr(w, err)
			return
		}
	}
	if err := tx.Commit(ctx); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusCreated)
}

// link adds a group to a community. You must be an admin of the group, and
// it can't already be in a community.
func link(ctx context.Context, tx pgx.Tx, communityID, groupID, me string) error {
	if !auth.IsUUID(groupID) {
		return badRequest{"bad_group", "no such group"}
	}
	var role string
	err := tx.QueryRow(ctx, `SELECT role FROM group_members WHERE group_id = $1 AND user_id = $2`, groupID, me).Scan(&role)
	if errors.Is(err, pgx.ErrNoRows) {
		return badRequest{"bad_group", "you can only add groups you're in"}
	}
	if err != nil {
		return err
	}
	if role != "admin" {
		return badRequest{"not_group_admin", "only a group's admins can add it to a community"}
	}
	var n int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM community_groups WHERE community_id = $1`, communityID).Scan(&n); err != nil {
		return err
	}
	if n >= MaxGroups {
		return badRequest{"too_many_groups", "a community can have at most 50 groups"}
	}
	_, err = tx.Exec(ctx, `INSERT INTO community_groups (community_id, group_id) VALUES ($1, $2)`, communityID, groupID)
	var pgErr *pgconn.PgError
	if errors.As(err, &pgErr) && pgErr.Code == "23505" {
		return badRequest{"already_in_community", "that group is already in a community"}
	}
	return err
}

// list is every community you own or are in through one of its groups.
func (h *Handlers) list(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	me := auth.UserID(ctx)
	rows, err := h.DB.Query(ctx, `SELECT c.id::text FROM communities c WHERE c.owner_id = $1
		OR EXISTS (SELECT 1 FROM community_groups cg JOIN group_members m ON m.group_id = cg.group_id
			WHERE cg.community_id = c.id AND m.user_id = $1)
		ORDER BY c.created_at`, me)
	if err != nil {
		internalError(w, err)
		return
	}
	ids, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		internalError(w, err)
		return
	}
	out := []Community{}
	for _, id := range ids {
		c, err := h.load(ctx, id, me)
		if errors.Is(err, errNotFound) {
			continue
		}
		if err != nil {
			internalError(w, err)
			return
		}
		out = append(out, c)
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
	if _, err := h.DB.Exec(ctx, `UPDATE communities SET name = $2, description = $3 WHERE id = $1`, id, name, desc); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

// remove deletes the community. Its groups stay as ordinary groups.
func (h *Handlers) remove(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if err := h.owned(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	if _, err := h.DB.Exec(ctx, `DELETE FROM communities WHERE id = $1`, id); err != nil {
		internalError(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *Handlers) addGroup(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	me := auth.UserID(ctx)
	id := r.PathValue("id")
	if err := h.owned(ctx, id, me); err != nil {
		writeErr(w, err)
		return
	}
	tx, err := h.DB.Begin(ctx)
	if err != nil {
		internalError(w, err)
		return
	}
	defer tx.Rollback(ctx)
	if err := link(ctx, tx, id, r.PathValue("group"), me); err != nil {
		writeErr(w, err)
		return
	}
	if err := tx.Commit(ctx); err != nil {
		internalError(w, err)
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

func (h *Handlers) removeGroup(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if err := h.owned(ctx, id, auth.UserID(ctx)); err != nil {
		writeErr(w, err)
		return
	}
	group := r.PathValue("group")
	if !auth.IsUUID(group) {
		httpx.Error(w, http.StatusNotFound, "not_found", "that group isn't in this community")
		return
	}
	tag, err := h.DB.Exec(ctx, `DELETE FROM community_groups WHERE community_id = $1 AND group_id = $2`, id, group)
	if err != nil {
		internalError(w, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, http.StatusNotFound, "not_found", "that group isn't in this community")
		return
	}
	h.respond(w, r, id, http.StatusOK)
}

func (h *Handlers) announcements(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	id := r.PathValue("id")
	if _, err := h.load(ctx, id, auth.UserID(ctx)); err != nil {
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
	rows, err := h.DB.Query(ctx, `SELECT id::text, community_id::text, body, created_at FROM community_announcements
		WHERE community_id = $1 AND created_at < $2 ORDER BY created_at DESC LIMIT $3`, id, before, pageSize)
	if err != nil {
		internalError(w, err)
		return
	}
	out, err := pgx.CollectRows(rows, pgx.RowToStructByPos[Announcement])
	if err != nil {
		internalError(w, err)
		return
	}
	httpx.JSON(w, http.StatusOK, out)
}

func (h *Handlers) announce(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Body string `json:"body"`
	}
	if !httpx.Decode(w, r, &req) {
		return
	}
	body := strings.TrimSpace(req.Body)
	switch {
	case body == "":
		httpx.Error(w, http.StatusBadRequest, "empty_post", "write something to announce")
		return
	case utf8.RuneCountInString(body) > maxPostRunes:
		httpx.Error(w, http.StatusBadRequest, "post_too_long", "announcements can be at most 4000 characters")
		return
	}
	ctx := r.Context()
	me := auth.UserID(ctx)
	id := r.PathValue("id")
	if err := h.owned(ctx, id, me); err != nil {
		writeErr(w, err)
		return
	}
	a := Announcement{CommunityID: id, Body: body}
	if err := h.DB.QueryRow(ctx, `INSERT INTO community_announcements (community_id, body) VALUES ($1, $2) RETURNING id::text, created_at`,
		id, body).Scan(&a.ID, &a.CreatedAt); err != nil {
		internalError(w, err)
		return
	}
	h.notify(ctx, id, me, a)
	httpx.JSON(w, http.StatusCreated, a)
}

// notify tells everyone in the community's groups about a new announcement.
func (h *Handlers) notify(ctx context.Context, id, owner string, a Announcement) {
	rows, err := h.DB.Query(ctx, `SELECT DISTINCT m.user_id::text FROM group_members m
		JOIN community_groups cg ON cg.group_id = m.group_id WHERE cg.community_id = $1`, id)
	if err != nil {
		slog.Error("community members failed", "err", err)
		return
	}
	ids, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		slog.Error("community members failed", "err", err)
		return
	}
	frame, _ := json.Marshal(map[string]any{"type": "community_announcement", "announcement": a})
	seen := map[string]bool{}
	for _, uid := range append(ids, owner) {
		if !seen[uid] {
			seen[uid] = true
			h.Hub.Publish(ctx, uid, frame)
		}
	}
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
		httpx.Error(w, http.StatusBadRequest, "bad_name", "give the community a name")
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
	var br badRequest
	switch {
	case errors.Is(err, errNotFound):
		httpx.Error(w, http.StatusNotFound, "not_found", "community not found")
	case errors.Is(err, errForbidden):
		httpx.Error(w, http.StatusForbidden, "not_owner", err.Error())
	case errors.As(err, &br):
		httpx.Error(w, http.StatusBadRequest, br.code, br.msg)
	default:
		internalError(w, err)
	}
}

func internalError(w http.ResponseWriter, err error) {
	slog.Error("community request failed", "err", err)
	httpx.Error(w, http.StatusInternalServerError, "internal", "something went wrong")
}
