package iqiyi

import (
	"context"
	"testing"
	"time"
)

func TestLiveAPI(t *testing.T) {
	if testing.Short() {
		t.Skip("skipping live network test in -short mode")
	}
	cli := New()
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()

	clips, _, err := cli.ListChannel(ctx, Channels[0].ID, 1)
	if err != nil {
		t.Fatalf("ListChannel failed: %v", err)
	}
	if len(clips) == 0 {
		t.Fatalf("ListChannel returned 0 clips")
	}
	t.Logf("ListChannel: %d clips, first=%s (%s)", len(clips), clips[0].Title, clips[0].ClipID)

	res, _, err := cli.Search(ctx, "狂飙", 1)
	if err != nil {
		t.Fatalf("Search failed: %v", err)
	}
	if len(res) == 0 {
		t.Fatalf("Search returned 0 clips")
	}
	t.Logf("Search: %d clips, first=%s (%s)", len(res), res[0].Title, res[0].ClipID)

	detail, err := cli.Episodes(ctx, res[0].ClipID, res[0].PlayURL)
	if err != nil {
		t.Fatalf("Episodes failed: %v", err)
	}
	if len(detail.Episodes) == 0 {
		t.Fatalf("Episodes returned 0 episodes")
	}
	t.Logf("Episodes: %d eps, first=%s %s", len(detail.Episodes), detail.Episodes[0].Label, detail.Episodes[0].PlayURL)
}
