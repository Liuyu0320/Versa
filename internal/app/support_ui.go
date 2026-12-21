package app

import (
	_ "embed"

	"github.com/egoist/mygo/ui"
)

//go:embed support_wechat.png
var supportWechatPNG []byte

//go:embed support_alipay.png
var supportAlipayPNG []byte

var (
	supportWechatBmp = mustDecodeBitmap(supportWechatPNG)
	supportAlipayBmp   = mustDecodeBitmap(supportAlipayPNG)
	iconSettingsCoffee = strokeIcon(`<path d="M17 8h1.5a2.5 2.5 0 0 1 0 5H17"/><path d="M5 8h12v7a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4V8z"/><path d="M8.5 3.5c0 1 .7 1.3.7 2.3"/><path d="M12.5 3.5c0 1 .7 1.3.7 2.3"/>`)
)

func (a *app) settingsSupportBody(s *settingsUI) {
	c := s.c

	// Intro appreciation card harmonized with Versa's theme
	ui.Column(c.Key("support-hero")).Padding(18, 20).Gap(10).Radius(12).
		Background(pal.raised).Border(1, pal.hairline).Children(func() {
		ui.Row(c).Gap(12).AlignItems(ui.Center).Children(func() {
			if bmp := versaIconFor(a.appIconStyle).Bmp; bmp != nil {
				ui.Image(c, bmp).Size(42, 42).Radius(10)
			}
			ui.Column(c).Gap(3).Grow(1).MinWidth(0).Children(func() {
				ui.Text(c, tl("感谢使用 Versa")).FontSize(15).FontWeight(700).TextColor(pal.strong)
				ui.Text(c, tl("如果觉得 Versa 顺手好用，欢迎扫码请作者喝杯咖啡，支持项目持续迭代与维护。")).
					FontSize(12.5).TextColor(pal.muted)
			})
		})
	})

	// Side-by-side harmonized WeChat & Alipay QR cards
	ui.Row(c.Key("support-qr-row")).Gap(16).Margin(14, 0, 0, 0).AlignItems(ui.Stretch).Children(func() {
		renderQRCard := func(key, title, sub, accentHex string, bmp *ui.Bitmap) {
			acc := ui.Hex(accentHex)
			ui.Column(c.Key(key)).Grow(1).Padding(18, 16, 16, 16).Gap(12).Radius(14).
				AlignItems(ui.Center).Background(pal.raised).Border(1, pal.hairline).Children(func() {
				// Top platform pill header
				ui.Row(c).Height(26).PaddingX(12).Gap(6).Radius(13).AlignItems(ui.Center).
					Background(acc.Alpha(0.12)).Border(1, acc.Alpha(0.32)).Children(func() {
					ui.Box(c).Size(7, 7).Radius(4).Background(acc)
					ui.Text(c, tl(title)).FontSize(12.5).FontWeight(600).TextColor(acc).SingleLine()
				})

				// Crisp pure-white rounded QR container (scannable in both light & dark themes)
				ui.Box(c).Size(196, 196).Radius(14).Padding(8).Center().
					Background(ui.Hex("#FFFFFF")).Border(1, acc.Alpha(0.28)).
					Shadow(0, 6, 18, -8, pal.cardShadow).Children(func() {
					if bmp != nil {
						ui.Image(c, bmp).Size(180, 180).Radius(8)
					}
				})

				ui.Text(c, tl(sub)).FontSize(12).FontWeight(600).TextColor(pal.strong).SingleLine()
			})
		}

		renderQRCard("support-wechat-card", "微信支付", "微信扫一扫支持作者", "#07C160", supportWechatBmp)
		renderQRCard("support-alipay-card", "支付宝", "支付宝扫一扫支持作者", "#1677FF", supportAlipayBmp)
	})

	ui.Row(c.Key("support-note")).Margin(14, 0, 0, 0).Justify(ui.Center).Children(func() {
		ui.Text(c, tl("Versa 遵循 Apache-2.0 协议完全免费开源，所有赞赏均为自愿，感谢每一份鼓励")).
			FontSize(11.5).TextColor(pal.faint)
	})
}
