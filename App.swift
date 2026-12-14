import SwiftUI
import AppKit

final class AppModel: ObservableObject {
    static let shared = AppModel()
    @Published var devices: [Device] = []
    @Published var serial = ""
    @Published var users: [AndroidUser] = [AndroidUser(id: 0, name: "主用户", running: true)]
    @Published var userId = 0
    @Published var packages: [String] = []
    @Published var labels: [String: String] = [:]
    @Published var icons: [String: NSImage] = [:]
    @Published var package = ""
    @Published var search = ""
    @Published var busy = false
    @Published var status = "连接 Android 设备并开启 USB 调试后，点击刷新设备。"
    @Published var logs = ""
    @Published var failed = false
    @Published var succeeded = false

    private struct SpaceKey: Hashable {
        let serial: String
        let userId: Int
    }
    private struct CachedSpaceApps {
        var packages: [String]
        var labels: [String: String]
        var icons: [String: NSImage]
        var pinyinKeys: [String: String]
    }

    private var deviceTracker: ADBDeviceTracker?
    private let syncQueue = DispatchQueue(label: "local.android.uninstaller.device-sync", qos: .utility)
    private var pendingAutoSync: DispatchWorkItem?
    private var syncAfterBusy = false
    private var spaceCache: [SpaceKey: CachedSpaceApps] = [:]
    private var pinyinKeys: [String: String] = [:]

    var available: Bool { devices.contains { $0.id == serial && $0.state == "device" } }
    var currentDevice: Device? { devices.first { $0.id == serial } }
    var currentUser: AndroidUser {
        users.first { $0.id == userId } ?? AndroidUser(id: userId, name: userId == 0 ? "主用户" : "分身 / 子用户", running: true)
    }
    var trimmedPackage: String { package.trimmingCharacters(in: .whitespacesAndNewlines) }
    var canUninstall: Bool { !busy && available && ADBEngine.validPackage(trimmedPackage) }
    var filtered: [String] {
        matchingPackages(for: search)
    }

