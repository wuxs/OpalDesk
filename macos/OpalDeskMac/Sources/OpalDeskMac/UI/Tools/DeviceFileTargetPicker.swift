import SwiftUI
import OpalDeskCore

struct DeviceFileTargetPicker: View {
    @Bindable var model: AppModel
    @Environment(\.openWindow) private var openWindow
    var allowSelection: Bool = true

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "iphone")
                .foregroundStyle(.secondary)
            Picker(OpalL10n.text("files.device.target"), selection: Binding(
                get: { model.fileDeviceFingerprint ?? "" },
                set: { model.selectFileDevice($0) }
            )) {
                Text(OpalL10n.text("files.device.choose")).tag("")
                ForEach(model.fileDeviceChoices) { device in
                    let online = model.backgroundDevices.contains { $0.id == device.id && $0.state.isConnected }
                    Text(device.name + " · " + OpalL10n.text(model.isCastingDevice(device.id) ? "files.device.casting" : (online ? "files.device.online" : "files.device.offline")) + " · " + String(device.id.prefix(8))).tag(device.id)
                }
                if let selected = model.fileDeviceFingerprint,
                   !model.fileDeviceChoices.contains(where: { $0.id == selected }) {
                    Text(model.fileDeviceName).tag(selected)
                }
            }
            .labelsHidden()
            .frame(minWidth: 140, idealWidth: 190, maxWidth: 230)
            .disabled(!allowSelection || !model.canSwitchFileDevice)
            Circle().fill(model.isFileDeviceConnected ? Color.green : Color.secondary)
                .frame(width: 7, height: 7)
            Text(OpalL10n.text(model.isFileDeviceConnected ? "files.device.online" : "files.device.offline"))
                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                .fixedSize()
            if !model.isFileDeviceConnected, let selected = model.fileDeviceFingerprint {
                Button {
                    model.selectFileDevice(selected)
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .buttonStyle(.borderless)
                .help(OpalL10n.text("files.device.reconnect"))
                .disabled(model.apkInstallState.isInProgress)
            }
            if let selected = model.fileDeviceFingerprint {
                Button {
                    openWindow(id: "device-files", value: selected)
                } label: {
                    Image(systemName: "macwindow.badge.plus")
                }
                .buttonStyle(.borderless)
                .help("Open independent device window")
            }
        }
        .controlSize(.small)
    }
}
