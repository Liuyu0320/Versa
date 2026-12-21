package app

import (
	"bytes"
	"context"
	"encoding/binary"
	"image"
	"image/color"
	"image/draw"
	_ "image/gif"
	_ "image/jpeg"
	"image/png"
	"io"
	"math"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"

	"github.com/egoist/mygo/ui"
)

// appPrivateDataPath resolves a file or directory path inside the app's
// private system data folder (%APPDATA%\douyin\) instead of next to the exe,
// keeping the executable directory completely clean. If a legacy file/folder
// exists beside the executable, it is automatically migrated on first access.
func appPrivateDataPath(fallbackDir, name string) string {
	dir := strings.TrimSpace(fallbackDir)
	if dir == "" {
		if sf := settingsFile(); sf != "" {
			dir = filepath.Dir(sf)
		}
	}
	if dir == "" {
		if cfg, err := os.UserConfigDir(); err == nil && cfg != "" {
			dir = filepath.Join(cfg, "Douyin")
		}
	}
	if dir == "" {
		return name
	}
	_ = os.MkdirAll(dir, 0o755)
	dst := filepath.Join(dir, name)
	// Auto-migrate any legacy file/folder from beside the executable.
	if exe, err := os.Executable(); err == nil && exe != "" {
		legacy := filepath.Join(filepath.Dir(exe), name)
		if legacy != dst {
			if _, statErr := os.Stat(legacy); statErr == nil {
				if _, dstErr := os.Stat(dst); os.IsNotExist(dstErr) {
					if os.Rename(legacy, dst) != nil {
						if data, rErr := os.ReadFile(legacy); rErr == nil {
							if os.WriteFile(dst, data, 0o600) == nil {
								_ = os.Remove(legacy)
							}
						}
					}
				}
			}
		}
	}
	return dst
}

func customPlatformIconsDir() string {
	return appPrivateDataPath("", "platform-icons")
}

func customPlatformCookiesPath() string {
	return appPrivateDataPath("", "custom-platform-cookies.json")
}

func sanitizeIconKey(id string) string {
	var b strings.Builder
	for _, r := range id {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '-' || r == '_' {
			b.WriteRune(r)
		} else {
			b.WriteByte('_')
		}
	}
	if b.Len() == 0 {
		return "custom"
	}
	return b.String()
}

// customPlatformIcon returns the cached website icon for p (in MyBili squircle
// style), asynchronously fetching it from the platform's web page on first use.
func (a *app) customPlatformIcon(p CustomPlatform) *ui.Bitmap {
	if p.ID == "" {
		return customPlatLogo
	}
	a.customWeb.iconMu.Lock()
	if a.customWeb.icons == nil {
		a.customWeb.icons = make(map[string]*ui.Bitmap)
	}
	if a.customWeb.iconFetching == nil {
		a.customWeb.iconFetching = make(map[string]bool)
	}
	if src, ok := a.customWeb.icons[p.ID]; ok && src != nil {
		a.customWeb.iconMu.Unlock()
		return src
	}
	// Try disk cache synchronously once before hitting network.
	cachePath := filepath.Join(customPlatformIconsDir(), sanitizeIconKey(p.ID)+".png")
	if raw, err := os.ReadFile(cachePath); err == nil && len(raw) > 0 {
		if src, err := ui.DecodeBitmap(raw); err == nil {
			a.customWeb.icons[p.ID] = src
			a.customWeb.iconMu.Unlock()
			return src
		}
	}
	if a.customWeb.iconFetching[p.ID] {
		a.customWeb.iconMu.Unlock()
		return customPlatLogo
	}
	a.customWeb.iconFetching[p.ID] = true
	a.customWeb.iconMu.Unlock()

	plat := p
	go func() {
		pngBytes, err := fetchWebsiteSquircleIcon(plat.URL)
		if err != nil || len(pngBytes) == 0 {
			return
		}
		_ = os.MkdirAll(filepath.Dir(cachePath), 0o755)
		_ = os.WriteFile(cachePath, pngBytes, 0o644)
		src, err := ui.DecodeBitmap(pngBytes)
		if err != nil {
			return
		}
		a.customWeb.iconMu.Lock()
		a.customWeb.icons[plat.ID] = src
		a.customWeb.iconMu.Unlock()
		a.post(func() { a.redraw() })
	}()
	return customPlatLogo
}

var (
	linkTagRe  = regexp.MustCompile(`(?is)<link\b[^>]*>`)
	relAttrRe  = regexp.MustCompile(`(?is)\brel\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))`)
	hrefAttrRe = regexp.MustCompile(`(?is)\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))`)
)

func attrMatch(re *regexp.Regexp, tag string) string {
	m := re.FindStringSubmatch(tag)
	for i := 1; i < len(m); i++ {
		if strings.TrimSpace(m[i]) != "" {
			return strings.TrimSpace(m[i])
		}
	}
	return ""
}

