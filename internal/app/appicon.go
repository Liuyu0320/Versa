package app

import (
	_ "embed"
	"strings"

	"github.com/egoist/mygo/ui"
)

//go:embed versa_icon_porcelain.png
var versaIconPorcelainPNG []byte

//go:embed versa_icon_aurora.png
var versaIconAuroraPNG []byte

//go:embed versa_icon_amber.png
var versaIconAmberPNG []byte

//go:embed versa_icon_obsidian.png
var versaIconObsidianPNG []byte

type versaIconStyle struct {
	ID   string
	Name string
	Sub  string
	PNG  []byte
	Bmp  *ui.Bitmap
}

var versaIconStyles = []versaIconStyle{
	{
		ID:   "porcelain",
		Name: "瓷白声画",
		Sub:  "经典蓝青",
		PNG:  versaIconPorcelainPNG,
		Bmp:  mustDecodeBitmap(versaIconPorcelainPNG),
	},
	{
		ID:   "aurora",
		Name: "极光紫粉",
		Sub:  "柔和星云",
		PNG:  versaIconAuroraPNG,
		Bmp:  mustDecodeBitmap(versaIconAuroraPNG),
	},
	{
		ID:   "amber",
		Name: "暖阳琥珀",
		Sub:  "落日暖金",
		PNG:  versaIconAmberPNG,
		Bmp:  mustDecodeBitmap(versaIconAmberPNG),
	},
	{
		ID:   "obsidian",
		Name: "暗夜曜石",
		Sub:  "深色流光",
		PNG:  versaIconObsidianPNG,
		Bmp:  mustDecodeBitmap(versaIconObsidianPNG),
	},
}

func normalizeAppIconStyle(id string) string {
	id = strings.ToLower(strings.TrimSpace(id))
	for _, st := range versaIconStyles {
		if st.ID == id {
			return st.ID
		}
	}
	return versaIconStyles[0].ID
}

func versaIconFor(id string) versaIconStyle {
	want := normalizeAppIconStyle(id)
	for _, st := range versaIconStyles {
		if st.ID == want {
			return st
		}
	}
	return versaIconStyles[0]
}

func (a *app) applyAppIconStyle(id string) {
	norm := normalizeAppIconStyle(id)
	a.appIconStyle = norm
	if a.win == nil {
		return
	}
	st := versaIconFor(norm)
	setNativeAppIconPNG(st.PNG)
}
