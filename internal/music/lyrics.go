package music

import (
	"regexp"
	"sort"
	"strconv"
	"strings"
)

var lrcTagRe = regexp.MustCompile(`\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]`)

// ParseLRC parses standard LRC text and optional translated LRC into sorted LyricLines.
func ParseLRC(raw string, translated string) []LyricLine {
	mainLines := parseSingleLRC(raw)
	if len(mainLines) == 0 {
		return nil
	}
	if strings.TrimSpace(translated) != "" {
		tLines := parseSingleLRC(translated)
		if len(tLines) > 0 {
			tMap := make(map[int64]string, len(tLines))
			for _, tl := range tLines {
				if tl.Text != "" {
					tMap[tl.TimeMs] = tl.Text
				}
			}
			for i := range mainLines {
				if tr, ok := tMap[mainLines[i].TimeMs]; ok {
					mainLines[i].Translation = tr
					continue
				}
				// Tolerate +/- 150ms drift between original and translated LRC.
				for _, tl := range tLines {
					diff := tl.TimeMs - mainLines[i].TimeMs
					if diff < 0 {
						diff = -diff
					}
					if diff <= 150 && tl.Text != "" {
						mainLines[i].Translation = tl.Text
						break
					}
				}
			}
		}
	}
	return mainLines
}

func parseSingleLRC(raw string) []LyricLine {
	if strings.TrimSpace(raw) == "" {
		return nil
	}
	var out []LyricLine
	for _, line := range strings.Split(raw, "\n") {
		line = strings.TrimSpace(line)
		if line == "" {
			continue
		}
		matches := lrcTagRe.FindAllStringSubmatchIndex(line, -1)
		if len(matches) == 0 {
			continue
		}
		text := strings.TrimSpace(lrcTagRe.ReplaceAllString(line, ""))
		if text == "" {
			continue
		}
		for _, m := range matches {
			minStr := line[m[2]:m[3]]
			secStr := line[m[4]:m[5]]
			var msVal int64
			if m[6] >= 0 && m[7] >= 0 {
				frac := line[m[6]:m[7]]
				if len(frac) == 1 {
					frac += "00"
				} else if len(frac) == 2 {
					frac += "0"
				} else if len(frac) > 3 {
					frac = frac[:3]
				}
				v, _ := strconv.ParseInt(frac, 10, 64)
				msVal = v
			}
			mins, _ := strconv.ParseInt(minStr, 10, 64)
			secs, _ := strconv.ParseInt(secStr, 10, 64)
			ts := mins*60_000 + secs*1000 + msVal
			out = append(out, LyricLine{TimeMs: ts, Text: text})
		}
	}
	sort.SliceStable(out, func(i, j int) bool {
		return out[i].TimeMs < out[j].TimeMs
	})
	// Deduplicate identical timestamps.
	if len(out) <= 1 {
		return out
	}
	dedup := make([]LyricLine, 0, len(out))
	for _, item := range out {
		if n := len(dedup); n > 0 && dedup[n-1].TimeMs == item.TimeMs {
			if dedup[n-1].Text == item.Text {
				continue
			}
			if dedup[n-1].Translation == "" {
				dedup[n-1].Translation = item.Text
				continue
			}
		}
		dedup = append(dedup, item)
	}
	return dedup
}