    static func pinyinSearchKey(for text: String) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let mutable = NSMutableString(string: trimmed)
        CFStringTransform(mutable, nil, kCFStringTransformToLatin, false)
        CFStringTransform(mutable, nil, kCFStringTransformStripCombiningMarks, false)
        let latin = (mutable as String).lowercased()
        let words = latin.split(whereSeparator: { !$0.isLetter && !$0.isNumber })
        let joined = words.joined()
        let initials = String(words.compactMap { $0.first })
        return joined == initials ? joined : "\(joined) \(initials)"
    }

    private static func buildPinyinMap(labels: [String: String]) -> [String: String] {
        var map: [String: String] = [:]
        map.reserveCapacity(labels.count)
        for (pkg, name) in labels where !name.isEmpty && name != pkg {
            map[pkg] = pinyinSearchKey(for: name)
        }
        return map
    }

    func displayName(for pkg: String) -> String {
        if let name = labels[pkg], !name.isEmpty { return name }
        return pkg
    }

    func hasDistinctName(for pkg: String) -> Bool {
        if let name = labels[pkg], !name.isEmpty, name != pkg { return true }
        return false
    }

    func matchingPackages(for rawQuery: String) -> [String] {
        let query = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let compactQuery = query.lowercased().replacingOccurrences(of: " ", with: "")
        let matched = packages.filter { pkg in
            if query.isEmpty { return true }
            if pkg.localizedCaseInsensitiveContains(query) { return true }
            if let name = labels[pkg], name.localizedCaseInsensitiveContains(query) { return true }
            if !compactQuery.isEmpty, let py = pinyinKeys[pkg], py.contains(compactQuery) { return true }
            return false
        }
        return matched.sorted { a, b in
            let aNamed = hasDistinctName(for: a)
            let bNamed = hasDistinctName(for: b)
            if aNamed != bNamed { return aNamed }
            if aNamed {
                let cmp = displayName(for: a).localizedStandardCompare(displayName(for: b))
                if cmp != .orderedSame { return cmp == .orderedAscending }
            }
            return a < b
        }
    }
    var logLineCount: Int {
        logs.isEmpty ? 0 : logs.components(separatedBy: .newlines).filter { !$0.isEmpty }.count
    }
    var lastLogLine: String {
        logs.components(separatedBy: .newlines).last(where: { !$0.trimmingCharacters(in: .whitespaces).isEmpty }) ?? "等待操作…"
    }

    func append(_ line: String) {
        let timestamp = DateFormatter.localizedString(from: Date(), dateStyle: .none, timeStyle: .medium)
        logs += "[\(timestamp)] \(line)\n"
    }

    func execute(_ work: @escaping (ADBEngine) throws -> String) {
        guard !busy else { return }
        busy = true; failed = false; succeeded = false
        let resources = Bundle.main.resourceURL!
        let engine = ADBEngine(adb: resources.appendingPathComponent("adb"), jar: resources.appendingPathComponent("uninstall-user0.jar")) { line in
            DispatchQueue.main.async { self.append(line) }
        }
        DispatchQueue.global(qos: .userInitiated).async {
            let result = Result { try work(engine) }
            DispatchQueue.main.async {
                self.busy = false
                switch result {
                case .success(let message):
                    self.succeeded = true
                    self.status = message
                    self.append(message)
                case .failure(let error):
                    self.failed = true
                    self.status = error.localizedDescription
                    self.append("错误：" + error.localizedDescription)
                }
                if self.syncAfterBusy {
                    self.syncAfterBusy = false
                    self.scheduleAutoSync(delay: 0.1)
                }
            }
        }
    }

    func startTrackingDevices() {
        guard deviceTracker == nil, let adb = Bundle.main.resourceURL?.appendingPathComponent("adb") else { return }
        let tracker = ADBDeviceTracker(adb: adb) { [weak self] in
            DispatchQueue.main.async {
                self?.scheduleAutoSync(delay: 0.15)
            }
        }
        deviceTracker = tracker
        tracker.start()
    }

    func stopTrackingDevices() {
        pendingAutoSync?.cancel()
        pendingAutoSync = nil
        deviceTracker?.stop()
        deviceTracker = nil
    }

    private func scheduleAutoSync(delay: TimeInterval = 0.15) {
        pendingAutoSync?.cancel()
        let item = DispatchWorkItem { [weak self] in
            self?.syncDevicesSilently()
        }
        pendingAutoSync = item
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: item)
    }

    private func syncDevicesSilently() {
        guard !busy else {
            syncAfterBusy = true
            return
        }
        guard let resources = Bundle.main.resourceURL else { return }
        let currentSerial = serial
        let currentDevices = devices
        let currentUsers = users
        let currentPackagesEmpty = packages.isEmpty
        let engine = ADBEngine(adb: resources.appendingPathComponent("adb"), jar: resources.appendingPathComponent("uninstall-user0.jar"))
        syncQueue.async {
            guard let fetchedDevices = try? engine.devices(logCommand: false) else { return }
            let chosen = fetchedDevices.contains(where: { $0.id == currentSerial })
                ? currentSerial
                : (fetchedDevices.first(where: { $0.state == "device" })?.id ?? fetchedDevices.first?.id ?? "")
            let chosenDevice = fetchedDevices.first { $0.id == chosen }
            let ready = chosenDevice?.state == "device"
            let fetchedUsers: [AndroidUser] = ready
                ? ((try? engine.users(serial: chosen, logCommand: false)) ?? [AndroidUser(id: 0, name: "主用户", running: true)])
                : [AndroidUser(id: 0, name: "主用户", running: true)]

            DispatchQueue.main.async {
                guard !self.busy else {
                    self.syncAfterBusy = true
                    return
                }
                let changed = fetchedDevices != currentDevices || chosen != currentSerial || fetchedUsers != currentUsers
                guard changed else { return }

                let previous = self.serial
                let wasReady = currentDevices.contains { $0.id == previous && $0.state == "device" }
                self.clearDisconnectedCaches(connectedSerials: Set(fetchedDevices.map(\.id)))
                self.devices = fetchedDevices
                self.serial = chosen
                self.users = fetchedUsers
                if !fetchedUsers.contains(where: { $0.id == self.userId }) {
                    self.userId = fetchedUsers.first?.id ?? 0
                }
                if previous != chosen {
                    self.package = ""
                    if ready {
                        self.applyCachedSpace(serial: chosen, userId: self.userId)
                    } else {
                        self.packages = []; self.labels = [:]; self.icons = [:]
                    }
                } else if !ready && !currentPackagesEmpty {
                    self.packages = []; self.labels = [:]; self.icons = [:]; self.package = ""
                }

                self.failed = false
                if let dev = chosenDevice {
                    if ready {
                        self.succeeded = true
                        let spaceNote = fetchedUsers.count > 1 ? "，检测到 \(fetchedUsers.count) 个用户空间" : ""
                        let msg = "已自动检测到设备：\(dev.model)\(spaceNote)。"
                        self.status = msg
                        if !wasReady || previous != chosen || fetchedUsers != currentUsers {
                            self.append(msg)
                        }
                        if self.spaceCache[SpaceKey(serial: chosen, userId: self.userId)] == nil {
                            self.loadPackages()
                        }
                    } else {
                        self.succeeded = false
                        let msg = "检测到设备 \(dev.model)（\(dev.state)），请在手机上允许 USB 调试。"
                        self.status = msg
                        self.append(msg)
                    }
                } else {
                    self.succeeded = false
                    let msg = "设备已断开，等待 USB 连接设备。"
                    self.status = msg
                    if !currentDevices.isEmpty {
                        self.append(msg)
                    }
                }
            }
        }
    }

    private func clearDisconnectedCaches(connectedSerials: Set<String>) {
        spaceCache = spaceCache.filter { connectedSerials.contains($0.key.serial) }
    }

    @discardableResult
    private func applyCachedSpace(serial: String, userId: Int) -> Bool {
        if let cached = spaceCache[SpaceKey(serial: serial, userId: userId)] {
            packages = cached.packages
            labels = cached.labels
            icons = cached.icons
            pinyinKeys = cached.pinyinKeys
            return !cached.packages.isEmpty
        } else {
            packages = []
            labels = [:]
            icons = [:]
            pinyinKeys = [:]
            return false
        }
    }

    func selectDevice(_ id: String) {
        guard id != serial else { return }
        serial = id
        package = ""
        users = [AndroidUser(id: 0, name: "主用户", running: true)]
        userId = 0
        applyCachedSpace(serial: id, userId: 0)
        if available && !busy {
            refreshUsers()
        }
    }

    func selectUser(_ newUserId: Int) {
        guard !busy else { return }
        let switched = (newUserId != userId)
        userId = newUserId
        if switched {
            package = ""
        }
        let hasCache = applyCachedSpace(serial: serial, userId: newUserId)
        if hasCache {
            failed = false
            succeeded = true
            status = "已切换到 \(currentUser.shortLabel)（缓存 \(packages.count) 个应用，如需更新请点击“刷新”）。"
        } else if available {
            loadPackages()
        }
    }

    func refresh() {
        syncAfterBusy = false
        status = "正在查找设备…"
        execute { engine in
            let devices = try engine.devices()
            let chosen = devices.contains(where: { $0.id == self.serial }) ? self.serial : (devices.first(where: { $0.state == "device" })?.id ?? devices.first?.id ?? "")
            let chosenDevice = devices.first { $0.id == chosen }
            let ready = chosenDevice?.state == "device"
            let fetchedUsers: [AndroidUser] = ready ? ((try? engine.users(serial: chosen)) ?? [AndroidUser(id: 0, name: "主用户", running: true)]) : [AndroidUser(id: 0, name: "主用户", running: true)]
            var shouldAutoLoad = false
            var autoLoadUserId = 0
            DispatchQueue.main.sync {
                let previous = self.serial
                self.clearDisconnectedCaches(connectedSerials: Set(devices.map(\.id)))
                self.devices = devices
                self.serial = chosen
                self.users = fetchedUsers
                if !fetchedUsers.contains(where: { $0.id == self.userId }) { self.userId = fetchedUsers.first?.id ?? 0 }
                if previous != self.serial {
                    self.package = ""
                    if ready {
                        self.applyCachedSpace(serial: chosen, userId: self.userId)
                    } else {
                        self.packages = []; self.labels = [:]; self.icons = [:]; self.pinyinKeys = [:]
                    }
                } else if !ready && !self.packages.isEmpty {
                    self.packages = []; self.labels = [:]; self.icons = [:]; self.pinyinKeys = [:]; self.package = ""
                }
                autoLoadUserId = self.userId
                shouldAutoLoad = ready && self.spaceCache[SpaceKey(serial: chosen, userId: autoLoadUserId)] == nil
            }
            if shouldAutoLoad {
                let targetUser = autoLoadUserId
                let cacheKey = SpaceKey(serial: chosen, userId: targetUser)
                let pkgs = try engine.packages(serial: chosen, userId: targetUser)
                let labelEntries = try? engine.appLabels(serial: chosen, userId: targetUser)
                let nameMap = labelEntries?.mapValues { $0.name } ?? [:]
                let icons = labelEntries?.compactMapValues { $0.icon.flatMap { NSImage(data: $0) } } ?? [:]
                let pyMap = Self.buildPinyinMap(labels: nameMap)
                DispatchQueue.main.async {
                    self.spaceCache[cacheKey] = CachedSpaceApps(packages: pkgs, labels: nameMap, icons: icons, pinyinKeys: pyMap)
                    if self.serial == chosen && self.userId == targetUser {
                        self.packages = pkgs
                        self.labels = nameMap
                        self.icons = icons
                        self.pinyinKeys = pyMap
                    }
                }
                let namedCount = pkgs.filter { nameMap[$0] != nil && nameMap[$0] != $0 }.count
                return "已连接 \(chosenDevice?.model ?? chosen)，已自动读取 \(pkgs.count) 个应用（\(namedCount) 个名称、\(icons.count) 个图标）。"
            }
            if devices.isEmpty { return "未找到设备。请连接 USB 并开启 USB 调试。" }
            if ready, let dev = chosenDevice {
                if fetchedUsers.count > 1 { return "已连接 \(dev.model)，检测到 \(fetchedUsers.count) 个用户空间（含手机分身 / 双开）。" }
                return "已连接 \(dev.model)（\(devices.count) 台设备在线）。"
            }
            return "找到 \(devices.count) 台设备。若显示 unauthorized，请在手机上允许 USB 调试。"
        }
    }

    func refreshUsers() {
        let target = serial
        status = "正在读取设备用户空间…"
        execute { engine in
            let fetched = try engine.users(serial: target)
            DispatchQueue.main.async {
                self.users = fetched
                if !fetched.contains(where: { $0.id == self.userId }) { self.userId = fetched.first?.id ?? 0 }
            }
            return "已检测到 \(fetched.count) 个用户空间，可切换主用户或手机分身。"
        }
    }

    func loadPackages() {
        let target = serial, targetUser = userId, userLabel = currentUser.shortLabel
        let cacheKey = SpaceKey(serial: target, userId: targetUser)
        let hadPackages = !packages.isEmpty
        status = "正在读取 \(userLabel) 的应用名称和图标…"
        execute { engine in
            if let fetched = try? engine.users(serial: target) {
                DispatchQueue.main.async {
                    self.users = fetched
                    if !fetched.contains(where: { $0.id == self.userId }) { self.userId = fetched.first?.id ?? 0 }
                }
            }
            let packages = try engine.packages(serial: target, userId: targetUser)
            let pkgSet = Set(packages)
            if hadPackages {
                DispatchQueue.main.async {
                    let existingLabels = (self.spaceCache[cacheKey]?.labels ?? self.labels).filter { pkgSet.contains($0.key) }
                    let existingIcons = (self.spaceCache[cacheKey]?.icons ?? self.icons).filter { pkgSet.contains($0.key) }
                    let existingPinyin = (self.spaceCache[cacheKey]?.pinyinKeys ?? self.pinyinKeys).filter { pkgSet.contains($0.key) }
                    self.spaceCache[cacheKey] = CachedSpaceApps(packages: packages, labels: existingLabels, icons: existingIcons, pinyinKeys: existingPinyin)
                    if self.serial == target && self.userId == targetUser {
                        self.packages = packages
                        self.labels = existingLabels
                        self.icons = existingIcons
                        self.pinyinKeys = existingPinyin
                    }
                }
            }
            do {
                let labels = try engine.appLabels(serial: target, userId: targetUser)
                let nameMap = labels.mapValues { $0.name }
                let icons = labels.compactMapValues { $0.icon.flatMap { NSImage(data: $0) } }
                let pyMap = Self.buildPinyinMap(labels: nameMap)
                DispatchQueue.main.async {
                    self.spaceCache[cacheKey] = CachedSpaceApps(packages: packages, labels: nameMap, icons: icons, pinyinKeys: pyMap)
                    if self.serial == target && self.userId == targetUser {
                        self.packages = packages
                        self.labels = nameMap
                        self.icons = icons
                        self.pinyinKeys = pyMap
                    }
                }
                let count = packages.filter { nameMap[$0] != nil && nameMap[$0] != $0 }.count
                return "已读取 \(userLabel) 的 \(packages.count) 个应用（\(count) 个名称、\(icons.count) 个图标）。"
            } catch {
                DispatchQueue.main.async {
                    if self.serial == target && self.userId == targetUser && !hadPackages {
                        self.packages = packages
                    }
                }
                return "已读取 \(userLabel) 的 \(packages.count) 个应用，但名称读取失败：\(error.localizedDescription)"
            }
        }
    }

    func uninstall() {
        let target = serial, targetUser = userId, userLabel = currentUser.shortLabel
        let name = trimmedPackage
        let cacheKey = SpaceKey(serial: target, userId: targetUser)
        status = "正在卸载 \(userLabel) 的 \(name)…"
        execute { engine in
            let result = try engine.uninstall(serial: target, package: name, userId: targetUser)
            DispatchQueue.main.async {
                self.spaceCache[cacheKey]?.packages.removeAll { $0 == name }
                self.spaceCache[cacheKey]?.labels.removeValue(forKey: name)
                self.spaceCache[cacheKey]?.icons.removeValue(forKey: name)
                self.spaceCache[cacheKey]?.pinyinKeys.removeValue(forKey: name)
                if self.serial == target && self.userId == targetUser {
                    self.packages.removeAll { $0 == name }
                    self.labels.removeValue(forKey: name)
                    self.icons.removeValue(forKey: name)
                    self.pinyinKeys.removeValue(forKey: name)
                    if self.trimmedPackage == name { self.package = "" }
                }
            }
            return result
        }
    }

    func cleanup() {
        let target = serial
        status = "正在清理设备上的临时工具…"
        execute { engine in try engine.cleanup(serial: target); return "设备上的临时工具已清理。" }
    }
}