func fetchWebsiteSquircleIcon(rawURL string) ([]byte, error) {
	u, err := url.Parse(normalizeCustomURL(rawURL))
	if err != nil || u.Host == "" {
		return nil, err
	}
	origin := u.Scheme + "://" + u.Host
	client := &http.Client{Timeout: 6 * time.Second}
	ua := "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

	var candidates []string
	// 1. Parse <link rel="apple-touch-icon|icon"> from the landing page HTML.
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	req, _ := http.NewRequestWithContext(ctx, http.MethodGet, u.String(), nil)
	req.Header.Set("User-Agent", ua)
	if resp, err := client.Do(req); err == nil {
		body, _ := io.ReadAll(io.LimitReader(resp.Body, 256<<10))
		resp.Body.Close()
		var touchIcons, normalIcons []string
		for _, tag := range linkTagRe.FindAllString(string(body), 64) {
			rel := strings.ToLower(attrMatch(relAttrRe, tag))
			if !strings.Contains(rel, "icon") {
				continue
			}
			href := attrMatch(hrefAttrRe, tag)
			if href == "" || strings.HasPrefix(href, "data:") || strings.HasSuffix(strings.ToLower(href), ".svg") {
				continue
			}
			if ref, err := url.Parse(href); err == nil {
				resolved := u.ResolveReference(ref).String()
				if strings.Contains(rel, "apple-touch-icon") {
					touchIcons = append(touchIcons, resolved)
				} else {
					normalIcons = append(normalIcons, resolved)
				}
			}
		}
		candidates = append(candidates, touchIcons...)
		candidates = append(candidates, normalIcons...)
	}
	cancel()

	// 2. Standard fallback icon paths on the site origin.
	candidates = append(candidates,
		origin+"/apple-touch-icon.png",
		origin+"/favicon.ico",
		origin+"/favicon.png",
	)

	seen := make(map[string]bool)
	for _, cand := range candidates {
		if cand == "" || seen[cand] {
			continue
		}
		seen[cand] = true
		iconCtx, iconCancel := context.WithTimeout(context.Background(), 5*time.Second)
		ireq, err := http.NewRequestWithContext(iconCtx, http.MethodGet, cand, nil)
		if err != nil {
			iconCancel()
			continue
		}
		ireq.Header.Set("User-Agent", ua)
		ireq.Header.Set("Referer", origin+"/")
		resp, err := client.Do(ireq)
		if err != nil {
			iconCancel()
			continue
		}
		raw, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
		resp.Body.Close()
		iconCancel()
		if resp.StatusCode != http.StatusOK || len(raw) < 32 {
			continue
		}
		img, err := decodeIconImage(raw)
		if err != nil || img == nil {
			continue
		}
		return compositeSquircleIconPNG(img)
	}
	return nil, os.ErrNotExist
}

