import CoreImage.CIFilterBuiltins
import SwiftUI
import UIKit
import WebKit

struct AuthLoginSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore
    let mode: Mode

    @State private var qrStart: QRStart?
    @State private var qrStatusText = ""
    @State private var qrError: String?
    @State private var isStartingQR = false
    @State private var pollTask: Task<Void, Never>?
    @State private var showWebLogin = false
    @State private var showManualImport = false
    @State private var manualCookieText = ""
    @State private var isImporting = false

    private var authState: AuthModeStatus {
        store.authStatus.modes[mode.rawValue] ?? AuthModeStatus()
    }

    private var webSite: WebLoginSite? {
        WebLoginSite.forMode(mode)
    }

    var body: some View {
        NavigationStack {
            List {
                Section("账号状态 · \(mode.fallbackLabel)") {
                    HStack {
                        ModeIconView(mode: mode, size: 36)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(authState.signedIn ? "已登录" : "未登录")
                                .font(.headline)
                                .foregroundStyle(authState.signedIn ? .green : .primary)
                            if !authState.account.isEmpty {
                                Text(authState.account)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                        if authState.signedIn {
                            Button("退出登录", role: .destructive) {
                                Task { await store.logout(mode: mode) }
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                }

                if let webSite {
                    Section("应用内网页登录（推荐）") {
                        Button {
                            showWebLogin = true
                        } label: {
                            Label("打开 \(mode.fallbackLabel) 官方登录页", systemImage: "safari.fill")
                        }
                        Text("登录完成后自动提取会话 Cookie 并安全保存至本机私有沙盒目录。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                Section("扫码 / 设备码登录") {
                    if isStartingQR {
                        HStack {
                            ProgressView()
                            Text("正在生成二维码…")
                        }
                    } else if let qr = qrStart {
                        VStack(spacing: 12) {
                            if let qrImg = generateQRCode(from: qr.qrUrl.isEmpty ? qr.verificationUrl : qr.qrUrl) {
                                Image(uiImage: qrImg)
                                    .interpolation(.none)
                                    .resizable()
                                    .scaledToFit()
                                    .frame(width: 196, height: 196)
                                    .padding(10)
                                    .background(.white, in: RoundedRectangle(cornerRadius: 12))
                            }
                            if !qr.userCode.isEmpty {
                                VStack(spacing: 4) {
                                    Text("设备验证码")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    Text(qr.userCode)
                                        .font(.title2.bold().monospaced())
                                        .textSelection(.enabled)
                                }
                            }
                            if !qr.verificationUrl.isEmpty, let url = URL(string: qr.verificationUrl) {
                                Link(destination: url) {
                                    Label("在 Safari 中打开验证页", systemImage: "arrow.up.right.square")
                                }
                                .buttonStyle(.borderedProminent)
                            }
                            Text(qrStatusText.isEmpty ? qr.hint : qrStatusText)
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.center)
                            Button("刷新二维码") {
                                Task { await startQR() }
                            }
                            .font(.caption)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                    } else {
                        Button {
                            Task { await startQR() }
                        } label: {
                            Label("获取二维码 / 设备登录码", systemImage: "qrcode")
                        }
                        if let qrError {
                            Text(qrError)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }

                Section("手动导入 Cookie / 会话") {
                    DisclosureGroup("粘贴 Cookie 或 JSON", isExpanded: $showManualImport) {
                        TextEditor(text: $manualCookieText)
                            .font(.caption.monospaced())
                            .frame(minHeight: 100)
                        Button {
                            Task { await submitManualImport() }
                        } label: {
                            if isImporting {
                                ProgressView()
                            } else {
                                Text("导入凭证")
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(manualCookieText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isImporting)
                    }
                }
            }
            .navigationTitle("\(mode.fallbackLabel) 登录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
            .sheet(isPresented: $showWebLogin) {
                if let webSite {
                    InteractiveWebLoginSheet(site: webSite) { cookies in
                        Task { await importWebCookies(cookies) }
                    }
                }
            }
            .onDisappear {
                pollTask?.cancel()
            }
        }
    }

    private func startQR() async {
        guard let client = store.client else { return }
        pollTask?.cancel()
        isStartingQR = true
        qrError = nil
        defer { isStartingQR = false }
        do {
            let started = try await client.qrStart(mode: mode)
            qrStart = started
            qrStatusText = started.hint.isEmpty ? "请使用官方 App 扫码确认" : started.hint
            beginPolling(sessionId: started.sessionId, baseInterval: max(2, started.pollIntervalSec))
        } catch {
            qrError = error.localizedDescription
        }
    }

    private func beginPolling(sessionId: String, baseInterval: Int) {
        pollTask?.cancel()
        pollTask = Task {
            guard let client = store.client else { return }
            var interval = baseInterval
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(interval))
                guard !Task.isCancelled else { break }
                do {
                    let poll = try await client.qrPoll(mode: mode, sessionId: sessionId)
                    if poll.slowDown { interval = min(interval + 2, 10) }
                    if !poll.qrUrl.isEmpty { qrStart?.qrUrl = poll.qrUrl }
                    if !poll.message.isEmpty { qrStatusText = poll.message }
                    if poll.isDone {
                        await store.refreshAuthStatus()
                        store.showToast("\(mode.fallbackLabel) 登录成功")
                        dismiss()
                        return
                    }
                    if poll.isDead {
                        qrStatusText = poll.message.isEmpty ? "二维码已失效，请点击刷新" : poll.message
                        return
                    }
                } catch {
                    qrStatusText = error.localizedDescription
                }
            }
        }
    }

    private func importWebCookies(_ cookies: [WebAuthCookie]) async {
        guard let client = store.client else { return }
        showWebLogin = false
        do {
            _ = try await client.importAuth(mode: mode, cookies: cookies)
            await store.refreshAuthStatus()
            store.showToast("\(mode.fallbackLabel) 登录成功")
            dismiss()
        } catch {
            store.showToast("导入登录失败：\(error.localizedDescription)")
        }
    }

    private func submitManualImport() async {
        guard let client = store.client else { return }
        isImporting = true
        defer { isImporting = false }
        do {
            _ = try await client.importAuthRaw(mode: mode, rawText: manualCookieText)
            await store.refreshAuthStatus()
            store.showToast("\(mode.fallbackLabel) 凭证导入成功")
            dismiss()
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func generateQRCode(from text: String) -> UIImage? {
        guard !text.isEmpty else { return nil }
        let context = CIContext()
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let scaled = output.transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        guard let cg = context.createCGImage(scaled, from: scaled.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}

/// Interactive WKWebView login sheet that detects session cookies automatically
/// once the user completes official web sign-in.
struct InteractiveWebLoginSheet: View {
    @Environment(\.dismiss) private var dismiss
    let site: WebLoginSite
    let onCookiesCaptured: ([WebAuthCookie]) -> Void

    @State private var statusMessage = "请在网页中完成登录，登录成功后会自动同步"
    @State private var triggerExtract = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Text(statusMessage)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 6)
                    .frame(maxWidth: .infinity)
                    .background(Color(.secondarySystemBackground))

                LoginWebViewRepresentable(
                    site: site,
                    triggerExtract: $triggerExtract,
                    onCaptured: { cookies in
                        onCookiesCaptured(cookies)
                        dismiss()
                    }
                )
            }
            .navigationTitle("\(site.mode.fallbackLabel) 网页登录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("已完成登录") {
                        triggerExtract = true
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct LoginWebViewRepresentable: UIViewRepresentable {
    let site: WebLoginSite
    @Binding var triggerExtract: Bool
    let onCaptured: ([WebAuthCookie]) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(site: site, onCaptured: onCaptured)
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        let view = WKWebView(frame: .zero, configuration: config)
        view.customUserAgent = NativeReverseBridge.desktopUserAgent
        view.navigationDelegate = context.coordinator
        context.coordinator.webView = view
        if let url = URL(string: site.loginURL) {
            view.load(URLRequest(url: url))
        }
        return view
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        if triggerExtract {
            let coordinator = context.coordinator
            Task { @MainActor in
                triggerExtract = false
                coordinator.checkCookies(in: uiView)
            }
        }
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate {
        let site: WebLoginSite
        let onCaptured: ([WebAuthCookie]) -> Void
        weak var webView: WKWebView?
        private var captured = false

        init(site: WebLoginSite, onCaptured: @escaping ([WebAuthCookie]) -> Void) {
            self.site = site
            self.onCaptured = onCaptured
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            checkCookies(in: webView)
        }

        func checkCookies(in webView: WKWebView) {
            guard !captured else { return }
            let store = webView.configuration.websiteDataStore.httpCookieStore
            Task { @MainActor in
                let cookies = await store.allCookies()
                if let extracted = site.extractImportCookies(from: cookies), !captured {
                    captured = true
                    onCaptured(extracted)
                }
            }
        }
    }
}
