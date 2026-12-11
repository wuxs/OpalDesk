import Foundation

/// Limits disk hashing and bulk streaming without scheduling media or control frames.
public actor BulkTransferGate {
    private struct Waiter {
        let device: String
        let token: UUID
        let continuation: CheckedContinuation<UUID, Error>
    }
    private let limit: Int
    private var active: [String: UUID] = [:]
    private var waiting: [Waiter] = []

    public init(limit: Int = 2) { self.limit = max(1, limit) }

    public func acquire(device: String) async throws -> UUID {
        try Task.checkCancellation()
        let token = UUID()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                if Task.isCancelled {
                    continuation.resume(throwing: CancellationError())
                    return
                }
                waiting.append(Waiter(device: device, token: token, continuation: continuation))
                drain()
            }
        } onCancel: {
            Task { await self.cancelWaiting(token) }
        }
    }

    public func release(device: String, token: UUID) {
        guard active[device] == token else { return }
        active.removeValue(forKey: device)
        drain()
    }

    private func cancelWaiting(_ token: UUID) {
        guard let index = waiting.firstIndex(where: { $0.token == token }) else { return }
        waiting.remove(at: index).continuation.resume(throwing: CancellationError())
        drain()
    }

    private func drain() {
        while active.count < limit,
              let index = waiting.firstIndex(where: { active[$0.device] == nil }) {
            let next = waiting.remove(at: index)
            active[next.device] = next.token
            next.continuation.resume(returning: next.token)
        }
    }

    var activeCount: Int { active.count }
    var waitingCount: Int { waiting.count }
}