// decodeIconImage decodes PNG/JPEG/GIF as well as Windows .ico files containing
// an embedded PNG or 32-bit/24-bit DIB bitmap.
func decodeIconImage(raw []byte) (image.Image, error) {
	if img, _, err := image.Decode(bytes.NewReader(raw)); err == nil {
		return img, nil
	}
	// Check ICO header: reserved=0, type=1, count>=1
	if len(raw) < 22 || binary.LittleEndian.Uint16(raw[0:2]) != 0 || binary.LittleEndian.Uint16(raw[2:4]) != 1 {
		return nil, image.ErrFormat
	}
	count := int(binary.LittleEndian.Uint16(raw[4:6]))
	bestIdx := -1
	bestArea := -1
	for i := 0; i < count && 6+(i+1)*16 <= len(raw); i++ {
		off := 6 + i*16
		w := int(raw[off])
		if w == 0 {
			w = 256
		}
		h := int(raw[off+1])
		if h == 0 {
			h = 256
		}
		size := int(binary.LittleEndian.Uint32(raw[off+8 : off+12]))
		imgOff := int(binary.LittleEndian.Uint32(raw[off+12 : off+16]))
		if imgOff < 0 || size <= 0 || imgOff+size > len(raw) {
			continue
		}
		if w*h > bestArea {
			bestArea = w * h
			bestIdx = i
		}
	}
	if bestIdx < 0 {
		return nil, image.ErrFormat
	}
	off := 6 + bestIdx*16
	size := int(binary.LittleEndian.Uint32(raw[off+8 : off+12]))
	imgOff := int(binary.LittleEndian.Uint32(raw[off+12 : off+16]))
	chunk := raw[imgOff : imgOff+size]
	// Embedded PNG inside ICO
	if len(chunk) > 8 && bytes.Equal(chunk[:8], []byte{0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'}) {
		return png.Decode(bytes.NewReader(chunk))
	}
	// Embedded 32-bit/24-bit DIB inside ICO
	if len(chunk) < 40 {
		return nil, image.ErrFormat
	}
	hdrSize := int(binary.LittleEndian.Uint32(chunk[0:4]))
	w := int(int32(binary.LittleEndian.Uint32(chunk[4:8])))
	h := int(int32(binary.LittleEndian.Uint32(chunk[8:12]))) / 2
	bpp := int(binary.LittleEndian.Uint16(chunk[14:16]))
	if w <= 0 || h <= 0 || w > 512 || h > 512 || (bpp != 32 && bpp != 24) {
		return nil, image.ErrFormat
	}
	dst := image.NewNRGBA(image.Rect(0, 0, w, h))
	stride := ((w*bpp + 31) / 32) * 4
	pixOff := hdrSize
	if pixOff+stride*h > len(chunk) {
		return nil, image.ErrFormat
	}
	for y := 0; y < h; y++ {
		srcRow := chunk[pixOff+(h-1-y)*stride:]
		for x := 0; x < w; x++ {
			if bpp == 32 {
				b, g, r, a := srcRow[x*4], srcRow[x*4+1], srcRow[x*4+2], srcRow[x*4+3]
				dst.SetNRGBA(x, y, color.NRGBA{R: r, G: g, B: b, A: a})
			} else {
				b, g, r := srcRow[x*3], srcRow[x*3+1], srcRow[x*3+2]
				dst.SetNRGBA(x, y, color.NRGBA{R: r, G: g, B: b, A: 255})
			}
		}
	}
	return dst, nil
}

// compositeSquircleIconPNG places src centered inside a 128x128 MyBili-style
// silver-white porcelain squircle with crisp transparent corners.
func compositeSquircleIconPNG(src image.Image) ([]byte, error) {
	const size = 128
	dst := image.NewNRGBA(image.Rect(0, 0, size, size))

	// Draw soft porcelain squircle background (radius 28).
	const r = 28.0
	for y := 0; y < size; y++ {
		t := float64(y) / float64(size-1)
		bgR := uint8(252 - t*16)
		bgG := uint8(253 - t*14)
		bgB := uint8(255 - t*10)
		for x := 0; x < size; x++ {
			dx := math.Max(0, math.Abs(float64(x)-float64(size-1)/2)-(float64(size)/2-r))
			dy := math.Max(0, math.Abs(float64(y)-float64(size-1)/2)-(float64(size)/2-r))
			dist := math.Hypot(dx, dy)
			if dist > r+0.7 {
				continue
			}
			alpha := uint8(255)
			if dist > r-0.7 {
				f := (r + 0.7 - dist) / 1.4
				if f < 0 {
					f = 0
				}
				if f > 1 {
					f = 1
				}
				alpha = uint8(f * 255)
			}
			// Subtle 1px inner border
			if dist > r-1.5 && dist <= r {
				dst.SetNRGBA(x, y, color.NRGBA{R: 218, G: 224, B: 235, A: alpha})
			} else {
				dst.SetNRGBA(x, y, color.NRGBA{R: bgR, G: bgG, B: bgB, A: alpha})
			}
		}
	}

	// Scale src cleanly into a 78x78 centered box using bilinear sampling.
	const target = 78
	sb := src.Bounds()
	sw, sh := sb.Dx(), sb.Dy()
	if sw > 0 && sh > 0 {
		scale := math.Min(float64(target)/float64(sw), float64(target)/float64(sh))
		dw := max(1, int(math.Round(float64(sw)*scale)))
		dh := max(1, int(math.Round(float64(sh)*scale)))
		ox := (size - dw) / 2
		oy := (size - dh) / 2
		iconImg := image.NewNRGBA(image.Rect(0, 0, dw, dh))
		for y := 0; y < dh; y++ {
			sy := float64(y) * float64(sh-1) / math.Max(1, float64(dh-1))
			y0 := int(sy)
			y1 := min(sh-1, y0+1)
			fy := sy - float64(y0)
			for x := 0; x < dw; x++ {
				sx := float64(x) * float64(sw-1) / math.Max(1, float64(dw-1))
				x0 := int(sx)
				x1 := min(sw-1, x0+1)
				fx := sx - float64(x0)
				c00 := color.NRGBAModel.Convert(src.At(sb.Min.X+x0, sb.Min.Y+y0)).(color.NRGBA)
				c10 := color.NRGBAModel.Convert(src.At(sb.Min.X+x1, sb.Min.Y+y0)).(color.NRGBA)
				c01 := color.NRGBAModel.Convert(src.At(sb.Min.X+x0, sb.Min.Y+y1)).(color.NRGBA)
				c11 := color.NRGBAModel.Convert(src.At(sb.Min.X+x1, sb.Min.Y+y1)).(color.NRGBA)
				lerp := func(a, b, c, d uint8) uint8 {
					top := float64(a)*(1-fx) + float64(b)*fx
					bot := float64(c)*(1-fx) + float64(d)*fx
					return uint8(math.Round(top*(1-fy) + bot*fy))
				}
				iconImg.SetNRGBA(x, y, color.NRGBA{
					R: lerp(c00.R, c10.R, c01.R, c11.R),
					G: lerp(c00.G, c10.G, c01.G, c11.G),
					B: lerp(c00.B, c10.B, c01.B, c11.B),
					A: lerp(c00.A, c10.A, c01.A, c11.A),
				})
			}
		}
		draw.Draw(dst, image.Rect(ox, oy, ox+dw, oy+dh), iconImg, image.Point{}, draw.Over)
	}

	var buf bytes.Buffer
	if err := png.Encode(&buf, dst); err != nil {
		return nil, err
	}
	return buf.Bytes(), nil
}
