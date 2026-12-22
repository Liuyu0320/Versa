import AVKit
import Foundation
import Observation
import SwiftUI

/// Native Apple AirPlay route picker button.
struct AirPlayRoutePicker: UIViewRepresentable {
    var tintColor: UIColor = .white
    var activeTintColor: UIColor = .systemBlue

    func makeUIView(context: Context) -> AVRoutePickerView {
        let picker = AVRoutePickerView()
        picker.tintColor = tintColor
        picker.activeTintColor = activeTintColor
        picker.prioritizesVideoDevices = true
        return picker
    }

    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {
        uiView.tintColor = tintColor
        uiView.activeTintColor = activeTintColor
    }
}

/// Manages LAN DLNA / UPnP TV casting powered by the embedded Go core (`/api/v1/cast/*`)
/// alongside native iOS AirPlay.
@MainActor
@Observable
final class CastManager {
    private(set) var devices: [CastDevice] = []
    private(set) var status = CastStatus()
    private(set) var isDiscovering = false
    private(set) var isBusy = false
    private(set) var errorMessage: String?

    private weak var client: CoreClient?

    func attach(client: CoreClient) {
        self.client = client
        Task { await refreshStatus() }
    }

    func applyEvent(_ newStatus: CastStatus) {
        status = newStatus
        if !newStatus.error.isEmpty {
            errorMessage = newStatus.error
        }
    }

