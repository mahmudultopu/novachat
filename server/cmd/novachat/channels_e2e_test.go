package main

import (
	"fmt"
	"net/url"
	"testing"
	"time"
)

type channelResp struct {
	ID          string
	Name        string
	Description string
	Followers   int
	Mine        bool
	Following   bool
}

type postResp struct {
	ID         string
	Body       string
	CreatedAt  time.Time `json:"created_at"`
	Reactions  map[string]int
	MyReaction string `json:"my_reaction"`
}

func TestChannels(t *testing.T) {
	base := testServer(t)
	n := time.Now().UnixNano() % 10_000_000
	ana := signUp(t, base, fmt.Sprintf("+1770%07d", n), "Ana")
	ben := signUp(t, base, fmt.Sprintf("+1771%07d", n), "Ben")
	name := fmt.Sprintf("Dhaka Weather %d", n)

	var c channelResp
	if code := post(t, base+"/v1/channels", ana.token, map[string]string{"name": " ", "description": ""}, nil); code != 400 {
		t.Fatalf("blank name accepted: %d", code)
	}
	if code := post(t, base+"/v1/channels", ana.token, map[string]string{"name": name, "description": "Rain or shine"}, &c); code != 201 || !c.Mine || c.Following {
		t.Fatalf("create: %d %+v", code, c)
	}

	// Ben finds it by name and reads it before following.
	var found []channelResp
	if code := get(t, base+"/v1/channels/search?q="+url.QueryEscape(name), ben.token, &found); code != 200 || len(found) != 1 || found[0].ID != c.ID || found[0].Mine {
		t.Fatalf("search: %d %+v", code, found)
	}
	if code := get(t, base+"/v1/channels/search?q="+url.QueryEscape("%"), ben.token, &found); code != 200 {
		t.Fatalf("search with a wildcard: %d", code)
	}
	var posts []postResp
	if code := get(t, base+"/v1/channels/"+c.ID+"/posts", ben.token, &posts); code != 200 || len(posts) != 0 {
		t.Fatalf("empty posts: %d %+v", code, posts)
	}

	// Only the owner posts; followers get a live frame.
	if code := do(t, "PUT", base+"/v1/channels/"+c.ID+"/follow", ben.token, nil, &c); code != 200 || !c.Following || c.Followers != 1 {
		t.Fatalf("follow: %d %+v", code, c)
	}
	ws := dial(t, base, ben.token)
	if code := post(t, base+"/v1/channels/"+c.ID+"/posts", ben.token, map[string]string{"body": "hi"}, nil); code != 403 {
		t.Fatalf("follower posted: %d", code)
	}
	var p postResp
	if code := post(t, base+"/v1/channels/"+c.ID+"/posts", ana.token, map[string]string{"body": "Sunny today"}, &p); code != 201 || p.Body != "Sunny today" {
		t.Fatalf("post: %d %+v", code, p)
	}
	readType(t, ws, "channel_post")

	// Reactions are counted; changing one replaces it.
	for _, e := range []string{"👍", "❤️"} {
		if code := do(t, "PUT", base+"/v1/channels/"+c.ID+"/posts/"+p.ID+"/reaction", ben.token, map[string]string{"emoji": e}, nil); code != 204 {
			t.Fatalf("react: %d", code)
		}
	}
	if code := get(t, base+"/v1/channels/"+c.ID+"/posts", ben.token, &posts); code != 200 || len(posts) != 1 ||
		posts[0].Reactions["❤️"] != 1 || posts[0].Reactions["👍"] != 0 || posts[0].MyReaction != "❤️" {
		t.Fatalf("posts after react: %d %+v", code, posts)
	}

	// Ben's list has it; after unfollowing it doesn't.
	var mine []channelResp
	if code := get(t, base+"/v1/channels", ben.token, &mine); code != 200 || len(mine) != 1 {
		t.Fatalf("list: %d %+v", code, mine)
	}
	if code := do(t, "DELETE", base+"/v1/channels/"+c.ID+"/follow", ben.token, nil, &c); code != 200 || c.Following || c.Followers != 0 {
		t.Fatalf("unfollow: %d %+v", code, c)
	}
	if code := get(t, base+"/v1/channels", ben.token, &mine); code != 200 || len(mine) != 0 {
		t.Fatalf("list after unfollow: %d %+v", code, mine)
	}

	// Only the owner edits, deletes posts and deletes the channel.
	if code := do(t, "PATCH", base+"/v1/channels/"+c.ID, ben.token, map[string]string{"name": "Mine now"}, nil); code != 403 {
		t.Fatalf("follower renamed: %d", code)
	}
	if code := do(t, "DELETE", base+"/v1/channels/"+c.ID+"/posts/"+p.ID, ana.token, nil, nil); code != 204 {
		t.Fatalf("delete post: %d", code)
	}
	if code := do(t, "DELETE", base+"/v1/channels/"+c.ID, ana.token, nil, nil); code != 204 {
		t.Fatalf("delete channel: %d", code)
	}
	if code := get(t, base+"/v1/channels/"+c.ID, ben.token, nil); code != 404 {
		t.Fatalf("deleted channel still there: %d", code)
	}
}
