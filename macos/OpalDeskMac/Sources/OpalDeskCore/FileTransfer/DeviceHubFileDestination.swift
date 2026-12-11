/// The hub may display a Bonjour fingerprint prefix, but a file window must
/// address exactly one known full identity. An offline collision is still a
/// collision; opening the remaining online peer would be surprising.
public enum DeviceHubFileDestination {
    public static func bonjour(prefix: String, known: [String], online: Set<String>) -> String? {
        let matches = Set(known.filter { FingerprintUtil.matches(actualFullHex: $0, expected: prefix) })
        guard matches.count == 1, let id = matches.first, online.contains(id) else { return nil }
        return id
    }
}
