import Foundation
import XCTest
@testable import Versa

final class PlaybackAndParserTests: XCTestCase {
    func testLoopbackURLConversionAndPlaylistRewriting() throws {
        let raw = try XCTUnwrap(URL(string: "http://127.0.0.1:43211/s/tok/stream.m3u8"))
        XCTAssertTrue(LoopbackAssetResourceLoader.isLoopbackURL(raw))
        let custom = try XCTUnwrap(LoopbackAssetResourceLoader.customSchemeURL(from: raw))
        XCTAssertEqual(custom.scheme, LoopbackAssetResourceLoader.scheme)
        XCTAssertEqual(LoopbackAssetResourceLoader.originalLoopbackURL(from: custom), raw)

        let remote = try XCTUnwrap(URL(string: "https://example.com/video.mp4"))
        XCTAssertFalse(LoopbackAssetResourceLoader.isLoopbackURL(remote))

        let playlist = """
        #EXTM3U
        #EXT-X-MAP:URI="http://127.0.0.1:43211/s/abc/init.mp4"
        #EXTINF:4.0,
        http://127.0.0.1:43211/s/abc/seg1.m4s
        #EXTINF:4.0,
        http://localhost:43211/s/abc/seg2.m4s
        http://[::1]:43211/s/abc/seg3.m4s
        """
        let rewritten = LoopbackAssetResourceLoader.rewritePlaylist(playlist)
        XCTAssertTrue(rewritten.contains(#"URI="versa-loopback://127.0.0.1:43211/s/abc/init.mp4""#))
        XCTAssertTrue(rewritten.contains("versa-loopback://127.0.0.1:43211/s/abc/seg1.m4s"))
        XCTAssertTrue(rewritten.contains("versa-loopback://localhost:43211/s/abc/seg2.m4s"))
        XCTAssertTrue(rewritten.contains("versa-loopback://[::1]:43211/s/abc/seg3.m4s"))
        XCTAssertFalse(rewritten.contains("http://127.0.0.1"))
    }

    func testContentRangeTotalLengthParsing() {
        XCTAssertEqual(LoopbackAssetResourceLoader.parseTotalLength(fromContentRange: "bytes 0-1023/4096"), 4096)
        XCTAssertNil(LoopbackAssetResourceLoader.parseTotalLength(fromContentRange: "bytes 0-1023/*"))
        XCTAssertNil(LoopbackAssetResourceLoader.parseTotalLength(fromContentRange: nil))
    }

    func testPlaybackMathRules() {
        XCTAssertEqual(PlaybackMath.startPosition(resumeSec: 10, skipIntroSec: 90, skipIntro: true, isLive: false), 90)
        XCTAssertEqual(PlaybackMath.startPosition(resumeSec: 120, skipIntroSec: 90, skipIntro: true, isLive: false), 120)
        XCTAssertEqual(PlaybackMath.startPosition(resumeSec: 120, skipIntroSec: 90, skipIntro: true, isLive: true), 0)

        XCTAssertTrue(PlaybackMath.reachedOutro(positionSec: 575, durationSec: 600, skipOutroSec: 30, skipOutro: true, isLive: false))
        XCTAssertFalse(PlaybackMath.reachedOutro(positionSec: 575, durationSec: 600, skipOutroSec: 30, skipOutro: true, isLive: true))

        // Critical AVPlayer rule: live & HLS MUST keep automaticallyWaitsToMinimizeStalling enabled.
        XCTAssertFalse(PlaybackMath.shouldWaitToMinimizeStalling(isShortForm: true, isLive: false, isHLS: false))
        XCTAssertTrue(PlaybackMath.shouldWaitToMinimizeStalling(isShortForm: true, isLive: true, isHLS: false))
        XCTAssertTrue(PlaybackMath.shouldWaitToMinimizeStalling(isShortForm: true, isLive: false, isHLS: true))
        XCTAssertTrue(PlaybackMath.shouldWaitToMinimizeStalling(isShortForm: false, isLive: false, isHLS: false))

        XCTAssertEqual(PlaybackMath.formatTime(3661), "1:01:01")
        XCTAssertEqual(PlaybackMath.formatTime(65), "01:05")
    }

    func testSubtitleParserVTTAndSRT() {
        let vtt = """
        WEBVTT

        00:00:01.000 --> 00:00:04.500
        <b>Hello</b>
        你好
        """
        let cues = SubtitleParser.parse(vtt)
        XCTAssertEqual(cues.count, 1)
        XCTAssertEqual(SubtitleParser.activeText(in: cues, at: 2.0, bilingual: true), "Hello\n你好")
        XCTAssertEqual(SubtitleParser.activeText(in: cues, at: 2.0, bilingual: false), "Hello")
        XCTAssertEqual(SubtitleParser.activeText(in: cues, at: 5.0, bilingual: true), "")

        let srt = """
        1
        00:01:02,500 --> 00:01:05,000
        测试字幕
        """
        let srtCues = SubtitleParser.parse(srt)
        XCTAssertEqual(srtCues.count, 1)
        XCTAssertEqual(srtCues[0].startSec, 62.5, accuracy: 0.01)
    }

    func testDanmakuFilterKeywordAndDensity() {
        let item = DanmakuItem(timeSec: 1.0, text: "前方剧透高能")
        XCTAssertFalse(DanmakuFilter.shouldShow(item, blockedKeywords: ["剧透"], density: 1.0, index: 0))
        XCTAssertTrue(DanmakuFilter.shouldShow(item, blockedKeywords: ["广告"], density: 1.0, index: 0))
        XCTAssertFalse(DanmakuFilter.shouldShow(item, blockedKeywords: [], density: 0.0, index: 0))
    }

    func testSystemProxyExtractionPrefersTunnelScopedInterface() {
        let settings: [String: Any] = [
            "__SCOPED__": [
                "en0": ["HTTPEnable": 1, "HTTPProxy": "192.168.1.2", "HTTPPort": 8080],
                "utun4": ["HTTPEnable": 1, "HTTPProxy": "127.0.0.1", "HTTPPort": 7890],
            ]
        ]
        XCTAssertEqual(CoreRuntime.proxyURL(fromSystemSettings: settings), "http://127.0.0.1:7890")

        let socksSettings: [String: Any] = [
            "SOCKSEnable": 1,
            "SOCKSProxy": "::1",
            "SOCKSPort": 1080,
        ]
        XCTAssertEqual(CoreRuntime.proxyURL(fromSystemSettings: socksSettings), "socks5://[::1]:1080")
    }
}
