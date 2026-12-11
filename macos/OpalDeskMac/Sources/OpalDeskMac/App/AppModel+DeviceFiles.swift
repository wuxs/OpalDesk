import Foundation
import OpalDeskCore

public struct FileDeviceChoice: Identifiable, Equatable {
    public let id: String
    public let name: String
}

extension AppModel {
    public var isFileDeviceConnected: Bool {
        // Observe both published state snapshots as well as the transport lease.
        _ = companionState
        _ = sessionState
        _ = backgroundDevices
        return deviceFileChannel?.isConnected == true
    }

    public var fileDeviceChoices: [FileDeviceChoice] {
        var choices: [FileDeviceChoice] = []
        func add(_ fingerprint: String, _ name: String) {
            let id = FingerprintUtil.normalize(fingerprint)
            guard !id.isEmpty, !choices.contains(where: { $0.id == id }) else { return }
            choices.append(FileDeviceChoice(id: id, name: name))
        }
        if let target = companionTarget { add(target.certFingerprint, target.deviceName) }
        for device in backgroundDevices { add(device.id, device.name) }
        if isAuthenticated, let activeConnection { add(activeConnection.fingerprint, activeConnection.deviceName) }
        for peer in discovery.bonjourDevices {
            if let trusted = discovery.trustStore.find(byFingerprint: peer.fingerprintPrefix),
               !trusted.authToken.isEmpty { add(trusted.certFingerprint, peer.displayName) }
        }
        for trusted in discovery.trustStore.allDevices() where !trusted.authToken.isEmpty {
            add(trusted.certFingerprint, trusted.deviceName)
        }
        return choices
    }

    public var canSwitchFileDevice: Bool {
        !apkInstallState.isInProgress && apkInstallerContext?.remoteFilePath == nil
    }

    public func selectFileDevice(_ fingerprint: String) {
        guard (canSwitchFileDevice || (fileDeviceFingerprint == fingerprint && !apkInstallState.isInProgress)),
              let choice = fileDeviceChoices.first(where: { $0.id == fingerprint }) else { return }
        if fileDeviceFingerprint != fingerprint {
            // Changing the browser's selection is not a device disconnect.
            // The previous device's uploads/downloads continue on its lease.
            resetFileBrowserSelection(reason: nil)
            fileDeviceFingerprint = fingerprint
            refreshSelectedFinderMountState()
            fileDeviceName = choice.name
            fileBrowserCurrentPath = "/sdcard"
        }
        if deviceConnections.existing(fingerprint)?.isAuthenticated == true {
            reconcileFileDeviceChannel()
            return
        }
        if let peer = discovery.bonjourDevices.first(where: {
            discovery.trustStore.find(byFingerprint: $0.fingerprintPrefix)?.certFingerprint == fingerprint
        }) {
            _ = connectBackgroundDevice(peer)
        } else if isAuthenticated, let active = activeConnection,
                  FingerprintUtil.normalize(active.fingerprint) == fingerprint,
                  let trusted = discovery.trustStore.find(byFingerprint: fingerprint),
                  let endpoint = activeSessionEndpoint, !trusted.authToken.isEmpty {
            if case .tlsPinned = endpoint.security {
                connectBackgroundDevice(trusted, endpoint: endpoint)
            }
        } else if let trusted = discovery.trustStore.find(byFingerprint: fingerprint),
                  !trusted.authToken.isEmpty,
                  let host = trusted.lastHost, let port = trusted.lastPort {
            let endpoint = OpalCastEndpoint(target: .hostPort(host: host, port: port),
                security: .tlsPinned(expectedFingerprint: trusted.certFingerprint), autoReconnect: true)
            connectBackgroundDevice(trusted, endpoint: endpoint)
        }
        reconcileFileDeviceChannel()
    }

    /// Initial choice is explicit when multiple devices are available. A lone
    /// device can be selected automatically, but its identity never follows
    /// later cast-window changes.
    func ensureFileDeviceSelection() {
        if fileDeviceFingerprint == nil, fileDeviceChoices.count == 1,
           let first = fileDeviceChoices.first { selectFileDevice(first.id) }
        reconcileFileDeviceChannel()
    }

    func reconcileFileDeviceChannel() {
        guard let fingerprint = fileDeviceFingerprint else { return }
        let manager = deviceConnections.existing(fingerprint)
        if let existing = deviceFileChannel, existing.isConnected,
           existing.fingerprint == fingerprint {
            if existing.isCompanion || manager?.isAuthenticated != true { return }
        }
        if deviceFileChannel != nil {
            invalidateFileDeviceChannel(reason: OpalL10n.text("app.files.disconnected"))
        }
        // Background control is the primary route. Retain an explicitly
        // selected authenticated cast channel for legacy USB-only devices.
        let channel = manager?.openDeviceFileChannel(fingerprint: fingerprint)
        if let channel {
            deviceFileChannel = channel
        } else if manager == nil, isAuthenticated, let active = activeConnection,
                  FingerprintUtil.normalize(active.fingerprint) == fingerprint {
            deviceFileChannel = DeviceFileChannel(session: session, fingerprint: fingerprint,
                deviceName: active.deviceName, isCompanion: false)
        }
        if isFileDeviceConnected {
            fileDeviceName = deviceFileChannel?.deviceName ?? fileDeviceName
            refreshFileBrowser(path: fileBrowserCurrentPath)
        }
    }

    func invalidateFileDeviceChannel(reason: String) {
        let old = deviceFileChannel
        old?.invalidate(reason: reason)
        resetFileBrowserSelection(reason: reason)
        for (id, channel) in deviceUploadChannels where channel === old {
            cancelFileTransfer(id)
        }
        if apkInstallState.isInProgress {
            activeApkInstallTask?.cancel()
            apkInstallState = .failed(message: reason)
        }
    }

    private func resetFileBrowserSelection(reason: String?) {
        deviceFileChannel = nil
        fileBrowserDirectoryTask?.cancel()
        fileBrowserStorageTask?.cancel()
        quickLookDownloadTask?.cancel()
        quickLookRequestID = nil
        quickLookLoadingPath = nil
        fileBrowserItems = []
        fileBrowserStorageReport = nil
        fileBrowserThumbnailCache.removeAll()
        inFlightThumbnailPaths.removeAll()
        isLoadingFileBrowser = false
        isScanningRemoteStorage = false
        fileBrowserError = reason
        retireDisconnectedFinderMounts()
    }
}
