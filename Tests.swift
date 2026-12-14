import Foundation

@main struct EngineTests {
    static func main() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("uninstaller-tests-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        var passed = 0
        for scenario in ["success", "uninstall_fail", "verify_fail", "cleanup_fail", "query_error", "absent", "push_fail", "similar", "both_fail"] {
            let folder = root.appendingPathComponent(scenario)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let mock = folder.appendingPathComponent("adb")
            let script = """
            #!/bin/sh
            cd "$(dirname "$0")"
            echo "$*" >> calls
            case "$*" in
              *"pm list packages"*)
                if [ "\(scenario)" = query_error ]; then echo 'Error: permission denied'; exit 0; fi
                if [ "\(scenario)" = absent ]; then exit 0; fi
                if [ ! -f queried ]; then touch queried; echo package:com.example.app; echo package:android
                elif [ "\(scenario)" = verify_fail ]; then echo package:com.example.app
                elif [ "\(scenario)" = similar ]; then echo package:com.example.app.extra
                fi ;;
              *" push "*) if [ "\(scenario)" = push_fail ]; then echo 'push failed'; exit 1; fi ;;
              *app_process*) if [ "\(scenario)" = uninstall_fail ] || [ "\(scenario)" = both_fail ]; then echo 'uninstall failed'; exit 1; fi ;;
              *"rm -f"*) if [ "\(scenario)" = cleanup_fail ] || [ "\(scenario)" = both_fail ]; then echo 'cleanup failed'; exit 1; fi ;;
            esac
            """
            try script.write(to: mock, atomically: true, encoding: .utf8)
            try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: mock.path)
            let engine = ADBEngine(adb: mock, jar: folder.appendingPathComponent("tool.jar"))
            let successExpected = ["success", "absent", "similar"].contains(scenario)
            do {
                _ = try engine.uninstall(serial: "test-device", package: "com.example.app")
                precondition(successExpected, "Expected failure: \(scenario)")
            } catch {
                precondition(!successExpected, "Unexpected error: \(scenario): \(error)")
                if scenario == "both_fail" { precondition(error.localizedDescription.contains("uninstall failed") && error.localizedDescription.contains("cleanup failed")) }
            }
            let calls = try String(contentsOf: folder.appendingPathComponent("calls"), encoding: .utf8)
            if scenario != "absent" { precondition(calls.contains("rm -f"), "Cleanup missing: \(scenario)") }
            if scenario == "absent" || scenario == "query_error" { precondition(!calls.contains("app_process")) }
            passed += 1
        }
        let invalid = ADBEngine(adb: root.appendingPathComponent("missing"), jar: root)
        do { _ = try invalid.uninstall(serial: "device", package: "com.app;rm -rf /"); fatalError("Invalid package accepted") }
        catch { precondition(error.localizedDescription.contains("有效")) }
        passed += 1
        // A hanging child must be terminated within the configured timeout.
        let slow = root.appendingPathComponent("slow")
        try "#!/bin/sh\nexec /bin/sleep 10\n".write(to: slow, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: slow.path)
        let start = Date()
        do { _ = try ADBEngine(adb: slow, jar: root).run([], timeout: 0.1); fatalError("Timeout missing") }
        catch { precondition(error.localizedDescription.contains("超时")); precondition(Date().timeIntervalSince(start) < 4) }
        passed += 1
        // Parse multi-user / phone clone output from `pm list users`.
        let parsedUsers = ADBEngine.parseUsers("""
        Users:
            UserInfo{0:机主:c13} running
            UserInfo{10:手机分身:10} running
            UserInfo{999:XSpace:800010}
        """)
        precondition(parsedUsers.count == 3, "Expected 3 users")
        precondition(parsedUsers[0].id == 0 && parsedUsers[0].name == "机主" && parsedUsers[0].running)
        precondition(parsedUsers[1].id == 10 && parsedUsers[1].name == "手机分身" && parsedUsers[1].running)
        precondition(parsedUsers[2].id == 999 && parsedUsers[2].name == "XSpace" && !parsedUsers[2].running)
        passed += 1
        // Uninstall from a secondary user (e.g., phone clone user 10) must pass --user 10 and userId 10.
        let cloneFolder = root.appendingPathComponent("clone_user")
        try FileManager.default.createDirectory(at: cloneFolder, withIntermediateDirectories: true)
        let cloneMock = cloneFolder.appendingPathComponent("adb")
        let cloneScript = """
        #!/bin/sh
        cd "$(dirname "$0")"
        echo "$*" >> calls
        case "$*" in
          *"pm list packages --user 10"*)
            if [ ! -f queried ]; then touch queried; echo package:com.example.clone; fi ;;
        esac
        """
        try cloneScript.write(to: cloneMock, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: cloneMock.path)
        let cloneEngine = ADBEngine(adb: cloneMock, jar: cloneFolder.appendingPathComponent("tool.jar"))
        let cloneMsg = try cloneEngine.uninstall(serial: "test-device", package: "com.example.clone", userId: 10)
        precondition(cloneMsg.contains("用户 10"))
        let cloneCalls = try String(contentsOf: cloneFolder.appendingPathComponent("calls"), encoding: .utf8)
        precondition(cloneCalls.contains("pm list packages --user 10 com.example.clone"))
        precondition(cloneCalls.contains("UninstallForUser0 com.example.clone 10"))
        passed += 1
        // Parse `adb track-devices` length-prefixed frames across partial reads.
        var trackBuffer = Data("0000001012345678\t".utf8)
        let firstBatch = ADBDeviceTracker.drainFrames(from: &trackBuffer)
        precondition(firstBatch == [""], "Expected empty initial frame")
        trackBuffer.append(Data("device\n0000".utf8))
        let secondBatch = ADBDeviceTracker.drainFrames(from: &trackBuffer)
        precondition(secondBatch == ["12345678\tdevice\n", ""], "Expected device connect + disconnect frames")
        precondition(trackBuffer.isEmpty)
        passed += 1
        print("PASS: \(passed) workflow tests; no Android device used.")
    }
}
