import Foundation
import Testing
@testable import OpalDeskCore

struct BulkTransferGateTests {
    @Test("Bulk queue isolates devices, admits other peers and releases cancelled waiters")
    func isolatedAdmission() async throws {
        let gate = BulkTransferGate()
        let a = try await gate.acquire(device: "A")
        let b = try await gate.acquire(device: "B")
        let waitingA = Task { try await gate.acquire(device: "A") }
        let waitingC = Task { try await gate.acquire(device: "C") }
        #expect(await gate.activeCount == 2)
        await gate.release(device: "B", token: b)
        let c = try await waitingC.value
        #expect(await gate.activeCount == 2)
        waitingA.cancel()
        do { _ = try await waitingA.value; Issue.record("Cancelled waiter acquired a lease") }
        catch { #expect(error is CancellationError) }
        await gate.release(device: "A", token: a)
        let next = try await gate.acquire(device: "A")
        await gate.release(device: "A", token: a)
        #expect(await gate.activeCount == 2)
        await gate.release(device: "A", token: next)
        await gate.release(device: "C", token: c)
        #expect(await gate.activeCount == 0)
        #expect(await gate.waitingCount == 0)
    }
}