private struct TaperAppRow: View {
    let pkg: String
    let displayName: String
    let icon: NSImage?
    let selected: Bool
    let isSecondaryUser: Bool
    let palette: TaperLatchPalette
    @State private var hovered = false

    var body: some View {
        HStack(spacing: 12) {
            if let icon = icon {
                Image(nsImage: icon)
                    .resizable()
                    .interpolation(.high)
                    .scaledToFit()
                    .frame(width: 38, height: 38)
                    .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                    .shadow(color: palette.shadow.opacity(0.08), radius: 3, y: 1.5)
            } else {
                GradientAppTile(systemImage: "app.fill", palette: palette, size: 38, warm: isSecondaryUser)
            }

            VStack(alignment: .leading, spacing: 2.5) {
                Text(displayName)
                    .font(TaperType.rowTitle)
                    .foregroundStyle(selected ? palette.blue : palette.ink)
                    .lineLimit(1)

                Text(displayName == pkg ? "系统内部组件（无独立显示名称）" : pkg)
                    .font(TaperType.rowMeta)
                    .foregroundStyle(palette.secondary)
                    .lineLimit(1)
            }

            Spacer(minLength: 8)

            if selected {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 16))
                    .foregroundStyle(palette.blue)
            } else if hovered {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(palette.tertiary)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(selected ? palette.blueWash.opacity(palette.isDark ? 0.55 : 0.75) : (hovered ? palette.surfaceMuted : Color.clear))
        .contentShape(Rectangle())
        .onHover { hovered = $0 }
    }
}

