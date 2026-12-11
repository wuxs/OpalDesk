import Foundation

/// Separate mount roots prevent same-name phones and concurrent journal
/// updates from interfering. No network operations are performed by selection.
@MainActor
public final class DeviceFinderMountRegistry {
    public let root: URL
    private var managers: [String: FinderMountManager] = [:]
    public init(root: URL = FinderMountManager.defaultMountsRootURL().appendingPathComponent("Devices", isDirectory: true)) {
        self.root = root
    }
    public nonisolated static func validID(_ fingerprint: String) -> String? {
        let id = FingerprintUtil.normalize(fingerprint)
        guard id.count == 64, id.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }) else { return nil }
        return id
    }
    public func existing(_ fingerprint: String) -> FinderMountManager? {
        guard let id = Self.validID(fingerprint) else { return nil }
        return managers[id]
    }
    public func manager(for fingerprint: String, commandExecutor: MountCommandExecutor? = nil) -> FinderMountManager? {
        guard let id = Self.validID(fingerprint) else { return nil }
        if let existing = managers[id] { return existing }
        let manager = FinderMountManager(mountsRootURL: root.appendingPathComponent(id, isDirectory: true), commandExecutor: commandExecutor)
        managers[id] = manager
        return manager
    }
    public func detachAll() {
        for manager in managers.values { manager.detachUnmountForTermination() }
    }
    /// Only call before opening new mounts. Recover each independent journal.
    public nonisolated static func recover(root: URL) async {
        let entries = (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: [.isDirectoryKey, .isSymbolicLinkKey])) ?? []
        for entry in entries {
            let values = try? entry.resourceValues(forKeys: [.isDirectoryKey, .isSymbolicLinkKey])
            let id = FingerprintUtil.normalize(entry.lastPathComponent)
            guard id == entry.lastPathComponent, id.count == 64,
                  id.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }),
                  values?.isDirectory == true, values?.isSymbolicLink != true else { continue }
            await FinderMountManager(mountsRootURL: entry).recoverOrphanedMounts()
        }
    }
}
