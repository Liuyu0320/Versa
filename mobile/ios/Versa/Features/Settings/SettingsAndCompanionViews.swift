@preconcurrency import AVFoundation
import SwiftUI

struct SettingsView: View {
    @Bindable var store: AppStore

    @State private var proxyInput = ""
    @State private var blockWordInput = ""
    @State private var showCrashLog = false

    private var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.2"
    }

    var body: some View {
        List {
            Section("外观与主题") {
                Picker("主题风格", selection: Binding(
                    get: { store.settings.theme },
                    set: { val in
                        var s = store.settings
                        s.theme = val
                        s.oledBlack = (val == "oled")
                        Task { await store.saveSettings(s) }
                    }
                )) {
                    Text("深邃暗色").tag("dark")
                    Text("OLED 纯黑").tag("oled")
                    Text("浅色明亮").tag("light")
                }

                Picker("启动默认平台", selection: Binding(
                    get: { store.settings.defaultMode },
                    set: { val in
                        var s = store.settings
                        s.defaultMode = val
                        Task { await store.saveSettings(s) }
                    }
                )) {
                    ForEach(store.modes.filter { !store.hiddenModeSet.contains($0.id) }) { info in
                        Text(info.label).tag(info.id)
                    }
                }

                NavigationLink {
                    PlatformManagementView(store: store)
                } label: {
                    Label("平台显示与扩展管理", systemImage: "square.grid.2x2")
                }
            }

            Section("播放体验") {
                Toggle("自动连播下一集 / 下一条", isOn: settingBinding(\.autoNext))
                Toggle("自动跳过片头片尾", isOn: settingBinding(\.skipIntroOutro))
                Toggle("短视频流跳过直播", isOn: settingBinding(\.skipLive))
                Toggle("强制回环代理绕过（推荐开启）", isOn: Binding(
                    get: { store.player.forceLoopbackBypass },
                    set: { store.player.forceLoopbackBypass = $0 }
                ))
                Picker("TikTok 地区", selection: settingBinding(\.tiktokRegion)) {
                    ForEach(["US", "JP", "GB", "SG", "KR", "TW", "HK"], id: \.self) { code in
                        Text(code).tag(code)
                    }
                }
            }

            Section("弹幕与字幕") {
                Toggle("显示弹幕", isOn: settingBinding(\.danmaku))
                if store.settings.danmaku {
                    HStack {
                        Text("弹幕密度")
                        Slider(value: settingBinding(\.danmakuDensity), in: 0.2...1.0, step: 0.1)
                        Text("\(Int(store.settings.danmakuDensity * 100))%")
                            .font(.caption.monospacedDigit())
                    }
                    HStack {
                        Text("弹幕不透明度")
                        Slider(value: settingBinding(\.danmakuOpacity), in: 0.3...1.0, step: 0.05)
                        Text("\(Int(store.settings.danmakuOpacity * 100))%")
                            .font(.caption.monospacedDigit())
                    }
                    HStack {
                        TextField("添加弹幕屏蔽词…", text: $blockWordInput)
                        Button("添加") {
                            let w = blockWordInput.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !w.isEmpty else { return }
                            var s = store.settings
                            if !s.danmakuBlock.contains(w) { s.danmakuBlock.append(w) }
                            blockWordInput = ""
                            Task { await store.saveSettings(s) }
                        }
                    }
                    if !store.settings.danmakuBlock.isEmpty {
                        ForEach(store.settings.danmakuBlock, id: \.self) { kw in
                            Text(kw)
                                .swipeActions {
                                    Button(role: .destructive) {
                                        var s = store.settings
                                        s.danmakuBlock.removeAll { $0 == kw }
                                        Task { await store.saveSettings(s) }
                                    } label: {
                                        Label("删除", systemImage: "trash")
                                    }
                                }
                        }
                    }
                }

                Toggle("显示字幕", isOn: settingBinding(\.subtitles))
                Toggle("优先中英双语字幕", isOn: settingBinding(\.subtitleBilingual))
            }

            Section("网络与海外代理（TikTok / YouTube）") {
                let sysProxy = CoreRuntime.currentSystemProxyURL()
                HStack {
                    Text("iOS 系统代理")
                    Spacer()
                    Text(sysProxy.isEmpty ? "直连 / 未检测到" : sysProxy)
                        .font(.caption)
                        .foregroundStyle(sysProxy.isEmpty ? Color.secondary : Color.green)
                }

                HStack {
                    TextField("手动覆盖（http:// 或 socks5://）", text: $proxyInput)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button("应用") {
                        var s = store.settings
                        s.proxyUrl = proxyInput.trimmingCharacters(in: .whitespacesAndNewlines)
                        Task {
                            await store.saveSettings(s)
                            store.showToast(s.proxyUrl.isEmpty ? "已恢复跟随系统代理" : "已保存海外代理")
                        }
                    }
                }
                Text("iOS 沙盒禁止拉起独立代理进程，海外平台自动读取系统代理（Shadowrocket / Surge / Stash / Clash）或上方手动填写的代理地址，国内平台默认直连。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Section("账号与互联") {
                NavigationLink {
                    AccountsHubView(store: store)
                } label: {
                    let count = store.authStatus.modes.values.filter(\.signedIn).count
                    HStack {
                        Label("多平台账号管理", systemImage: "person.2.fill")
                        Spacer()
                        Text("已登录 \(count) 个")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                NavigationLink {
                    CompanionView(store: store)
                } label: {
                    HStack {
                        Label("桌面客厅伴侣同步", systemImage: "desktopcomputer")
                        Spacer()
                        Text(store.companionStatus.paired ? (store.companionStatus.online ? "在线" : "已配对") : "未配对")
                            .font(.caption)
                            .foregroundStyle(store.companionStatus.online ? .green : .secondary)
                    }
                }

                Button {
                    store.showCastSheet = true
                } label: {
                    Label("电视投屏 (DLNA / AirPlay)", systemImage: "tv")
                }
            }

            Section("开发与热更新（Windows 秒级联调）") {
                Button {
                    store.showDevHotReloadSheet = true
                } label: {
                    HStack {
                        Label("热更新与 UI 模式设置", systemImage: "bolt.horizontal.circle.fill")
                        Spacer()
                        Text(store.useHybridWebUI ? (store.devHotReloadURL.isEmpty ? "内置 Web UI" : "热重载中") : "纯原生 UI")
                            .font(.caption)
                            .foregroundStyle(store.devHotReloadURL.isEmpty ? Color.secondary : Color.orange)
                    }
                }
            }

            Section("关于与更新") {
                HStack {
                    Text("当前版本")
                    Spacer()
                    Text("v\(appVersion) (iOS)")
                        .foregroundStyle(.secondary)
                }

                Button {
                    Task { await store.checkForUpdate() }
                } label: {
                    Label("检查 iOS 新版本 (.ipa)", systemImage: "arrow.down.circle")
                }

                if let upd = store.updateInfo, upd.newer {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("发现新版本 v\(upd.latest)")
                            .font(.subheadline.bold())
                            .foregroundStyle(.green)
                        if !upd.notes.isEmpty {
                            Text(upd.notes).font(.caption).foregroundStyle(.secondary)
                        }
                        if !upd.asset.isEmpty {
                            Text("侧载包：\(upd.asset)")
                                .font(.caption2.monospaced())
                                .foregroundStyle(.secondary)
                        }
                    }
                }

                Button {
                    Task {
                        await CoverImagePipeline.shared.clearMemoryCache()
                        await CoreRuntime.shared.trim(level: 15)
                        store.showToast("已释放图片与内核缓存")
                    }
                } label: {
                    Label("清理运行内存缓存", systemImage: "trash")
                }

                if store.lastCrashLog != nil {
                    Button("查看上次 Go 内核崩溃日志") {
                        showCrashLog = true
                    }
                }
            }
        }
        .navigationTitle("设置")
        .onAppear {
            proxyInput = store.settings.proxyUrl
        }
        .sheet(isPresented: $showCrashLog) {
            NavigationStack {
                ScrollView {
                    Text(store.lastCrashLog ?? "")
                        .font(.caption2.monospaced())
                        .padding()
                        .textSelection(.enabled)
                }
                .navigationTitle("内核崩溃日志")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭") { showCrashLog = false }
                    }
                }
            }
        }
    }

    private func settingBinding<T>(_ keyPath: WritableKeyPath<VersaSettings, T>) -> Binding<T> {
        Binding(
            get: { store.settings[keyPath: keyPath] },
            set: { newVal in
                var s = store.settings
                s[keyPath: keyPath] = newVal
                Task { await store.saveSettings(s) }
            }
        )
    }
}

