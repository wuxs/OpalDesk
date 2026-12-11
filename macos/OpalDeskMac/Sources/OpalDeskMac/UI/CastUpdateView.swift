import AppKit
import CryptoKit
import Foundation
import SwiftUI

private struct CastMacRelease: Sendable {
    let tag: String
    let name: String
    let url: URL
    let size: Int64
    let digest: String
    let notes: String
}

private enum CastMacUpdate {
    static let repo = "https://github.com/lengsukq/OpalDesk/releases/download/"
    static let api = URL(string: "https://api.github.com/repos/lengsukq/OpalDesk/releases?per_page=100")!
    static let hosts: Set<String> = ["github.com", "api.github.com", "objects.githubusercontent.com",
        "release-assets.githubusercontent.com", "github-releases.githubusercontent.com"]

    static func allowed(_ url: URL?) -> Bool {
        guard let url else { return false }
        return url.scheme == "https" && url.user == nil && url.password == nil &&
            (url.port == nil || url.port == 443) && hosts.contains(url.host ?? "")
    }

    static func version(_ raw: String) -> [Int]? {
        let tag = raw.hasPrefix("v") ? String(raw.dropFirst()) : raw
        let parts = tag.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3, parts.allSatisfy({ !$0.isEmpty && $0.count <= 6 && $0.allSatisfy { $0.isASCII && $0.isNumber } }) else { return nil }
        let values = parts.compactMap { Int($0) }
        return values.count == 3 ? values : nil
    }

    static func session() -> URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 900
        config.httpAdditionalHeaders = ["User-Agent": "OpalCast-macOS"]
        return URLSession(configuration: config, delegate: CastUpdateRedirectGuard(), delegateQueue: nil)
    }

    private struct Release: Decodable {
        let tag_name: String
        let draft: Bool
        let prerelease: Bool
        let body: String?
        let assets: [Asset]
    }
    private struct Asset: Decodable {
        let name: String
        let browser_download_url: String
        let size: Int64
        let digest: String?
    }

    static func latest(current: String) async throws -> CastMacRelease? {
        guard let installed = version(current) else { throw URLError(.cannotParseResponse) }
        let client = session()
        defer { client.invalidateAndCancel() }
        let (bytes, response) = try await client.bytes(from: api)
        guard (response as? HTTPURLResponse)?.statusCode == 200, allowed(response.url) else { throw URLError(.badServerResponse) }
        let maximum = 8 * 1024 * 1024
        guard response.expectedContentLength <= Int64(maximum) else { throw URLError(.dataLengthExceedsMaximum) }
        var data = Data()
        for try await byte in bytes {
            guard data.count < maximum else { throw URLError(.dataLengthExceedsMaximum) }
            data.append(byte)
        }
        try Task.checkCancellation()
        let releases = try JSONDecoder().decode([Release].self, from: data)
        var best: CastMacRelease?
        var bestVersion = installed
        for release in releases where !release.draft && !release.prerelease {
            guard let candidate = version(release.tag_name),
                  bestVersion.lexicographicallyPrecedes(candidate) else { continue }
            let name = "OpalCast_\(release.tag_name)-macos.zip"
            let expected = repo + release.tag_name + "/" + name
            for asset in release.assets where asset.name == name && asset.browser_download_url == expected {
                guard let url = URL(string: expected), let digest = asset.digest,
                      digest.range(of: "^sha256:[a-fA-F0-9]{64}$", options: .regularExpression) != nil,
                      asset.size > 0, asset.size <= 512 * 1024 * 1024 else { continue }
                best = CastMacRelease(tag: release.tag_name, name: name, url: url, size: asset.size,
                    digest: String(digest.dropFirst(7)).lowercased(), notes: String((release.body ?? "").prefix(4000)))
                bestVersion = candidate
            }
        }
        return best
    }

    static func download(_ release: CastMacRelease, progress: @Sendable (Int) async -> Void) async throws -> URL {
        let client = session()
        defer { client.invalidateAndCancel() }
        let (bytes, response) = try await client.bytes(from: release.url)
        guard (response as? HTTPURLResponse)?.statusCode == 200, allowed(response.url),
              response.expectedContentLength < 0 || response.expectedContentLength == release.size else {
            throw URLError(.badServerResponse)
        }
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: false,
            attributes: [.posixPermissions: 0o700])
        defer { try? FileManager.default.removeItem(at: directory) }
        let temp = directory.appendingPathComponent("update.part")
        guard FileManager.default.createFile(atPath: temp.path, contents: nil) else { throw URLError(.cannotCreateFile) }
        let handle = try FileHandle(forWritingTo: temp)
        defer { try? handle.close() }
        var hash = SHA256()
        var block = Data()
        block.reserveCapacity(64 * 1024)
        var total: Int64 = 0
        var lastPercent = -1
        for try await byte in bytes {
            guard total < release.size else { throw URLError(.dataLengthExceedsMaximum) }
            total += 1
            block.append(byte)
            if block.count == 64 * 1024 || total == release.size {
                try Task.checkCancellation()
                try handle.write(contentsOf: block)
                hash.update(data: block)
                block.removeAll(keepingCapacity: true)
                let percent = Int(total * 100 / release.size)
                if percent != lastPercent { lastPercent = percent; await progress(percent) }
            }
        }
        guard total == release.size, hash.finalize().map({ String(format: "%02x", $0) }).joined() == release.digest else {
            throw URLError(.cannotDecodeContentData)
        }
        try handle.synchronize()
        try handle.close()
        try Task.checkCancellation()
        let folder = try FileManager.default.url(for: .downloadsDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        let destination = folder.appendingPathComponent(release.name)
        let unique = FileManager.default.fileExists(atPath: destination.path)
            ? folder.appendingPathComponent("OpalCast-\(UUID().uuidString).zip") : destination
        try FileManager.default.moveItem(at: temp, to: unique)
        return unique
    }
}