struct ContentView: View {
    @StateObject private var model = AppModel.shared
    @Environment(\.colorScheme) private var colorScheme
    @State private var confirm = false
    @State private var showLogs = false
    @State private var copiedPkg = false

    private var palette: TaperLatchPalette { TaperLatchPalette.current(colorScheme) }
    private var isCloneSpace: Bool { model.userId != 0 }
    private var spaceAccent: Color { isCloneSpace ? palette.amber : palette.blue }

    var body: some View {
        ZStack {
            SkyWashBackground(palette: palette)

            VStack(spacing: 0) {
                headerArea

                HStack(alignment: .top, spacing: 18) {
                    leftListCard
                        .frame(minWidth: 330, idealWidth: 370, maxWidth: 440, maxHeight: .infinity)

                    rightDetailColumn
                        .frame(minWidth: 420, maxWidth: .infinity, maxHeight: .infinity)
                }
                .padding(.horizontal, TaperMetrics.margin)
                .padding(.bottom, showLogs ? 12 : 16)
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                if showLogs {
                    logPanel
                        .padding(.horizontal, TaperMetrics.margin)
                        .padding(.bottom, 16)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                } else {
                    compactLogFooter
                }
            }
        }
        .frame(minWidth: 880, minHeight: 650)
        .onAppear {
            model.startTrackingDevices()
            model.refresh()
        }
        .alert("确认卸载此应用？", isPresented: $confirm) {
            Button("取消", role: .cancel) {}
            Button("确认卸载", role: .destructive, action: model.uninstall)
        } message: {
            Text("设备：\(model.currentDevice?.label ?? model.serial)\n空间：\(model.currentUser.label)\n包名：\(model.trimmedPackage)\n\n将卸载 \(model.currentUser.shortLabel) 下的此应用并删除其应用数据，不影响其他空间。此操作无法由本工具撤销。")
        }
    }

