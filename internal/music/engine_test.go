package music

import (
	"testing"
)

func TestParseLRCWithTranslation(t *testing.T) {
	raw := "[00:01.20]故事的小黄花\n[00:05.50]从出生那年就飘着\n"
	tr := "[00:01.25]The little yellow flower\n[00:05.50]Floating since the day I was born\n"
	lines := ParseLRC(raw, tr)
	if len(lines) != 2 {
		t.Fatalf("expected 2 lyric lines, got %d", len(lines))
	}
	if lines[0].TimeMs != 1200 || lines[0].Text != "故事的小黄花" || lines[0].Translation != "The little yellow flower" {
		t.Fatalf("unexpected first line: %+v", lines[0])
	}
}

func TestNormalizeAndCompositeIDDeduplicatesAcrossPlatforms(t *testing.T) {
	id1 := makeCompositeID("晴天", "周杰伦")
	id2 := makeCompositeID("晴天 (Live)", "周杰伦 / Jay Chou")
	if id1 != id2 {
		t.Fatalf("expected cross-platform tracks to share composite ID: %s vs %s", id1, id2)
	}
}
