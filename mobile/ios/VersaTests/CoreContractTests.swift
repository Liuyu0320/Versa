import Foundation
import XCTest
@testable import Versa

final class CoreContractTests: XCTestCase {
    private var fixtures: [String: Any]!

    override func setUpWithError() throws {
        let bundle = Bundle(for: Self.self)
        guard let url = bundle.url(forResource: "contract_fixtures", withExtension: "json") else {
            XCTFail("missing contract_fixtures.json in VersaTests bundle")
            return
        }
        let data = try Data(contentsOf: url)
        fixtures = try XCTUnwrap(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    private func decodeFixture<T: Decodable>(_ key: String, as type: T.Type) throws -> T {
        let obj = try XCTUnwrap(fixtures[key], "missing fixture key: \(key)")
        let data = try JSONSerialization.data(withJSONObject: obj)
        return try CoreJSON.decoder().decode(type, from: data)
    }

    func testAllGoWireFixturesDecodeCleanly() throws {
        let cfg = try decodeFixture("startCoreConfig", as: CoreStartConfig.self)
        XCTAssertEqual(cfg.deviceId, "android-tv-uuid")

        let ep = try decodeFixture("startCoreResult", as: CoreEndpoint.self)
        XCTAssertTrue(ep.apiBaseUrl.hasPrefix("http://127.0.0.1:"))
        XCTAssertFalse(ep.token.isEmpty)

        let health = try decodeFixture("health", as: Health.self)
        XCTAssertTrue(health.ok)

        let errBody = try decodeFixture("errorBody", as: ErrorBody.self)
        XCTAssertEqual(errBody.error.action, .login)

        let modeInfo = try decodeFixture("modeInfo", as: ModeInfo.self)
        XCTAssertEqual(modeInfo.id, .tvbox)

        let modes = try decodeFixture("modesResponse", as: ModesResponse.self)
        XCTAssertEqual(modes.modes.count, 2)

        let card = try decodeFixture("mediaCard", as: MediaCard.self)
        XCTAssertEqual(card.source, .bili)
        XCTAssertEqual(card.episodeIndex, 1)

        let channels = try decodeFixture("channelsResponse", as: ChannelsResponse.self)
        XCTAssertEqual(channels.channels.count, 2)

        let feed = try decodeFixture("feedPage", as: FeedPage.self)
        XCTAssertEqual(feed.shelves.count, 1)
        XCTAssertEqual(feed.filters.count, 1)

        let detail = try decodeFixture("detail", as: Detail.self)
        XCTAssertEqual(detail.card?.id, "BV1xx411c7mD")
        XCTAssertEqual(detail.routes.count, 1)

        let comments = try decodeFixture("commentPage", as: CommentPage.self)
        XCTAssertEqual(comments.items.count, 1)

        let playReq = try decodeFixture("playRequest", as: PlayRequest.self)
        XCTAssertEqual(playReq.source, .bili)

        let playSession = try decodeFixture("playSession", as: PlaySession.self)
        XCTAssertEqual(playSession.streamKind, .hls)
        XCTAssertEqual(playSession.qualities.count, 1)
        XCTAssertEqual(playSession.subtitles.count, 1)

        let progress = try decodeFixture("progressReport", as: ProgressReport.self)
        XCTAssertEqual(progress.positionSec, 145)

        let interact = try decodeFixture("interaction", as: InteractRequest.self)
        XCTAssertEqual(interact.action, .like)

        let danmaku = try decodeFixture("danmakuPage", as: DanmakuPage.self)
        XCTAssertEqual(danmaku.items.first?.mode, 5)

        let search = try decodeFixture("searchResponse", as: SearchResponse.self)
        XCTAssertEqual(search.sections.first?.source, .bili)

        let suggest = try decodeFixture("suggestResponse", as: SuggestResponse.self)
        XCTAssertEqual(suggest.recent, ["三体"])

        let history = try decodeFixture("historyResponse", as: HistoryResponse.self)
        XCTAssertEqual(history.items.count, 1)

        let sources = try decodeFixture("tvboxSources", as: TVBoxSources.self)
        XCTAssertEqual(sources.subscriptions.count, 1)

        let disk = try decodeFixture("diskListing", as: DiskListing.self)
        XCTAssertEqual(disk.entries.first?.isVideo, true)

        let live = try decodeFixture("liveGroups", as: LiveGroups.self)
        XCTAssertEqual(live.groups.first?.channels.first?.name, "CCTV1")

        let chapter = try decodeFixture("readChapter", as: ReadChapter.self)
        XCTAssertEqual(chapter.paragraphs.count, 2)

        let readProg = try decodeFixture("readProgress", as: ReadProgress.self)
        XCTAssertEqual(readProg.paragraph, 1)

        let auth = try decodeFixture("authStatus", as: AuthStatus.self)
        XCTAssertEqual(auth.modes["bili"]?.signedIn, true)

        let qrStart = try decodeFixture("qrStart", as: QRStart.self)
        XCTAssertEqual(qrStart.userCode, "ABCD-1234")

        let qrPoll = try decodeFixture("qrPoll", as: QRPoll.self)
        XCTAssertEqual(qrPoll.status, "waiting")

        let settings = try decodeFixture("settings", as: VersaSettings.self)
        XCTAssertEqual(settings.hiddenModes, [.tiktok])
        XCTAssertEqual(settings.knownModes.count, 10)

        let upd = try decodeFixture("tvUpdate", as: TVUpdate.self)
        XCTAssertTrue(upd.newer)

        let dl = try decodeFixture("tvDownload", as: TVDownload.self)
        XCTAssertEqual(dl.state, "ready")

        let proxy = try decodeFixture("proxyUpdate", as: ProxyUpdate.self)
        XCTAssertEqual(proxy.proxyUrl, "http://127.0.0.1:7890")

        let peers = try decodeFixture("companionPeers", as: CompanionPeers.self)
        XCTAssertEqual(peers.peers.count, 1)

        let pairReq = try decodeFixture("pairRequest", as: PairRequest.self)
        XCTAssertEqual(pairReq.port, 43220)

        let pairRes = try decodeFixture("pairResult", as: PairResult.self)
        XCTAssertTrue(pairRes.paired)

        let compStatus = try decodeFixture("companionStatus", as: CompanionStatus.self)
        XCTAssertTrue(compStatus.online)

        let bReq = try decodeFixture("bridgeRequest", as: BridgeRequest.self)
        XCTAssertEqual(bReq.method, "webview.eval")

        let bRep = try decodeFixture("bridgeReply", as: BridgeReply.self)
        XCTAssertEqual(bRep.id, "req-1")

        let evObj = try XCTUnwrap(fixtures["eventRemoteSearch"])
        let evData = try JSONSerialization.data(withJSONObject: evObj)
        let evText = String(decoding: evData, as: UTF8.self)
        XCTAssertEqual(CoreEvent.parse(evText), .remoteSearch(query: "三体", mode: "all"))
    }

    func testExtensibleFutureModeDecodesWithoutCrash() throws {
        let json = """
        {"id":"mgtv","name":"MangoTV","label":"芒果TV","accentColor":"#FF6A00","isVertical":false,"ready":true}
        """
        let info = try CoreJSON.decoder().decode(ModeInfo.self, from: Data(json.utf8))
        XCTAssertEqual(info.id.rawValue, "mgtv")
        XCTAssertEqual(info.label, "芒果TV")
        XCTAssertEqual(ModeGroup.group(for: info.id), .extensions)
    }

    func testCastStateEventParsesCorrectly() {
        let json = """
        {"type":"cast.state","payload":{"active":true,"title":"测试电影","transportState":"PLAYING","positionSec":42,"durationSec":120}}
        """
        let event = CoreEvent.parse(json)
        if case .castState(let status) = event {
            XCTAssertTrue(status.active)
            XCTAssertEqual(status.title, "测试电影")
            XCTAssertEqual(status.positionSec, 42)
        } else {
            XCTFail("expected .castState, got \(event)")
        }
    }
}