struct PlatformManagementView: View {
    @Bindable var store: AppStore

    var body: some View {
        List {
            Section {
                Toggle("升级新增平台时默认隐藏", isOn: Binding(
                    get: { store.settings.newModesDisabled },
                    set: { val in
                        var s = store.settings
                        s.newModesDisabled = val
                        Task { await store.saveSettings(s) }
                    }
                ))
            }

            Section("平台可见性（至少保留 1 个）") {
                ForEach(store.modes) { info in
                    let isVisible = !store.hiddenModeSet.contains(info.id)
                    Toggle(isOn: Binding(
                        get: { isVisible },
                        set: { show in
                            var s = store.settings
                            if show {
                                s.hiddenModes.removeAll { $0 == info.id }
                            } else if store.modes.count - s.hiddenModes.count > 1 {
                                if !s.hiddenModes.contains(info.id) {
                                    s.hiddenModes.append(info.id)
                                }
                            } else {
                                store.showToast("至少保留一个启用的平台")
                                return
                            }
                            Task { await store.saveSettings(s) }
                        }
                    )) {
                        HStack(spacing: 10) {
                            ModeIconView(mode: info.id, accentHex: info.accentColor, size: 24)
                            Text(info.label)
                        }
                    }
                }
            }
        }
        .navigationTitle("平台管理")
    }
}

