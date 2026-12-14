import Foundation

struct ToolError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}
struct AppMetadata {
    let name: String
    let icon: Data?
}
struct CommandResult {
    let code: Int32
    let output: String
}
struct Device: Identifiable, Equatable {
    let id: String
    let state: String
    let model: String
    var label: String { "\(model) · \(id)" + (state == "device" ? "" : " · \(state)") }
}
struct AndroidUser: Identifiable, Hashable {
    let id: Int
    let name: String
    let running: Bool
    var label: String {
        let display = name.isEmpty ? (id == 0 ? "主用户" : "分身 / 子用户") : name
        let suffix = running ? "" : " · 未运行"
        return "用户 \(id) · \(display)\(suffix)"
    }
    var shortLabel: String {
        if id == 0 { return "用户 0" }
        return name.isEmpty ? "用户 \(id)" : "用户 \(id)（\(name)）"
    }
}
final class ADBEngine {
    let adb: URL
    let jar: URL
    let remote = "/data/local/tmp/uninstall-user0.jar"
    let log: (String) -> Void
    init(adb: URL, jar: URL, log: @escaping (String) -> Void = { _ in }) {
        self.adb = adb; self.jar = jar; self.log = log
    }
    static func validPackage(_ name: String) -> Bool {
        name.range(of: "^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$", options: .regularExpression) != nil
    }
    func run(_ arguments: [String], timeout: TimeInterval = 40, logCommand: Bool = true, logOutput: Bool = true) throws -> CommandResult {
        if logCommand { log("$ adb " + arguments.joined(separator: " ")) }
        let outputURL = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        FileManager.default.createFile(atPath: outputURL.path, contents: nil)
        let output = try FileHandle(forWritingTo: outputURL)
        defer { try? output.close(); try? FileManager.default.removeItem(at: outputURL) }
        let process = Process()
        process.executableURL = adb
        process.arguments = arguments
        process.standardOutput = output
        process.standardError = output
        process.standardInput = FileHandle.nullDevice
        try process.run()
        let deadline = Date().addingTimeInterval(timeout)
        while process.isRunning && Date() < deadline { Thread.sleep(forTimeInterval: 0.05) }
        let timedOut = process.isRunning
        if timedOut {
            process.terminate()
            let stopDeadline = Date().addingTimeInterval(2)
            while process.isRunning && Date() < stopDeadline { Thread.sleep(forTimeInterval: 0.05) }
            if process.isRunning { kill(process.processIdentifier, SIGKILL) }
        }
        process.waitUntilExit()
        let text = String(decoding: (try? Data(contentsOf: outputURL)) ?? Data(), as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        if logOutput && !text.isEmpty { log(text) }
        if timedOut { throw ToolError(message: "ADB 命令超时，请检查设备连接。") }
        return CommandResult(code: process.terminationStatus, output: text)
    }
    func checked(_ arguments: [String], logCommand: Bool = true, logOutput: Bool = true) throws -> String {
        let result = try run(arguments, logCommand: logCommand, logOutput: logOutput)
        guard result.code == 0 else { throw ToolError(message: result.output.isEmpty ? "ADB 执行失败（\(result.code)）" : result.output) }
        return result.output
    }
    func devices(logCommand: Bool = true) throws -> [Device] {
        let result = try checked(["devices", "-l"], logCommand: logCommand, logOutput: logCommand)
        return result.components(separatedBy: .newlines).compactMap { line in
            let parts = line.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            guard parts.count >= 2, !line.hasPrefix("List "), !line.hasPrefix("*"), ["device", "unauthorized", "offline", "recovery", "sideload", "bootloader", "no"].contains(parts[1]) else { return nil }
            let model = parts.first(where: { $0.hasPrefix("model:") }).map { String($0.dropFirst(6)).replacingOccurrences(of: "_", with: " ") } ?? "Android 设备"
            return Device(id: parts[0], state: parts[1], model: model)
        }
    }
    static func parseUsers(_ output: String) -> [AndroidUser] {
        guard let regex = try? NSRegularExpression(pattern: #"UserInfo\{(\d+):([^:]*):([^}]*)\}"#) else { return [] }
        var users: [AndroidUser] = []
        for line in output.components(separatedBy: .newlines) {
            let range = NSRange(line.startIndex..., in: line)
            guard let match = regex.firstMatch(in: line, range: range),
                  let idRange = Range(match.range(at: 1), in: line),
                  let nameRange = Range(match.range(at: 2), in: line),
                  let id = Int(line[idRange]) else { continue }
            let name = String(line[nameRange]).trimmingCharacters(in: .whitespacesAndNewlines)
            let tail = String(line[line.index(line.startIndex, offsetBy: match.range.upperBound)...])
            let running = tail.lowercased().contains("running")
            users.append(AndroidUser(id: id, name: name, running: running))
        }
        return users.sorted { $0.id < $1.id }
    }
    func users(serial: String, logCommand: Bool = true) throws -> [AndroidUser] {
        let result = try checked(["-s", serial, "shell", "pm", "list", "users"], logCommand: logCommand, logOutput: logCommand)
        let parsed = Self.parseUsers(result)
        return parsed.isEmpty ? [AndroidUser(id: 0, name: "主用户", running: true)] : parsed
    }
    func packages(serial: String, userId: Int = 0, filter: String? = nil) throws -> [String] {
        guard userId >= 0 else { throw ToolError(message: "无效的用户 ID：\(userId)") }
        var args = ["-s", serial, "shell", "pm", "list", "packages", "--user", String(userId)]
        if let filter = filter { args.append(filter) }
        let result = try checked(args)
        let lines = result.components(separatedBy: .newlines).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        // A permission/service error may have exit status 0; never interpret it as an empty package list.
        guard lines.allSatisfy({ $0.hasPrefix("package:") && String($0.dropFirst(8)).trimmingCharacters(in: .whitespacesAndNewlines).range(of: "^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$", options: .regularExpression) != nil }) else {
            throw ToolError(message: "无法读取应用列表：\(result)")
        }
        return lines.map { String($0.dropFirst(8)).trimmingCharacters(in: .whitespacesAndNewlines) }.sorted()
    }
    func appLabels(serial: String, userId: Int = 0) throws -> [String: AppMetadata] {
        guard userId >= 0 else { throw ToolError(message: "无效的用户 ID：\(userId)") }
        let prefix = ["-s", serial]
        let helper = jar.deletingLastPathComponent().appendingPathComponent("app-labels.jar")
        let destination = "/data/local/tmp/mac-uninstaller-app-labels.jar"
        defer {
            do { _ = try checked(prefix + ["shell", "rm", "-f", destination]) }
            catch { log("名称读取工具清理失败，请重新连接设备后点击“清理工具”：" + error.localizedDescription) }
        }
        _ = try checked(prefix + ["push", helper.path, destination])
        let output = try checked(prefix + ["shell", "CLASSPATH=\(destination)", "app_process", "/system/bin", "AppLabels", String(userId)], logOutput: false)
        guard let line = output.components(separatedBy: .newlines).first(where: { $0.hasPrefix("APP_LABELS_JSON=") }),
              let data = String(line.dropFirst("APP_LABELS_JSON=".count)).data(using: .utf8),
              let entries = try JSONSerialization.jsonObject(with: data) as? [[String: String]] else {
            throw ToolError(message: "手机未返回有效的应用名称数据。")
        }
        var labels: [String: AppMetadata] = [:]
        for entry in entries {
            if let package = entry["package"], let name = entry["name"], !name.isEmpty { labels[package] = AppMetadata(name: name, icon: entry["icon"].flatMap { Data(base64Encoded: $0) }) }
        }
        log("已读取用户 \(userId) 下 \(labels.count) 个应用的名称和图标。")
        return labels
    }
    func uninstall(serial: String, package: String, userId: Int = 0) throws -> String {
        guard Self.validPackage(package) else { throw ToolError(message: "请输入完整且有效的包名，例如 com.example.app。") }
        guard userId >= 0 else { throw ToolError(message: "无效的用户 ID：\(userId)") }
        let prefix = ["-s", serial]
        var outcome: Result<String, Error>
        do {
            guard try packages(serial: serial, userId: userId, filter: package).contains(package) else {
                return "用户 \(userId) 未安装 \(package)，无需卸载。"
            }
            log("步骤 1/4 · 上传工具")
            _ = try checked(prefix + ["push", jar.path, remote])
            log("步骤 2/4 · 卸载用户 \(userId) 的应用")
            _ = try checked(prefix + ["shell", "CLASSPATH=\(remote)", "app_process", "/system/bin", "UninstallForUser0", package, String(userId)])
            log("步骤 3/4 · 核对完整包名")
            let remaining = try packages(serial: serial, userId: userId, filter: package)
            guard !remaining.contains(package) else { throw ToolError(message: "核对未通过：用户 \(userId) 仍安装此应用。") }
            outcome = .success("卸载成功，已确认用户 \(userId) 不再安装 \(package)。")
        } catch { outcome = .failure(error) }
        log("步骤 4/4 · 清理设备上的工具")
        do {
            _ = try checked(prefix + ["shell", "rm", "-f", remote])
        } catch {
            switch outcome {
            case .success(let message): throw ToolError(message: message + "\n但清理失败：\(error.localizedDescription)\n请重新连接后点击“清理工具”。")
            case .failure(let original): throw ToolError(message: original.localizedDescription + "\n清理也失败：\(error.localizedDescription)\n请重新连接后点击“清理工具”。")
            }
        }
        return try outcome.get()
    }
    func cleanup(serial: String) throws {
        _ = try checked(["-s", serial, "shell", "rm", "-f", remote, "/data/local/tmp/mac-uninstaller-app-labels.jar"])
    }
}

/// Streams `adb track-devices` frames in the background so USB/Wi-Fi device changes trigger instant UI updates.
final class ADBDeviceTracker {
    private let adb: URL
    private let onChange: () -> Void
    private let queue = DispatchQueue(label: "local.android.uninstaller.device-tracker", qos: .utility)
    private let lock = NSLock()
    private var process: Process?
    private var stopped = false

    init(adb: URL, onChange: @escaping () -> Void) {
        self.adb = adb
        self.onChange = onChange
    }

    static func drainFrames(from buffer: inout Data) -> [String]? {
        var frames: [String] = []
        while buffer.count >= 4 {
            let header = String(decoding: buffer.prefix(4), as: UTF8.self)
            guard let length = Int(header, radix: 16), length >= 0 else { return nil }
            let total = 4 + length
            guard buffer.count >= total else { break }
            let payloadData = Data(buffer.dropFirst(4).prefix(length))
            frames.append(String(decoding: payloadData, as: UTF8.self))
            buffer.removeFirst(total)
        }
        return frames
    }

    func start() {
        queue.async { [weak self] in
            self?.runLoop()
        }
    }

    func stop() {
        lock.lock()
        stopped = true
        let active = process
        process = nil
        lock.unlock()
        if let active = active, active.isRunning {
            active.terminate()
        }
    }

    private func isStopped() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return stopped
    }

    private func runLoop() {
        var lastSignature: String?
        while !isStopped() {
            let proc = Process()
            proc.executableURL = adb
            proc.arguments = ["track-devices"]
            let pipe = Pipe()
            proc.standardOutput = pipe
            proc.standardError = FileHandle.nullDevice
            proc.standardInput = FileHandle.nullDevice

            lock.lock()
            if stopped {
                lock.unlock()
                return
            }
            process = proc
            lock.unlock()

            do {
                try proc.run()
            } catch {
                Thread.sleep(forTimeInterval: 2.0)
                continue
            }

            let handle = pipe.fileHandleForReading
            var buffer = Data()
            while !isStopped() {
                let chunk = handle.availableData
                if chunk.isEmpty { break }
                buffer.append(chunk)
                guard let frames = Self.drainFrames(from: &buffer) else { break }
                for frame in frames {
                    let normalized = frame.trimmingCharacters(in: .whitespacesAndNewlines)
                    if normalized != lastSignature {
                        let initial = (lastSignature == nil)
                        lastSignature = normalized
                        if !initial || !normalized.isEmpty {
                            onChange()
                        }
                    }
                }
            }

            try? handle.close()
            if proc.isRunning { proc.terminate() }
            proc.waitUntilExit()

            lock.lock()
            if process === proc { process = nil }
            lock.unlock()

            if !isStopped() {
                Thread.sleep(forTimeInterval: 1.5)
            }
        }
    }
}
