package main

import (
	"fmt"
	"testing"
	"time"
)

type communityResp struct {
	ID      string
	Name    string
	Mine    bool
	Members int
	Groups  []struct {
		ID      string
		Name    string
		Members int
		Joined  bool
	}
}

func TestCommunities(t *testing.T) {
	base := testServer(t)
	n := time.Now().UnixNano() % 10_000_000
	ana := signUp(t, base, fmt.Sprintf("+1780%07d", n), "Ana")
	ben := signUp(t, base, fmt.Sprintf("+1781%07d", n), "Ben")
	cy := signUp(t, base, fmt.Sprintf("+1782%07d", n), "Cy")

	var g1, g2 groupResp
	if code := post(t, base+"/v1/groups", ana.token, map[string]any{"name": "Parents", "members": []string{ben.id}}, &g1); code != 200 && code != 201 {
		t.Fatalf("create group: %d", code)
	}
	if code := post(t, base+"/v1/groups", ben.token, map[string]any{"name": "Teachers", "members": []string{ana.id}}, &g2); code != 200 && code != 201 {
		t.Fatalf("create group: %d", code)
	}

	// Ana isn't an admin of Ben's group, so she can't put it in her community.
	if code := post(t, base+"/v1/communities", ana.token, map[string]any{"name": "School", "groups": []string{g1.ID, g2.ID}}, nil); code != 400 {
		t.Fatalf("added a group she doesn't run: %d", code)
	}
	var c communityResp
	if code := post(t, base+"/v1/communities", ana.token, map[string]any{"name": "School", "groups": []string{g1.ID}}, &c); code != 201 ||
		!c.Mine || len(c.Groups) != 1 || c.Members != 2 {
		t.Fatalf("create: %d %+v", code, c)
	}

	// Ben is in through the group; Cy isn't.
	var list []communityResp
	if code := get(t, base+"/v1/communities", ben.token, &list); code != 200 || len(list) != 1 || list[0].Mine || !list[0].Groups[0].Joined {
		t.Fatalf("ben's list: %d %+v", code, list)
	}
	if code := get(t, base+"/v1/communities/"+c.ID, cy.token, nil); code != 404 {
		t.Fatalf("outsider saw the community: %d", code)
	}

	// Only the owner announces; members get it live.
	ws := dial(t, base, ben.token)
	if code := post(t, base+"/v1/communities/"+c.ID+"/announcements", ben.token, map[string]string{"body": "hi"}, nil); code != 403 {
		t.Fatalf("member announced: %d", code)
	}
	if code := post(t, base+"/v1/communities/"+c.ID+"/announcements", ana.token, map[string]string{"body": "No school Friday"}, nil); code != 201 {
		t.Fatalf("announce: %d", code)
	}
	readType(t, ws, "community_announcement")
	var anns []struct{ Body string }
	if code := get(t, base+"/v1/communities/"+c.ID+"/announcements", ben.token, &anns); code != 200 || len(anns) != 1 || anns[0].Body != "No school Friday" {
		t.Fatalf("announcements: %d %+v", code, anns)
	}

	// A group can only be in one community.
	if code := post(t, base+"/v1/communities", ana.token, map[string]any{"name": "Again", "groups": []string{g1.ID}}, nil); code != 400 {
		t.Fatalf("group in two communities: %d", code)
	}

	// Removing the group takes Ben out; deleting the community leaves the group.
	if code := do(t, "DELETE", base+"/v1/communities/"+c.ID+"/groups/"+g1.ID, ana.token, nil, &c); code != 200 || len(c.Groups) != 0 {
		t.Fatalf("remove group: %d %+v", code, c)
	}
	if code := get(t, base+"/v1/communities/"+c.ID, ben.token, nil); code != 404 {
		t.Fatalf("ben still in after the group left: %d", code)
	}
	if code := do(t, "DELETE", base+"/v1/communities/"+c.ID, ana.token, nil, nil); code != 204 {
		t.Fatalf("delete: %d", code)
	}
	if code := get(t, base+"/v1/groups/"+g1.ID, ana.token, nil); code != 200 {
		t.Fatalf("group gone with the community: %d", code)
	}
}