    // MARK: - Top Sky Header
    private var headerArea: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 14) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Android 卸载助手")
                        .font(TaperType.screenTitle)
                        .foregroundStyle(palette.ink)

                    HStack(spacing: 8) {
                        Circle()
                            .fill(model.available ? palette.mint : (model.devices.isEmpty ? palette.tertiary : palette.amber))
                            .frame(width: 8, height: 8)

                        Text(model.available
                             ? "已连接 · \(model.currentDevice?.model ?? "") · \(model.currentUser.shortLabel)"
                             : (model.devices.isEmpty ? "等待 USB 连接设备（自动监听中）" : "设备未授权，请在手机端确认调试"))
                            .font(TaperType.caption)
                            .foregroundStyle(palette.text.opacity(0.85))
                            .lineLimit(1)
                    }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        if !model.busy { model.refresh() }
                    }
                }

                Spacer()

                CircleIconButton(systemImage: "terminal", palette: palette, active: showLogs) {
                    withAnimation(.easeInOut(duration: 0.18)) { showLogs.toggle() }
                }
                .help(showLogs ? "收起日志" : "查看执行日志")
            }

            // Device & Space capsule bar directly on the bright sky wash
            HStack(spacing: 10) {
                // Device Pill: clicking the device name refreshes; clicking the chevron switches devices
                HStack(spacing: 0) {
                    Button(action: model.refresh) {
                        HStack(spacing: 7) {
                            Image(systemName: "iphone")
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(model.available ? palette.blue : palette.secondary)
                            Text(model.currentDevice?.model ?? "未连接设备")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(palette.ink)
                                .lineLimit(1)
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 10.5, weight: .semibold))
                                .foregroundStyle(palette.blue.opacity(0.85))
                        }
                        .padding(.leading, 12)
                        .padding(.trailing, 9)
                        .frame(height: 34)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(model.busy)
                    .help("点击立即刷新设备与空间")

                    Rectangle()
                        .fill(palette.hairline)
                        .frame(width: 1, height: 18)

                    Menu {
                        if model.devices.isEmpty {
                            Text("未检测到设备")
                        } else {
                            ForEach(model.devices) { device in
                                Button {
                                    model.selectDevice(device.id)
                                } label: {
                                    HStack {
                                        Text(device.label)
                                        if device.id == model.serial { Image(systemName: "checkmark") }
                                    }
                                }
                            }
                        }
                        Divider()
                        Button("刷新设备列表", action: model.refresh)
                    } label: {
                        Image(systemName: "chevron.down")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(palette.secondary)
                            .padding(.horizontal, 10)
                            .frame(height: 34)
                            .contentShape(Rectangle())
                    }
                    .menuStyle(.borderlessButton)
                    .disabled(model.busy)
                    .help("切换已连接设备")
                }
                .background(palette.surface, in: Capsule())
                .shadow(color: palette.shadow.opacity(palette.isDark ? 0.25 : 0.08), radius: 8, y: 3)

                // User Space / Phone Clone Pills
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(model.users) { user in
                            let selected = user.id == model.userId
                            let accent = user.id == 0 ? palette.blue : palette.amber
                            let title = user.id == 0
                                ? "主用户 (0)"
                                : (user.name.isEmpty ? "手机分身 (\(user.id))" : "\(user.name) (\(user.id))")
                            Button {
                                model.selectUser(user.id)
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: user.id == 0 ? "person.crop.circle.fill" : "person.2.fill")
                                        .font(.system(size: 12))
                                        .foregroundStyle(selected ? (user.id == 0 ? palette.blue : palette.amber) : palette.secondary)
                                    Text(title)
                                        .font(.system(size: 12.5, weight: selected ? .bold : .medium))
                                        .foregroundStyle(selected ? (user.id == 0 ? palette.blue : palette.ink) : palette.text)
                                }
                                .padding(.horizontal, 13)
                                .frame(height: 34)
                                .background(
                                    selected
                                    ? (user.id == 0 ? palette.blueWash : palette.amber.opacity(palette.isDark ? 0.28 : 0.22))
                                    : palette.surface.opacity(0.92),
                                    in: Capsule()
                                )
                                .overlay(
                                    Capsule()
                                        .strokeBorder(selected ? accent.opacity(0.75) : palette.hairline.opacity(0.5), lineWidth: selected ? 1.5 : 1)
                                )
                                .shadow(
                                    color: (selected ? accent : palette.shadow).opacity(palette.isDark ? 0.22 : (selected ? 0.16 : 0.06)),
                                    radius: 6,
                                    y: 2
                                )
                            }
                            .buttonStyle(.plain)
                            .disabled(model.busy || !model.available)
                            .opacity(!model.available && !selected ? 0.65 : 1.0)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }
        }
        .padding(.horizontal, TaperMetrics.margin)
        .padding(.top, 14)
        .padding(.bottom, 16)
    }

    // MARK: - Left Card: Search + Package List
    private var leftListCard: some View {
        LiftedCard(palette: palette) {
            VStack(spacing: 0) {
                // Card header + search field (no nested card)
                VStack(spacing: 10) {
                    HStack {
                        Text("已装应用")
                            .font(TaperType.section)
                            .foregroundStyle(palette.ink)

                        Spacer()

                        if !model.packages.isEmpty {
                            Text("\(model.filtered.count) / \(model.packages.count)")
                                .font(.system(size: 12, weight: .bold).monospacedDigit())
                                .foregroundStyle(palette.tick)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(palette.blueWash, in: Capsule())
                        }

                        Button(action: model.loadPackages) {
                            Text(model.packages.isEmpty ? "读取列表" : "刷新")
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(palette.blue)
                        }
                        .buttonStyle(.plain)
                        .disabled(model.busy || !model.available)
                        .opacity(model.busy || !model.available ? 0.45 : 1.0)
                    }

                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(palette.secondary)
                        TextField("搜索应用名称、拼音或包名", text: $model.search)
                            .textFieldStyle(.plain)
                            .font(TaperType.body)
                            .foregroundStyle(palette.ink)
                        if !model.search.isEmpty {
                            Button { model.search = "" } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .font(.system(size: 13))
                                    .foregroundStyle(palette.tertiary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 11)
                    .frame(height: 36)
                    .background(palette.surfaceMuted, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .padding(14)

                Rectangle()
                    .fill(palette.hairline)
                    .frame(height: 1)

                // List rows or empty state
                if model.packages.isEmpty {
                    VStack(spacing: 12) {
                        GradientAppTile(
                            systemImage: model.available ? "square.grid.2x2.fill" : "iphone.slash",
                            palette: palette,
                            size: 52,
                            warm: isCloneSpace
                        )

                        Text(model.available ? "读取 \(model.currentUser.shortLabel) 应用" : "尚未连接设备")
                            .font(TaperType.section)
                            .foregroundStyle(palette.ink)

                        Text(model.available
                             ? "点击下方按钮读取当前空间的应用图标、名称和包名"
                             : "通过 USB 连接手机并开启 USB 调试后点击刷新设备")
                            .font(.system(size: 12.5))
                            .foregroundStyle(palette.secondary)
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: 220)

                        Button {
                            if model.available { model.loadPackages() } else { model.refresh() }
                        } label: {
                            Text(model.available ? "读取应用列表" : "刷新设备")
                                .font(TaperType.ctaPill)
                                .foregroundStyle(.white)
                                .padding(.horizontal, 22)
                                .frame(height: 44)
                                .background(palette.blue, in: Capsule())
                                .shadow(color: palette.blue.opacity(0.28), radius: 10, y: 4)
                        }
                        .buttonStyle(.plain)
                        .disabled(model.busy)
                        .padding(.top, 4)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(24)
                } else if model.filtered.isEmpty {
                    VStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 26))
                            .foregroundStyle(palette.tertiary)
                        Text("没有匹配的应用")
                            .font(TaperType.rowTitle)
                            .foregroundStyle(palette.ink)
                        Text("试试其他关键词，或在右侧手动输入完整包名")
                            .font(.system(size: 12))
                            .foregroundStyle(palette.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(24)
                } else {
                    ScrollView {
                        LazyVStack(spacing: 0) {
                            ForEach(Array(model.filtered.enumerated()), id: \.element) { index, pkg in
                                TaperAppRow(
                                    pkg: pkg,
                                    displayName: model.labels[pkg] ?? pkg,
                                    icon: model.icons[pkg],
                                    selected: model.trimmedPackage == pkg,
                                    isSecondaryUser: isCloneSpace,
                                    palette: palette
                                )
                                .onTapGesture {
                                    guard !model.busy else { return }
                                    model.package = pkg
                                }

                                if index < model.filtered.count - 1 {
                                    Rectangle()
                                        .fill(palette.hairline)
                                        .frame(height: 1)
                                        .padding(.leading, 64)
                                }
                            }
                        }
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: TaperMetrics.cardRadius, style: .continuous))
        }
    }

    // MARK: - Right Column: Hero Preview + Action Card + Status Card
    private var rightDetailColumn: some View {
        ScrollView {
            VStack(spacing: 16) {
                // 1. Target App Identity Card
                LiftedCard(palette: palette) {
                    HStack(spacing: 16) {
                        if !model.trimmedPackage.isEmpty, let icon = model.icons[model.trimmedPackage] {
                            Image(nsImage: icon)
                                .resizable()
                                .interpolation(.high)
                                .scaledToFit()
                                .frame(width: 64, height: 64)
                                .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
                                .shadow(color: palette.shadow.opacity(0.14), radius: 8, y: 3)
                        } else {
                            GradientAppTile(
                                systemImage: model.trimmedPackage.isEmpty ? "apps.iphone" : "app.badge.checkmark",
                                palette: palette,
                                size: 64,
                                warm: isCloneSpace
                            )
                            .shadow(color: spaceAccent.opacity(0.24), radius: 10, y: 4)
                        }

                        VStack(alignment: .leading, spacing: 5) {
                            HStack(spacing: 8) {
                                Text(model.currentUser.shortLabel)
                                    .font(.system(size: 11, weight: .bold))
                                    .foregroundStyle(spaceAccent)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(spaceAccent.opacity(palette.isDark ? 0.22 : 0.14), in: Capsule())

                                if !model.trimmedPackage.isEmpty {
                                    Text(ADBEngine.validPackage(model.trimmedPackage) ? "包名格式有效" : "包名格式不完整")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(ADBEngine.validPackage(model.trimmedPackage) ? palette.mint : palette.amber)
                                }
                            }

                            Text(model.trimmedPackage.isEmpty
                                 ? "选择或输入要卸载的应用"
                                 : (model.labels[model.trimmedPackage] ?? model.trimmedPackage))
                                .font(.system(size: 20, weight: .bold))
                                .foregroundStyle(palette.ink)
                                .lineLimit(2)

                            HStack(spacing: 8) {
                                Text(model.trimmedPackage.isEmpty
                                     ? "从左侧列表点选，或在下方输入完整包名"
                                     : model.trimmedPackage)
                                    .font(model.trimmedPackage.isEmpty ? TaperType.body : TaperType.rowMeta)
                                    .foregroundStyle(palette.secondary)
                                    .lineLimit(1)
                                    .textSelection(.enabled)

                                if !model.trimmedPackage.isEmpty {
                                    Button {
                                        NSPasteboard.general.clearContents()
                                        NSPasteboard.general.setString(model.trimmedPackage, forType: .string)
                                        copiedPkg = true
                                        DispatchQueue.main.asyncAfter(deadline: .now() + 1.4) { copiedPkg = false }
                                    } label: {
                                        Text(copiedPkg ? "已复制" : "复制")
                                            .font(.system(size: 11, weight: .semibold))
                                            .foregroundStyle(copiedPkg ? palette.mint : palette.blue)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 3)
                                            .background(palette.blueWash, in: Capsule())
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }

                        Spacer(minLength: 0)
                    }
                    .padding(18)
                }

                // 2. Package Input & Action Card
                LiftedCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 16) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("目标包名")
                                .font(TaperType.section)
                                .foregroundStyle(palette.ink)

                            TextField("输入包名（如 com.example.app），或输入名称匹配", text: $model.package)
                                .textFieldStyle(.plain)
                                .font(.system(size: 14, design: .monospaced))
                                .foregroundStyle(palette.ink)
                                .padding(.horizontal, 12)
                                .frame(height: 42)
                                .background(palette.surfaceMuted, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 11, style: .continuous)
                                        .strokeBorder(palette.hairline, lineWidth: 1)
                                )
                                .disabled(model.busy)

                            let query = model.trimmedPackage
                            let exactMatch = model.packages.contains(query)
                            if !query.isEmpty && !exactMatch {
                                let allMatches = model.matchingPackages(for: query)
                                if !allMatches.isEmpty {
                                    VStack(alignment: .leading, spacing: 6) {
                                        Text("匹配到 \(allMatches.count) 个应用 · 点击填入包名")
                                            .font(.system(size: 11.5, weight: .medium))
                                            .foregroundStyle(palette.secondary)

                                        ScrollView {
                                            LazyVStack(spacing: 0) {
                                                ForEach(Array(allMatches.enumerated()), id: \.element) { index, pkg in
                                                    TaperAppRow(
                                                        pkg: pkg,
                                                        displayName: model.displayName(for: pkg),
                                                        icon: model.icons[pkg],
                                                        selected: false,
                                                        isSecondaryUser: isCloneSpace,
                                                        palette: palette
                                                    )
                                                    .onTapGesture {
                                                        guard !model.busy else { return }
                                                        model.package = pkg
                                                    }

                                                    if index < allMatches.count - 1 {
                                                        Rectangle()
                                                            .fill(palette.hairline)
                                                            .frame(height: 1)
                                                            .padding(.leading, 64)
                                                    }
                                                }
                                            }
                                        }
                                        .frame(maxHeight: min(CGFloat(allMatches.count) * 60, 220))
                                        .background(palette.surfaceMuted, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .strokeBorder(palette.hairline, lineWidth: 1)
                                        )
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    }
                                    .padding(.top, 2)
                                }
                            }
                        }

                        // Detail metadata rows (Taper Latch detail card style)
                        VStack(spacing: 0) {
                            detailRow(title: "目标空间", value: model.currentUser.label, valueColor: spaceAccent)
                            Rectangle().fill(palette.hairline).frame(height: 1)
                            detailRow(title: "数据范围", value: "仅删除该空间内应用数据，不影响其他分身", valueColor: palette.secondary)
                            Rectangle().fill(palette.hairline).frame(height: 1)
                            detailRow(title: "执行流程", value: "上传工具 → 卸载 → 核对包名 → 清理临时文件", valueColor: palette.secondary)
                        }

                        // Primary Pill CTA + Secondary White Pill
                        HStack(spacing: 12) {
                            Button { confirm = true } label: {
                                HStack(spacing: 8) {
                                    Image(systemName: "trash.fill")
                                        .font(.system(size: 15, weight: .semibold))
                                    Text("卸载并清理")
                                        .font(TaperType.ctaPill)
                                }
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity)
                                .frame(height: 46)
                                .background(palette.danger, in: Capsule())
                                .shadow(
                                    color: palette.danger.opacity(model.canUninstall ? 0.28 : 0),
                                    radius: 12,
                                    y: 5
                                )
                            }
                            .buttonStyle(.plain)
                            .disabled(!model.canUninstall)
                            .opacity(model.canUninstall ? 1.0 : 0.42)

                            Button(action: model.cleanup) {
                                HStack(spacing: 6) {
                                    Image(systemName: "sparkles")
                                        .font(.system(size: 13.5, weight: .semibold))
                                    Text("清理工具")
                                        .font(TaperType.pill)
                                }
                                .foregroundStyle(palette.ink)
                                .padding(.horizontal, 18)
                                .frame(height: 46)
                                .background(palette.surfaceMuted, in: Capsule())
                                .overlay(Capsule().strokeBorder(palette.hairline, lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .disabled(model.busy || !model.available)
                            .opacity(model.busy || !model.available ? 0.45 : 1.0)
                        }
                    }
                    .padding(18)
                }

                // 3. Live Status Card
                LiftedCard(palette: palette) {
                    HStack(alignment: .top, spacing: 12) {
                        if model.busy {
                            ProgressView()
                                .controlSize(.small)
                                .padding(.top, 2)
                        } else {
                            Image(systemName: model.failed ? "exclamationmark.circle.fill" : (model.succeeded ? "checkmark.circle.fill" : "info.circle.fill"))
                                .font(.system(size: 16))
                                .foregroundStyle(model.failed ? palette.danger : (model.succeeded ? palette.mint : palette.blue))
                                .padding(.top, 1)
                        }

                        VStack(alignment: .leading, spacing: 3) {
                            Text(model.busy ? "正在执行" : (model.failed ? "操作异常" : (model.succeeded ? "操作完成" : "当前状态")))
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(model.failed ? palette.danger : (model.succeeded ? palette.mint : palette.secondary))

                            Text(model.status)
                                .font(TaperType.body)
                                .foregroundStyle(palette.text)
                                .textSelection(.enabled)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(16)
                    .background(model.failed ? palette.dangerWash.opacity(0.65) : Color.clear)
                    .clipShape(RoundedRectangle(cornerRadius: TaperMetrics.cardRadius, style: .continuous))
                }
            }
            .padding(.bottom, 6)
        }
    }

    private func detailRow(title: String, value: String, valueColor: Color) -> some View {
        HStack {
            Text(title)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(palette.secondary)
            Spacer(minLength: 12)
            Text(value)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(valueColor)
                .lineLimit(1)
        }
        .padding(.vertical, 9)
    }

    // MARK: - Bottom Log Controls
    private var compactLogFooter: some View {
        HStack(spacing: 10) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) { showLogs = true }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "terminal.fill")
                        .font(.system(size: 11.5))
                        .foregroundStyle(palette.blue)
                    Text("执行日志")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(palette.ink)
                    if model.logLineCount > 0 {
                        Text("\(model.logLineCount)")
                            .font(.system(size: 11, weight: .bold).monospacedDigit())
                            .foregroundStyle(palette.tick)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 1)
                            .background(palette.blueWash, in: Capsule())
                    }
                    Text(model.lastLogLine)
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundStyle(palette.secondary)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.up")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(palette.secondary)
                }
                .padding(.horizontal, 14)
                .frame(height: 36)
                .background(palette.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .shadow(color: palette.shadow.opacity(palette.isDark ? 0.25 : 0.06), radius: 8, y: 2)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, TaperMetrics.margin)
        .padding(.bottom, 14)
    }

    private var logPanel: some View {
        LiftedCard(palette: palette, radius: 16) {
            VStack(spacing: 0) {
                HStack(spacing: 10) {
                    Image(systemName: "terminal.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(palette.blue)
                    Text("执行日志")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(palette.ink)
                    if model.logLineCount > 0 {
                        Text("\(model.logLineCount) 行")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(palette.tick)
                    }
                    Spacer()
                    Button("复制") {
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString(model.logs, forType: .string)
                    }
                    .buttonStyle(.plain)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(palette.blue)
                    .disabled(model.logs.isEmpty)

                    Button("清空") { model.logs = "" }
                        .buttonStyle(.plain)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(palette.secondary)
                        .disabled(model.busy || model.logs.isEmpty)

                    Button {
                        withAnimation(.easeInOut(duration: 0.18)) { showLogs = false }
                    } label: {
                        Image(systemName: "chevron.down")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(palette.secondary)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 14)
                .frame(height: 38)

                Rectangle().fill(palette.hairline).frame(height: 1)

                ScrollViewReader { proxy in
                    ScrollView {
                        Text(model.logs.isEmpty ? "等待操作…" : model.logs)
                            .font(.system(size: 11.5, design: .monospaced))
                            .foregroundStyle(palette.text)
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                        Color.clear.frame(height: 1).id("end")
                    }
                    .background(palette.surfaceMuted)
                    .onChange(of: model.logs) { _ in proxy.scrollTo("end", anchor: .bottom) }
                }
                .frame(height: 155)
            }
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }
}

@main struct UninstallerApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) var delegate
    var body: some Scene {
        WindowGroup { ContentView() }
            .windowStyle(.titleBar)
            .commands { CommandGroup(replacing: .newItem) {} }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.regular)
        NSApp.activate(ignoringOtherApps: true)
    }
    func applicationWillTerminate(_ notification: Notification) {
        AppModel.shared.stopTrackingDevices()
    }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        guard AppModel.shared.busy else { return .terminateNow }
        let alert = NSAlert()
        alert.messageText = "退出卸载助手？"
        alert.informativeText = "请等待当前操作结束后再退出，以便完成核对和清理。"
        alert.addButton(withTitle: "退出"); alert.addButton(withTitle: "返回")
        return alert.runModal() == .alertFirstButtonReturn ? .terminateNow : .terminateCancel
    }
}