private final class CastUpdateRedirectGuard: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                    completionHandler: @escaping @Sendable (URLRequest?) -> Void) {
        completionHandler(CastMacUpdate.allowed(request.url) ? request : nil)
    }
}

struct CastUpdateView: View {
    @Environment(\.locale) private var locale
    @State private var release: CastMacRelease?
    @State private var status = ""
    @State private var busy = false
    @State private var work: Task<Void, Never>?
    @State private var downloaded: URL?
    @State private var percent: Int?

    private var current: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "Unknown"
    }
    private func t(_ zh: String, _ en: String) -> String {
        locale.identifier.hasPrefix("zh") ? zh : en
    }

    var body: some View {
        OpalSettingsGroup(title: t("软件更新", "Software update")) {
            VStack(alignment: .leading, spacing: OpalSpacing.md) {
                HStack(spacing: OpalSpacing.md) {
                    OpalIconBadge(
                        systemName: "arrow.down.circle.fill",
                        tint: OpalFluidPalette.brandBlue,
                        size: 38,
                        iconSize: 18,
                        cornerRadius: 12
                    )
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: OpalSpacing.sm) {
                            Text("OpalCast").font(.headline)
                            StatusBadgeView(text: "v\(current)", color: OpalFluidPalette.brandBlue)
                        }
                        if !status.isEmpty {
                            Text(status)
                                .font(.caption)
                                .foregroundStyle(OpalFluidPalette.secondaryText)
                        }
                    }
                    Spacer()
                    if busy {
                        if let percent { ProgressView(value: Double(percent), total: 100).frame(width: 75) }
                        else { ProgressView().controlSize(.small) }
                        Button(t("取消", "Cancel")) { work?.cancel() }
                            .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .small, isPill: true))
                    } else {
                        Button(t("检查更新", "Check for updates")) { check() }
                            .buttonStyle(OpalLiquidButtonStyle(variant: .prominent, size: .small, isPill: true))
                    }
                }

                if let release {
                    VStack(alignment: .leading, spacing: OpalSpacing.sm) {
                        HStack(spacing: OpalSpacing.sm) {
                            Text("\(current) → \(release.tag)")
                                .font(.subheadline.weight(.semibold))
                            StatusBadgeView(
                                text: ByteCountFormatter.string(fromByteCount: release.size, countStyle: .file),
                                color: OpalFluidPalette.brandCyan
                            )
                            Spacer()
                            Button(t("下载更新", "Download update")) { download(release) }
                                .buttonStyle(OpalLiquidButtonStyle(variant: .emerald, size: .small, isPill: true))
                                .disabled(busy)
                        }
                        if !release.notes.isEmpty {
                            ScrollView {
                                Text(release.notes)
                                    .font(.caption)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .textSelection(.enabled)
                            }
                            .frame(maxHeight: 150)
                            .padding(OpalSpacing.sm)
                            .opalGlassSurface(.inset, cornerRadius: OpalRadius.tile)
                        }
                    }
                    .padding(OpalSpacing.md)
                    .opalGlassSurface(.card, cornerRadius: OpalRadius.card)
                }

                if let downloaded {
                    HStack {
                        Spacer()
                        Button(t("在 Finder 中查看", "Show in Finder")) {
                            NSWorkspace.shared.activateFileViewerSelecting([downloaded])
                        }
                        .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .small, isPill: true))
                    }
                }
            }
            .padding(OpalSpacing.md)
        }
        .onDisappear { work?.cancel() }
    }

    private func check() {
        busy = true
        release = nil
        status = t("正在检查…", "Checking…")
        work = Task {
            defer { busy = false; work = nil }
            do {
                release = try await CastMacUpdate.latest(current: current)
                status = release == nil ? t("未找到适用的新稳定版本。", "No newer compatible stable release.") : ""
            } catch {
                status = Task.isCancelled ? t("已取消", "Cancelled") : t("检查失败：", "Check failed: ") + error.localizedDescription
            }
        }
    }

    private func download(_ release: CastMacRelease) {
        busy = true
        percent = 0
        downloaded = nil
        status = t("正在下载并校验…", "Downloading and verifying…")
        work = Task {
            defer { busy = false; work = nil; percent = nil }
            do {
                downloaded = try await CastMacUpdate.download(release) { value in
                    await MainActor.run { percent = value }
                }
                status = t("校验通过。请解压 ZIP，退出 OpalCast 后替换应用。", "Verified. Extract the ZIP and replace OpalCast after quitting.")
            } catch {
                status = Task.isCancelled ? t("已取消", "Cancelled") : t("下载失败：", "Download failed: ") + error.localizedDescription
            }
        }
    }
}
