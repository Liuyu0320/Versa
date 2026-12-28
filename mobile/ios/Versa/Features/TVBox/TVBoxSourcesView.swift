import SwiftUI

struct TVBoxSourcesView: View {
    @Bindable var store: AppStore

    @State private var showAddSheet = false
    @State private var addKind = "sub"
    @State private var inputName = ""
    @State private var inputURL = ""
    @State private var diskType = "webdav"
    @State private var inputUser = ""
    @State private var inputPass = ""
    @State private var inputToken = ""
    @State private var isBusy = false

    var body: some View {
        List {
            Section {
                Button {
                    Task {
                        isBusy = true
                        await store.importAllTVBoxPresets(silent: false)
                        isBusy = false
                    }
                } label: {
                    Label("一键导入全部并开启全源聚合", systemImage: "sparkles")
                }
                .disabled(isBusy)

                Toggle(isOn: Binding(
                    get: { store.settings.contentRestrict },
                    set: { enabled in
                        var s = store.settings
                        s.contentRestrict = enabled
                        Task {
                            await store.saveSettings(s)
                            await store.refreshTVBoxSources()
                            await store.refreshLiveGroups()
                            store.showToast(enabled ? "已开启内容限制：将筛除成人色情内容" : "已关闭内容限制：将正常展示全部片源")
                        }
                    }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("内容限制")
                        Text("开启后筛除不展示成人色情内容（仅色情内容）；关闭后正常展示")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                Toggle(isOn: Binding(
                    get: { store.settings.shareTVSources },
                    set: { enabled in
                        var s = store.settings
                        s.shareTVSources = enabled
                        Task {
                            await store.saveSettings(s)
                            store.showToast(enabled ? "已开启社区片源自动收集" : "已关闭社区片源自动收集")
                        }
                    }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("自动收集公开片源与直播源")
                        Text("默认开启：自动隐私过滤并汇总给全体用户，可手动关闭")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
            } header: {
                Text("智能片源聚合与社区共建")
            }

            if !store.tvboxPresets.isEmpty {
                Section("Versa 内置推荐源（一键导入）") {
                    ForEach(store.tvboxPresets) { preset in
                        let installed = store.tvboxSources.subscriptions.contains { $0.url == preset.url }
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(preset.name).font(.subheadline.weight(.medium))
                                Text(preset.url).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer()
                            if installed {
                                Text("已添加").font(.caption).foregroundStyle(.green)
                            } else {
                                Button("添加") {
                                    Task { await quickAddPreset(preset) }
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                .disabled(isBusy)
                            }
                        }
                    }
                }
            }

            Section {
                if store.tvboxSources.subscriptions.isEmpty {
                    Text("尚未配置影视订阅源，可从上方一键导入或点击右上角添加自定义源。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(store.tvboxSources.subscriptions) { sub in
                        HStack {
                            Button {
                                Task { await activate(sub.id) }
                            } label: {
                                HStack {
                                    Image(systemName: sub.active || sub.id == store.tvboxSources.activeSubId ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(sub.active || sub.id == store.tvboxSources.activeSubId ? .green : .secondary)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(sub.name.isEmpty ? "订阅源" : sub.name)
                                            .foregroundStyle(.primary)
                                        Text(sub.url)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                        .swipeActions {
                            Button(role: .destructive) {
                                Task { await remove(id: sub.id, kind: "sub") }
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }
            } header: {
                Text("影视订阅源")
            }

            Section("网盘 / WebDAV / OpenList") {
                if store.tvboxSources.disks.isEmpty {
                    Text("未添加网盘挂载源").font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(store.tvboxSources.disks) { disk in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(disk.name.isEmpty ? disk.id : disk.name)
                            Text(disk.url).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                        }
                        .swipeActions {
                            Button(role: .destructive) {
                                Task { await remove(id: disk.id, kind: "disk") }
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }
            }

            Section("电视直播源 (M3U / TXT)") {
                if store.tvboxSources.lives.isEmpty {
                    Text("未添加直播源").font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(store.tvboxSources.lives) { live in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(live.name.isEmpty ? live.id : live.name)
                            Text(live.url).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                        }
                        .swipeActions {
                            Button(role: .destructive) {
                                Task { await remove(id: live.id, kind: "live") }
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showAddSheet = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .sheet(isPresented: $showAddSheet) {
            addSourceSheet
        }
        .task {
            await store.refreshTVBoxSources()
        }
    }

    private var addSourceSheet: some View {
        NavigationStack {
            Form {
                Picker("类型", selection: $addKind) {
                    Text("TVBox 订阅").tag("sub")
                    Text("网盘 (WebDAV/OpenList)").tag("disk")
                    Text("直播 M3U").tag("live")
                    Text("TMDB API Key").tag("tmdb")
                }
                if addKind != "tmdb" {
                    TextField("名称（可选）", text: $inputName)
                }
                TextField(addKind == "tmdb" ? "输入 TMDB Key / Bearer Token" : "https://...", text: $inputURL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                if addKind == "disk" {
                    Picker("网盘协议", selection: $diskType) {
                        Text("WebDAV").tag("webdav")
                        Text("OpenList / Alist").tag("openlist")
                    }
                    TextField("用户名（可选）", text: $inputUser)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("密码（可选）", text: $inputPass)
                    TextField("Token（可选）", text: $inputToken)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
            }
            .navigationTitle("添加片源")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { showAddSheet = false }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存") {
                        Task { await submitNewSource() }
                    }
                    .disabled(inputURL.trimmingCharacters(in: .whitespaces).isEmpty || isBusy)
                }
            }
        }
    }

    private func quickAddPreset(_ preset: TVPreset) async {
        guard let client = store.client else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            _ = try await client.addSource(TVSourceInput(kind: "sub", name: preset.name, url: preset.url))
            await store.refreshTVBoxSources()
            store.showToast("已导入：\(preset.name)")
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func submitNewSource() async {
        guard let client = store.client else { return }
        isBusy = true
        defer { isBusy = false }
        let input = TVSourceInput(
            kind: addKind,
            name: inputName.trimmingCharacters(in: .whitespaces),
            url: inputURL.trimmingCharacters(in: .whitespaces),
            type: addKind == "disk" ? diskType : "",
            username: inputUser,
            password: inputPass,
            token: inputToken
        )
        do {
            _ = try await client.addSource(input)
            await store.refreshTVBoxSources()
            inputName = ""
            inputURL = ""
            inputUser = ""
            inputPass = ""
            inputToken = ""
            showAddSheet = false
            store.showToast("添加成功")
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func activate(_ id: String) async {
        guard let client = store.client else { return }
        do {
            try await client.activateSource(id: id)
            await store.refreshTVBoxSources()
            store.showToast("已切换活跃源")
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func remove(id: String, kind: String) async {
        guard let client = store.client else { return }
        do {
            try await client.deleteSource(id: id, kind: kind)
            await store.refreshTVBoxSources()
        } catch {
            store.showToast(error.localizedDescription)
        }
    }
}

struct TVBoxDiskBrowserView: View {
    @Bindable var store: AppStore

    @State private var selectedDiskId = ""
    @State private var pathStack: [String] = ["/"]
    @State private var entries: [DiskEntry] = []
    @State private var isLoading = false

    private var currentPath: String { pathStack.last ?? "/" }

    var body: some View {
        VStack(spacing: 0) {
            if store.tvboxSources.disks.isEmpty {
                ContentUnavailableView("暂未添加网盘源", systemImage: "externaldrive", description: Text("请先在「片源」标签中添加 WebDAV 或 OpenList 网盘。"))
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(store.tvboxSources.disks) { disk in
                            let active = disk.id == selectedDiskId
                            Button {
                                selectedDiskId = disk.id
                                pathStack = ["/"]
                                Task { await loadDir() }
                            } label: {
                                Text(disk.name.isEmpty ? disk.id : disk.name)
                                    .font(.caption.weight(active ? .bold : .regular))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(Capsule().fill(active ? store.palette.accent : Color.white.opacity(0.08)))
                                    .foregroundStyle(active ? .white : .primary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                }

                if pathStack.count > 1 {
                    HStack {
                        Button {
                            pathStack.removeLast()
                            Task { await loadDir() }
                        } label: {
                            Label("返回上级", systemImage: "chevron.left")
                                .font(.caption)
                        }
                        Text(currentPath)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        Spacer()
                    }
                    .padding(.horizontal, 14)
                    .padding(.bottom, 6)
                }

                if isLoading {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    List(entries) { entry in
                        Button {
                            if entry.isDir {
                                pathStack.append(entry.path)
                                Task { await loadDir() }
                            } else if entry.isVideo {
                                let card = MediaCard(
                                    source: .tvbox,
                                    id: entry.id.isEmpty ? entry.path : entry.id,
                                    title: entry.name,
                                    cover: entry.cover,
                                    extra: ["url": .string(entry.url), "path": .string(entry.path)]
                                )
                                store.playCardDirectly(card)
                            }
                        } label: {
                            HStack(spacing: 10) {
                                Image(systemName: entry.isDir ? "folder.fill" : (entry.isVideo ? "film" : "doc"))
                                    .foregroundStyle(entry.isDir ? .yellow : (entry.isVideo ? .blue : .secondary))
                                Text(entry.name)
                                    .foregroundStyle(.primary)
                                    .lineLimit(2)
                                Spacer()
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    .listStyle(.plain)
                }
            }
        }
        .task {
            await store.refreshTVBoxSources()
            if selectedDiskId.isEmpty, let first = store.tvboxSources.disks.first {
                selectedDiskId = first.id
                await loadDir()
            }
        }
    }

    private func loadDir() async {
        guard let client = store.client, !selectedDiskId.isEmpty else { return }
        isLoading = true
        defer { isLoading = false }
        if let list = try? await client.diskList(sourceId: selectedDiskId, path: currentPath) {
            entries = list
        }
    }
}

struct TVBoxLiveChannelsView: View {
    @Bindable var store: AppStore
    @State private var selectedGroup = ""

    private var activeGroup: LiveGroup? {
        store.liveGroups.first { $0.name == selectedGroup } ?? store.liveGroups.first
    }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(store.liveGroups) { group in
                        let active = group.name == (activeGroup?.name ?? "")
                        Button {
                            selectedGroup = group.name
                        } label: {
                            Text(group.name)
                                .font(.caption.weight(active ? .bold : .regular))
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(Capsule().fill(active ? store.palette.accent : Color.white.opacity(0.08)))
                                .foregroundStyle(active ? .white : .primary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
            }

            List(activeGroup?.channels ?? []) { ch in
                Button {
                    let card = MediaCard(
                        source: .tvbox,
                        id: ch.id,
                        title: ch.name,
                        cover: ch.logo,
                        isLive: true,
                        extra: ["liveUrl": .string(ch.urls.first ?? "")]
                    )
                    store.playCardDirectly(card)
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "tv")
                            .foregroundStyle(.green)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(ch.name).foregroundStyle(.primary)
                            if ch.urls.count > 1 {
                                Text("\(ch.urls.count) 条线路").font(.caption2).foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                    }
                }
                .buttonStyle(.plain)
            }
            .listStyle(.plain)
        }
        .task {
            if store.liveGroups.isEmpty {
                await store.refreshLiveGroups()
            }
            if selectedGroup.isEmpty {
                selectedGroup = store.liveGroups.first?.name ?? ""
            }
        }
    }
}
