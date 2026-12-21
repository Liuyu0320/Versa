package app

import (
	_ "embed"

	"github.com/egoist/mygo/ui"
)

//go:embed logo.png
var logoPNG []byte

// logo is the Douyin mode icon, at the top left beside its name.
var logo = mustDecodeBitmap(logoPNG)

//go:embed hongguo_logo.png
var hongguoLogoPNG []byte

// hongguoLogo is the Hongguo mode icon.
var hongguoLogo = mustDecodeBitmap(hongguoLogoPNG)

//go:embed tiktok_logo.png
var tiktokLogoPNG []byte

// tiktokLogo is the TikTok mode icon.
var tiktokLogo = mustDecodeBitmap(tiktokLogoPNG)

//go:embed bili_logo.png
var biliLogoPNG []byte

// biliLogo is the Bilibili mode icon.
var biliLogo = mustDecodeBitmap(biliLogoPNG)

//go:embed youtube_logo.png
var youtubeLogoPNG []byte

// youtubeLogo is the YouTube mode icon.
var youtubeLogo = mustDecodeBitmap(youtubeLogoPNG)

//go:embed renren_logo.png
var renrenLogoPNG []byte

// renrenLogo is the Renren mode icon.
var renrenLogo = mustDecodeBitmap(renrenLogoPNG)

//go:embed tvbox_logo.png
var tvboxLogoPNG []byte

// tvboxLogo is the TVbox mode icon.
var tvboxLogo = mustDecodeBitmap(tvboxLogoPNG)

//go:embed fanqie_logo.png
var fanqieLogoPNG []byte

// fanqieLogo is the Fanqie mode icon.
var fanqieLogo = mustDecodeBitmap(fanqieLogoPNG)

//go:embed plat_huya.png
var platHuyaPNG []byte

//go:embed plat_douyu.png
var platDouyuPNG []byte

//go:embed plat_bili.png
var platBiliPNG []byte

//go:embed plat_douyin.png
var platDouyinPNG []byte

var (
	platHuyaLogo   = mustDecodeBitmap(platHuyaPNG)
	platDouyuLogo  = mustDecodeBitmap(platDouyuPNG)
	platBiliLogo   = mustDecodeBitmap(platBiliPNG)
	platDouyinLogo = mustDecodeBitmap(platDouyinPNG)
)

//go:embed live_logo.png
var liveLogoPNG []byte

// liveLogo is the Live mode icon.
var liveLogo = mustDecodeBitmap(liveLogoPNG)

//go:embed ximalaya_logo.png
var ximalayaLogoPNG []byte

// ximalayaLogo is the Ximalaya mode icon.
var ximalayaLogo = mustDecodeBitmap(ximalayaLogoPNG)

//go:embed music_logo.png
var musicLogoPNG []byte

// musicLogo is the aggregated Music mode icon.
var musicLogo = mustDecodeBitmap(musicLogoPNG)

//go:embed custom_logo.png
var customPlatLogoPNG []byte

// customPlatLogo is the default icon for user-added custom platforms.
var customPlatLogo = mustDecodeBitmap(customPlatLogoPNG)

//go:embed mgtv_logo.png
var mgtvLogoPNG []byte

// mgtvLogo is the native MangoTV mode icon.
var mgtvLogo = mustDecodeBitmap(mgtvLogoPNG)

//go:embed tencent_logo.png
var tencentLogoPNG []byte

// tencentLogo is the native Tencent Video mode icon.
var tencentLogo = mustDecodeBitmap(tencentLogoPNG)

//go:embed iqiyi_logo.png
var iqiyiLogoPNG []byte

// iqiyiLogo is the native iQIYI mode icon.
var iqiyiLogo = mustDecodeBitmap(iqiyiLogoPNG)

func mustDecodeBitmap(data []byte) *ui.Bitmap {
	b, err := ui.DecodeBitmap(data)
	if err != nil {
		panic(err)
	}
	return b
}