struct AccountsHubView: View {
    @Bindable var store: AppStore

    var body: some View {
        List(store.modes) { info in
            let status = store.authStatus.modes[info.id.rawValue]
            Button {
                store.presentedAuthMode = info.id
            } label: {
                HStack(spacing: 12) {
                    ModeIconView(mode: info.id, accentHex: info.accentColor, size: 28)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(info.label).foregroundStyle(.primary)
                        if status?.signedIn == true {
                            Text(status?.account.isEmpty == false ? status!.account : "已登录")
                                .font(.caption)
                                .foregroundStyle(.green)
                        } else {
                            Text("点击登录或导入 Cookie")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .buttonStyle(.plain)
        }
        .navigationTitle("平台账号")
        .task {
            await store.refreshAuthStatus()
        }
    }
}

struct CompanionView: View {
    @Bindable var store: AppStore

    @State private var peers: [CompanionPeer] = []
    @State private var isDiscovering = false
    @State private var isBusy = false
    @State private var host = ""
    @State private var portText = ""
    @State private var pairCode = ""
    @State private var showScanner = false

    var body: some View {
        List {
            Section("当前连接状态") {
                if store.companionStatus.paired {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text(store.companionStatus.peerName.isEmpty ? "桌面伴侣" : store.companionStatus.peerName)
                                .font(.headline)
                            Spacer()
                            Text(store.companionStatus.online ? "在线" : "离线")
                                .font(.caption.bold())
                                .foregroundStyle(store.companionStatus.online ? .green : .orange)
                        }
                        if !store.companionStatus.lastSyncAt.isEmpty {
                            Text("上次同步：\(store.companionStatus.lastSyncAt)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                    }

                    Button {
                        Task { await syncNow() }
                    } label: {
                        Label("立即同步登录、片源与历史", systemImage: "arrow.triangle.2.circlepath")
                    }
                    .disabled(isBusy)

                    Button("解除配对", role: .destructive) {
                        Task { await unpairNow() }
                    }
                    .disabled(isBusy)
                } else {
                    Text("尚未配对电脑端 Versa / MyDouyin 客厅伴侣服务。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            Section("扫码配对（最快捷）") {
                Button {
                    showScanner = true
                } label: {
                    Label("扫描桌面端配对二维码", systemImage: "qrcode.viewfinder")
                }
            }

            Section("局域网自动发现") {
                if isDiscovering {
                    HStack {
                        ProgressView()
                        Text("正在扫描局域网桌面伴侣…")
                    }
                } else if peers.isEmpty {
                    Button("搜索同一 Wi-Fi 下的电脑") {
                        Task { await discover() }
                    }
                } else {
                    ForEach(peers) { peer in
                        Button {
                            host = peer.host
                            portText = String(peer.port)
                        } label: {
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(peer.name).foregroundStyle(.primary)
                                    Text("\(peer.host):\(peer.port)").font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                Text("填入").font(.caption).foregroundStyle(.blue)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Section("手动配对") {
                TextField("电脑局域网 IP（如 192.168.1.10）", text: $host)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                TextField("端口（如 43220）", text: $portText)
                    .keyboardType(.numberPad)
                TextField("6 位配对码", text: $pairCode)
                    .keyboardType(.numberPad)
                Button("发起配对") {
                    Task { await pairManual() }
                }
                .disabled(host.isEmpty || Int(portText) == nil || pairCode.isEmpty || isBusy)
            }
        }
        .navigationTitle("客厅伴侣同步")
        .sheet(isPresented: $showScanner) {
            QRCodeScannerSheet { payload in
                showScanner = false
                handleScannedQR(payload)
            }
        }
        .task {
            await store.refreshCompanionStatus()
            await discover()
        }
    }

    private func discover() async {
        guard let client = store.client else { return }
        isDiscovering = true
        defer { isDiscovering = false }
        if let found = try? await client.discoverCompanions() {
            peers = found
        }
    }

    private func pairManual() async {
        guard let client = store.client, let port = Int(portText) else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            let res = try await client.pair(PairRequest(host: host.trimmingCharacters(in: .whitespaces), port: port, code: pairCode.trimmingCharacters(in: .whitespaces)))
            await store.refreshCompanionStatus()
            store.showToast(res.paired ? "已配对 \(res.peerName)" : "配对未完成")
            if res.paired {
                await syncNow()
            }
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func syncNow() async {
        guard let client = store.client else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            try await client.companionSync()
            await store.refreshAuthStatus()
            await store.refreshCompanionStatus()
            await store.refreshHistory()
            store.showToast("同步完成")
        } catch {
            store.showToast("同步失败：\(error.localizedDescription)")
        }
    }

    private func unpairNow() async {
        guard let client = store.client else { return }
        isBusy = true
        defer { isBusy = false }
        try? await client.unpair()
        await store.refreshCompanionStatus()
        store.showToast("已解除配对")
    }

    private func handleScannedQR(_ raw: String) {
        if let comps = URLComponents(string: raw), let h = comps.host {
            host = h
            if let p = comps.port { portText = String(p) }
            if let code = comps.queryItems?.first(where: { $0.name == "code" || $0.name == "c" })?.value {
                pairCode = code
                Task { await pairManual() }
            }
        }
    }
}

/// Native AVFoundation camera QR scanner for Desktop Companion pairing.
struct QRCodeScannerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let onScanned: (String) -> Void

    var body: some View {
        NavigationStack {
            QRScannerCameraView(onScanned: onScanned)
                .ignoresSafeArea(edges: .bottom)
                .navigationTitle("扫描配对二维码")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("取消") { dismiss() }
                    }
                }
        }
    }
}

private struct QRScannerCameraView: UIViewControllerRepresentable {
    let onScanned: (String) -> Void

    func makeUIViewController(context: Context) -> ScannerController {
        let vc = ScannerController()
        vc.onScanned = onScanned
        return vc
    }

    func updateUIViewController(_ uiViewController: ScannerController, context: Context) {}

    final class ScannerController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
        var onScanned: ((String) -> Void)?
        private let session = AVCaptureSession()
        private var previewLayer: AVCaptureVideoPreviewLayer?
        private var didEmit = false

        override func viewDidLoad() {
            super.viewDidLoad()
            view.backgroundColor = .black
            guard let device = AVCaptureDevice.default(for: .video),
                  let input = try? AVCaptureDeviceInput(device: device),
                  session.canAddInput(input) else {
                return
            }
            session.addInput(input)
            let output = AVCaptureMetadataOutput()
            if session.canAddOutput(output) {
                session.addOutput(output)
                output.setMetadataObjectsDelegate(self, queue: .main)
                output.metadataObjectTypes = [.qr]
            }
            let preview = AVCaptureVideoPreviewLayer(session: session)
            preview.videoGravity = .resizeAspectFill
            preview.frame = view.bounds
            view.layer.addSublayer(preview)
            previewLayer = preview

            nonisolated(unsafe) let captureSession = self.session
            DispatchQueue.global(qos: .userInitiated).async {
                captureSession.startRunning()
            }
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            previewLayer?.frame = view.bounds
        }

        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            nonisolated(unsafe) let captureSession = self.session
            DispatchQueue.global(qos: .userInitiated).async {
                if captureSession.isRunning { captureSession.stopRunning() }
            }
        }

        nonisolated func metadataOutput(
            _ output: AVCaptureMetadataOutput,
            didOutput metadataObjects: [AVMetadataObject],
            from connection: AVCaptureConnection
        ) {
            guard let obj = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
                  let text = obj.stringValue, !text.isEmpty else { return }
            Task { @MainActor [weak self] in
                guard let self, !self.didEmit else { return }
                self.didEmit = true
                self.onScanned?(text)
            }
        }
    }
}
