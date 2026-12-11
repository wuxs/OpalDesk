import Foundation
import os

/// The lifetime of a device-management operation is bounded by one authenticated
/// physical transport. Reconnection creates a new channel; old requests cannot
/// transparently migrate to another peer.
public final class DeviceFileChannel: @unchecked Sendable {
    public let fingerprint: String
    public let deviceName: String
    public let generation: UInt64
    public let isCompanion: Bool
    public let client: RemoteFileBrowserClient
    private let session: OpalCastSession
    private let invalidated: OSAllocatedUnfairLock<Bool>

    public init?(session: OpalCastSession, fingerprint: String, deviceName: String, isCompanion: Bool) {
        guard let generation = session.connectedGeneration else { return nil }
        self.session = session
        self.generation = generation
        self.fingerprint = FingerprintUtil.normalize(fingerprint)
        self.deviceName = deviceName
        self.isCompanion = isCompanion
        let flag = OSAllocatedUnfairLock(initialState: false)
        self.invalidated = flag
        self.client = RemoteFileBrowserClient(uniqueRequestIDs: true, sendFrame: { frame in
            flag.withLock { closed in
                !closed && session.sendDeviceFrame(frame, generation: generation)
            }
        })
    }

    public var isConnected: Bool {
        !invalidated.withLock({ $0 }) && session.connectedGeneration == generation
    }

    public func send(_ frame: OpalCastFrame) -> Bool {
        invalidated.withLock { closed in
            !closed && session.sendDeviceFrame(frame, generation: generation)
        }
    }

    public func sendPaced(_ frame: OpalCastFrame) async -> Bool {
        guard isConnected else { return false }
        await session.waitForSendCapacity()
        guard !Task.isCancelled else { return false }
        return send(frame)
    }

    public func invalidate(reason: String) {
        let first = invalidated.withLock { value in
            if value { return false }
            value = true
            return true
        }
        if first { client.handleSessionDisconnected(reason: reason) }
    }
}
