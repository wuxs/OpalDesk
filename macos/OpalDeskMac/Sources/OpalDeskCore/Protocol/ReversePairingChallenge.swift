import Foundation
import CryptoKit

/// One-time, local-only QR secret; HELLO carries only a certificate-bound commitment.
public enum ReversePairingChallenge {
    public static func makeSecret() -> String {
        var rng = SystemRandomNumberGenerator()
        return (0..<16).map { _ in String(format: "%02x", UInt8.random(in: 0...255, using: &rng)) }.joined()
    }

    public static func commitment(secret: String, fingerprint: String) -> String? {
        let fp = fingerprint.replacingOccurrences(of: ":", with: "").lowercased()
        guard secret.range(of: "^[0-9a-f]{32}$", options: .regularExpression) != nil,
              fp.range(of: "^[0-9a-f]{64}$", options: .regularExpression) != nil else { return nil }
        let digest = SHA256.hash(data: Data((secret + ":" + fp).utf8))
        return "reverse-pinned:" + digest.map { String(format: "%02x", $0) }.joined()
    }
}
