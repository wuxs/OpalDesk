import Foundation
import Testing
@testable import OpalDeskCore

struct DownloadTaskStoreTests {
    @Test("Interrupted downloads restore their device and actual checkpoint size, not saved progress")
    func restoresCheckpoint() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = DownloadTaskStore(storageURL: dir.appendingPathComponent("tasks.json"))
        let dest = dir.appendingPathComponent("file.bin")
        let id = "down-" + UUID().uuidString
        var item = RemoteFileTransferItem(id: id, direction: .download, fileName: "file.bin",
            localURL: dest, remotePath: "/sdcard/file.bin", totalBytes: 100,
            transferredBytes: 20, state: .inProgress)
        item.deviceFingerprint = String(repeating: "a", count: 64)
        item.deviceName = "Device A"
        try Data(repeating: 7, count: 31).write(to: DownloadTaskStore.checkpoint(destination: dest, id: id))
        try store.save([item])
        let restored = try #require(store.load().first)
        #expect(restored.id == id)
        #expect(restored.deviceFingerprint == item.deviceFingerprint)
        #expect(restored.transferredBytes == 31)
        #expect(restored.canRetry)
        item.state = .completed
        try store.save([item])
        #expect(try store.load().isEmpty)
    }
}
