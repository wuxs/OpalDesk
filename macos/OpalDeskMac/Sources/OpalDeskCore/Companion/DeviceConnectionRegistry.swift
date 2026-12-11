import Foundation

/// Each trusted device has exactly one background manager. The legacy
/// companion manager serves the first device so existing media/clipboard
/// integration remains intact. Additional managers never replace it.
@MainActor
public final class DeviceConnectionRegistry {
    public struct Snapshot: Identifiable, Equatable, Sendable {
        public let id: String
        public let name: String
        public let state: CompanionConnectionState
    }

    private let primary: CompanionConnectionManager
    private var primaryID: String?
    private var managers: [String: CompanionConnectionManager] = [:]
    public init(primary: CompanionConnectionManager) { self.primary = primary }
    public var fingerprints: [String] { managers.keys.sorted() }
    public func existing(_ fingerprint: String) -> CompanionConnectionManager? {
        managers[FingerprintUtil.normalize(fingerprint)]
    }
    public func manager(for fingerprint: String, make: () -> CompanionConnectionManager) -> CompanionConnectionManager {
        let id = FingerprintUtil.normalize(fingerprint)
        if let existing = managers[id] { return existing }
        let manager: CompanionConnectionManager
        if primaryID == nil {
            primaryID = id
            manager = primary
        } else {
            manager = make()
        }
        manager.setDeviceManagementTarget(id)
        managers[id] = manager
        manager.setAutoConnectEnabled(true)
        return manager
    }
    public func snapshots() -> [Snapshot] {
        fingerprints.compactMap { id in
            guard let manager = managers[id], let target = manager.activeTarget else { return nil }
            return Snapshot(id: id, name: target.deviceName, state: manager.connectionState)
        }
    }
    public func remove(_ fingerprint: String) {
        let id = FingerprintUtil.normalize(fingerprint)
        guard let manager = managers.removeValue(forKey: id) else { return }
        manager.disconnect()
        manager.updateDiscoveredDevices([])
        if primaryID == id { primaryID = nil }
    }
    public func disconnectAll() {
        for id in fingerprints { remove(id) }
    }

    public func retryEligibleDevices() {
        for id in fingerprints { managers[id]?.retryPinnedDeviceIfEligible() }
    }
}