    func discoverDevices() async {
        guard let client else { return }
        isDiscovering = true
        errorMessage = nil
        defer { isDiscovering = false }
        do {
            devices = try await client.castDevices()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func probeDevice(location: String) async {
        guard let client else { return }
        let trimmed = location.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        do {
            let dev = try await client.castProbe(location: trimmed)
            if !devices.contains(where: { $0.id == dev.id || $0.location == dev.location }) {
                devices.insert(dev, at: 0)
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func startCast(
        device: CastDevice,
        session: PlaySession,
        positionSec: Int = 0
    ) async {
        guard let client else { return }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        do {
            let req = CastStartRequest(
                device: device,
                sessionId: session.sessionId,
                mediaUrl: session.streamUrl,
                source: session.source,
                title: session.title,
                subtitle: session.subtitle,
                cover: session.cover,
                mediaKind: session.isAudioOnly ? "audio" : "video",
                positionSec: positionSec,
                durationSec: session.durationSec,
                isLive: session.isLive
            )
            status = try await client.castStart(req)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func togglePlayPause() async {
        let action = status.transportState.uppercased() == "PLAYING" ? "pause" : "resume"
        await sendControl(CastControlRequest(action: action))
    }

    func seek(to seconds: Int) async {
        await sendControl(CastControlRequest(action: "seek", positionSec: max(0, seconds)))
    }

    func setVolume(_ volume: Int) async {
        await sendControl(CastControlRequest(action: "volume", volume: min(max(volume, 0), 100)))
    }

    func setMuted(_ muted: Bool) async {
        await sendControl(CastControlRequest(action: "mute", muted: muted))
    }

    func stopCast() async {
        guard let client else { return }
        isBusy = true
        defer { isBusy = false }
        if let updated = try? await client.castStop() {
            status = updated
        } else {
            status = CastStatus()
        }
    }

    func refreshStatus() async {
        guard let client else { return }
        if let updated = try? await client.castStatus() {
            status = updated
        }
    }

    private func sendControl(_ req: CastControlRequest) async {
        guard let client else { return }
        do {
            status = try await client.castControl(req)
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

/// Interactive sheet for choosing a DLNA TV receiver, manual device probe, AirPlay,
/// or controlling the currently active TV cast session.
struct CastControlSheet: View {
    @Environment(\.dismiss) private var dismiss
    let cast: CastManager
    let activeSession: PlaySession?
    let currentPositionSec: Int

    @State private var manualLocation = ""

    var body: some View {
        NavigationStack {
            List {
                if cast.status.active, let dev = cast.status.device {
                    Section("正在投屏 · \(dev.name)") {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(cast.status.title.isEmpty ? "正在播放" : cast.status.title)
                                .font(.headline)
                            Text("状态：\(cast.status.transportState.isEmpty ? "已连接" : cast.status.transportState)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            if !cast.status.isLive && cast.status.durationSec > 0 {
                                HStack {
                                    Text(PlaybackMath.formatTime(Double(cast.status.positionSec)))
                                        .font(.caption.monospacedDigit())
                                    ProgressView(value: Double(cast.status.positionSec), total: Double(max(1, cast.status.durationSec)))
                                    Text(PlaybackMath.formatTime(Double(cast.status.durationSec)))
                                        .font(.caption.monospacedDigit())
                                }
                            }
                            HStack(spacing: 16) {
                                Button {
                                    Task { await cast.seek(to: max(0, cast.status.positionSec - 15)) }
                                } label: {
                                    Label("-15s", systemImage: "gobackward.15")
                                }
                                .disabled(cast.status.isLive)

                                Button {
                                    Task { await cast.togglePlayPause() }
                                } label: {
                                    Label(
                                        cast.status.transportState.uppercased() == "PLAYING" ? "暂停" : "播放",
                                        systemImage: cast.status.transportState.uppercased() == "PLAYING" ? "pause.fill" : "play.fill"
                                    )
                                }
                                .buttonStyle(.borderedProminent)

                                Button {
                                    Task { await cast.seek(to: cast.status.positionSec + 15) }
                                } label: {
                                    Label("+15s", systemImage: "goforward.15")
                                }
                                .disabled(cast.status.isLive)
                            }
                            if cast.status.canVolume {
                                HStack {
                                    Button {
                                        Task { await cast.setMuted(!cast.status.muted) }
                                    } label: {
                                        Image(systemName: cast.status.muted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                                    }
                                    Slider(
                                        value: Binding(
                                            get: { Double(cast.status.volume) },
                                            set: { val in Task { await cast.setVolume(Int(val)) } }
                                        ),
                                        in: 0...100,
                                        step: 5
                                    )
                                }
                            }
                        }
                        .padding(.vertical, 4)

                        Button(role: .destructive) {
                            Task { await cast.stopCast() }
                        } label: {
                            Label("结束电视投屏", systemImage: "stop.circle")
                        }
                    }
                }

                Section("Apple 隔空播放 (AirPlay)") {
                    HStack {
                        Label("隔空播放到 Apple TV / 支持设备", systemImage: "airplayvideo")
                        Spacer()
                        AirPlayRoutePicker(tintColor: .label, activeTintColor: .systemBlue)
                            .frame(width: 32, height: 32)
                    }
                }

                Section {
                    if cast.isDiscovering {
                        HStack {
                            ProgressView()
                            Text("正在扫描同一 Wi-Fi 下的 DLNA 电视…")
                                .foregroundStyle(.secondary)
                        }
                    } else if cast.devices.isEmpty {
                        Text("未发现 DLNA 电视设备，可点击右上角重新扫描或在下方手动输入设备地址。")
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(cast.devices) { dev in
                            Button {
                                guard let session = activeSession else { return }
                                Task {
                                    await cast.startCast(device: dev, session: session, positionSec: currentPositionSec)
                                }
                            } label: {
                                HStack {
                                    Image(systemName: "tv")
                                        .foregroundStyle(.blue)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(dev.name.isEmpty ? dev.host : dev.name)
                                            .foregroundStyle(.primary)
                                        Text([dev.manufacturer, dev.host].filter { !$0.isEmpty }.joined(separator: " · "))
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    if cast.status.active && cast.status.device?.id == dev.id {
                                        Image(systemName: "checkmark.circle.fill")
                                            .foregroundStyle(.green)
                                    }
                                }
                            }
                            .disabled(activeSession == nil || cast.isBusy)
                        }
                    }
                } header: {
                    Text("局域网 DLNA 电视")
                }

                Section("手动探测设备描述地址") {
                    HStack {
                        TextField("http://192.168.x.x:port/description.xml", text: $manualLocation)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("添加") {
                            let loc = manualLocation
                            Task { await cast.probeDevice(location: loc) }
                        }
                        .disabled(manualLocation.trimmingCharacters(in: .whitespaces).isEmpty || cast.isBusy)
                    }
                }

                if let err = cast.errorMessage, !err.isEmpty {
                    Section {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("投屏到电视")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Task { await cast.discoverDevices() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .disabled(cast.isDiscovering)
                }
            }
            .task {
                if cast.devices.isEmpty {
                    await cast.discoverDevices()
                }
            }
        }
    }
}
