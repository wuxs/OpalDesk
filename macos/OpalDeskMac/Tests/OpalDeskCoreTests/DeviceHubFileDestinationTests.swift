import Testing
@testable import OpalDeskCore

@Suite("Device hub files shortcut")
struct DeviceHubFileDestinationTests {
    private let prefix = "aabbccddeeff0011"
    private var a: String { prefix + String(repeating: "a", count: 48) }
    private var b: String { prefix + String(repeating: "b", count: 48) }
    private let other = String(repeating: "c", count: 64)

    @Test func uniqueOnlinePeer() {
        #expect(DeviceHubFileDestination.bonjour(prefix: prefix, known: [a, a, other], online: [a, other]) == a)
    }

    @Test func offlinePeerCannotRouteToOnlinePeer() {
        #expect(DeviceHubFileDestination.bonjour(prefix: prefix, known: [a, other], online: [other]) == nil)
        #expect(DeviceHubFileDestination.bonjour(prefix: prefix, known: [a, b], online: [b]) == nil)
    }

    @Test func noWeakOrUnknownTarget() {
        #expect(DeviceHubFileDestination.bonjour(prefix: "aa", known: [a], online: [a]) == nil)
        #expect(DeviceHubFileDestination.bonjour(prefix: other, known: [a], online: [a]) == nil)
    }
}
