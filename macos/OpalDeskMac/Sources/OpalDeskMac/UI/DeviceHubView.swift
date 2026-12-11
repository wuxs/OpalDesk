import AppKit
import OpalDeskCore
import SwiftUI

enum HubSection: String, CaseIterable, Identifiable {
    case devices
    case popouts
    case settings
    case diagnostics

    var id: String { rawValue }

    var navLabel: String {
        switch self {
        case .devices: return OpalL10n.text("hub.nav.devices")
        case .popouts: return OpalL10n.text("hub.nav.popouts")
        case .settings: return OpalL10n.text("hub.nav.settings")
        case .diagnostics: return OpalL10n.text("hub.nav.diagnostics")
        }
    }

    var title: String {
        switch self {
        case .devices: return OpalL10n.text("hub.nav.devices.title")
        case .popouts: return OpalL10n.text("hub.nav.popouts")
        case .settings: return OpalL10n.text("hub.nav.settings")
        case .diagnostics: return OpalL10n.text("hub.nav.diagnostics")
        }
    }

    var subtitle: String {
        switch self {
        case .devices: return OpalL10n.text("hub.nav.devices.sub")
        case .popouts: return OpalL10n.text("hub.nav.popouts.sub")
        case .settings: return OpalL10n.text("hub.nav.settings.sub")
        case .diagnostics: return OpalL10n.text("hub.nav.diagnostics.sub")
        }
    }

    var icon: String {
        switch self {
        case .devices: return "macbook.and.iphone"
        case .popouts: return "square.grid.2x2"
        case .settings: return "slider.horizontal.3"
        case .diagnostics: return "waveform.path.ecg"
        }
    }

    var tint: Color {
        switch self {
        case .devices: return OpalFluidPalette.brandBlue
        case .popouts: return OpalFluidPalette.brandCyan
        case .settings: return OpalFluidPalette.brandIndigo
        case .diagnostics: return OpalFluidPalette.brandViolet
        }
    }
}

/// LightIsle-inspired iOS-refined macOS workstation hub featuring a continuous fluid canvas,
/// floating Liquid Glass icon rail, fixed breathable page header, and luminous top-lit content cards.
public struct DeviceHubView: View {
    private enum Layout {
        static let maxContentWidth: CGFloat = 1200
        static let collapsedRailWidth: CGFloat = 68
        static let expandedRailWidth: CGFloat = 210
    }

    @Bindable public var model: AppModel
    @Environment(\.openWindow) private var openWindow
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @AppStorage("opaldesk.workspace.sidebarExpanded") private var sidebarExpanded: Bool = true
    @State private var activeSection: HubSection = .devices
    @State private var showingStatusPopover: Bool = false
    @Namespace private var railSelectionNamespace

    @State var manualHost: String = ""
    @State var deviceSearchQuery: String = ""
    enum WorkspaceDeviceSelection: Equatable {
        case adb(String), tether(String), bonjour(String)
    }
    @State var workspaceDevice: WorkspaceDeviceSelection?
    @AppStorage("opalcast.workspace.layout") var workspaceLayout: String = "grid"

    var workspaceColumns: [GridItem] {
        workspaceDevice != nil || workspaceLayout != "grid"
            ? [GridItem(.flexible())]
            : [GridItem(.adaptive(minimum: 220), spacing: 12)]
    }

    func matchesDevice(_ values: String...) -> Bool {
        deviceSearchQuery.split(whereSeparator: \.isWhitespace).allSatisfy { term in
            values.contains { $0.localizedCaseInsensitiveContains(String(term)) }
        }
    }
    @State var manualPortText: String = String(OpalCastProtocol.defaultWifiPort)
    @State var showManualConnect: Bool = false
    @State var isQuickDialPopoverShown: Bool = false

    public init(model: AppModel) {
        self.model = model
    }

    public var body: some View {
        let _ = model.preferences.appLanguage
        ZStack(alignment: .bottom) {
            HStack(alignment: .top, spacing: 0) {
                floatingSidebarRail
                    .padding(.leading, 18)
                    .padding(.trailing, 4)
                    .padding(.top, 14)
                    .padding(.bottom, 18)

                detailWorkspace
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)

            if let toast = model.toastNotice {
                ToastPillView(
                    message: toast,
                    actionTitle: model.toastActionTitle,
                    onAction: model.toastActionURL.map { url in
                        { model.revealInFinder(url) }
                    }
                )
                .padding(.bottom, OpalSpacing.xl)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .environment(\.opalAccent, OpalFluidPalette.brandBlue)
        .tint(OpalFluidPalette.brandBlue)
        .animation(OpalMotion.animation(OpalMotion.smooth, reduceMotion: reduceMotion), value: model.toastNotice)
        .animation(OpalMotion.animation(OpalMotion.navigation, reduceMotion: reduceMotion), value: sidebarExpanded)
        .background(OpalAmbientBackdrop())
        .background(WindowChromeConfigurator(
            isImmersiveCanvas: false,
            onWindowChanged: { window in
                model.mainDisplayWindow = window
            },
            onFullscreenChanged: { isFs in
                model.handleMainWindowFullscreenChange(isFs)
            },
            onFullscreenTransitionChanged: { isTransitioning in
                model.handleMainWindowFullscreenTransition(isTransitioning)
            }
        ))
        .sheet(item: $model.pairingContext) { ctx in
            PairingSheetView(
                context: ctx,
                onRequestPairing: { model.requestPairing() },
                onReversePairing: { model.requestPairing(reverseQR: true) },
                onCancel: { model.cancelPairing() }
            )
        }
        .sheet(item: $model.remoteAppPickerContext) { ctx in
            RemoteAppPickerSheet(model: model, context: ctx) {
                model.closeRemoteAppPicker()
            }
        }
        .confirmationDialog(
            OpalL10n.format("hub.popout_open_title_fmt", model.pendingPopoutReloadPrompt?.appLabel ?? ""),
            isPresented: Binding(
                get: { model.pendingPopoutReloadPrompt != nil },
                set: { if !$0 { model.pendingPopoutReloadPrompt = nil } }
            ),
            titleVisibility: .visible
        ) {
            if let prompt = model.pendingPopoutReloadPrompt {
                Button(OpalL10n.text("hub.popout_reload_btn")) {
                    model.pendingPopoutReloadPrompt = nil
                    prompt.onReloadWindowAndApp()
                }
                Button(OpalL10n.text("hub.popout_focus_btn")) {
                    model.pendingPopoutReloadPrompt = nil
                    prompt.onFocusExisting()
                }
                Button(OpalL10n.text("common.cancel"), role: .cancel) {
                    model.pendingPopoutReloadPrompt = nil
                }
            }
        } message: {
            Text(OpalL10n.text("hub.popout_open_message"))
        }
    }

    // MARK: - Floating Liquid Glass Sidebar Rail (LightIsle Pattern)

    private var floatingSidebarRail: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "rectangle.connected.to.line.below")
                    .font(.system(size: 21, weight: .semibold))
                    .foregroundStyle(OpalFluidPalette.brandBlue)
                if sidebarExpanded {
                    Text("OpalCast")
                        .font(.system(size: 17, weight: .semibold))
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
            }
            .frame(maxWidth: .infinity, alignment: sidebarExpanded ? .leading : .center)
            .padding(.horizontal, 10)
            .padding(.vertical, 16)
            Divider().padding(.bottom, 4)
            ForEach(Array(HubSection.allCases.enumerated()), id: \.element.id) { index, section in
                railNavItem(section, shortcutDigit: index + 1)
            }

            Spacer(minLength: 16)

            Divider()
                .opacity(0.45)
                .padding(.horizontal, 6)

            Button {
                withAnimation(OpalMotion.animation(OpalMotion.navigation, reduceMotion: reduceMotion)) {
                    sidebarExpanded.toggle()
                }
            } label: {
                HStack(spacing: 9) {
                    Image(systemName: sidebarExpanded ? "sidebar.left" : "sidebar.right")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(OpalFluidPalette.secondaryText)
                        .frame(width: 24)
                    if sidebarExpanded {
                        Text(OpalL10n.text("hub.nav.collapse"))
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(OpalFluidPalette.secondaryText)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                }
                .padding(.horizontal, sidebarExpanded ? 12 : 0)
                .frame(maxWidth: .infinity)
                .frame(height: 36)
                .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .buttonStyle(OpalPressStyle())
            .help(sidebarExpanded ? OpalL10n.text("hub.nav.collapse_help") : OpalL10n.text("hub.nav.expand_help"))
            .accessibilityLabel(sidebarExpanded ? OpalL10n.text("hub.nav.collapse_help") : OpalL10n.text("hub.nav.expand_help"))
        }
        .padding(9)
        .frame(width: sidebarExpanded ? Layout.expandedRailWidth : Layout.collapsedRailWidth)
        .opalGlassSurface(.floatingBar, cornerRadius: OpalRadius.panel)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private func railNavItem(_ section: HubSection, shortcutDigit: Int) -> some View {
        let isSelected = activeSection == section
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)

        return Button {
            withAnimation(OpalMotion.animation(OpalMotion.navigation, reduceMotion: reduceMotion)) {
                if section == .devices { workspaceDevice = nil }
                activeSection = section
            }
        } label: {
            HStack(spacing: 10) {
                Image(systemName: section.icon)
                    .font(.system(size: 17, weight: isSelected ? .semibold : .medium))
                    .symbolRenderingMode(.hierarchical)
                    .frame(width: 24)
                    .foregroundStyle(isSelected ? OpalFluidPalette.brandBlue : OpalFluidPalette.secondaryText)

                if sidebarExpanded {
                    Text(section.navLabel)
                        .font(.system(size: 13, weight: isSelected ? .semibold : .medium))
                        .foregroundStyle(isSelected ? OpalFluidPalette.brandBlue : .primary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    Spacer(minLength: 0)
                }
            }
            .padding(.horizontal, sidebarExpanded ? 12 : 0)
            .frame(maxWidth: .infinity)
            .frame(height: 44)
            .background {
                if isSelected {
                    shape
                        .fill(OpalFluidPalette.brandBlue.opacity(0.16))
                        .matchedGeometryEffect(id: "hub-nav-pill", in: railSelectionNamespace)
                }
            }
            .contentShape(shape)
        }
        .buttonStyle(OpalPressStyle())
        .keyboardShortcut(KeyEquivalent(Character("\(shortcutDigit)")), modifiers: [.command])
        .help("\(section.title) (⌘\(shortcutDigit))")
        .accessibilityLabel(section.title)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    // MARK: - Detail Workspace (Fixed Header + Scrollable Content)

    private var detailWorkspace: some View {
        VStack(spacing: 0) {
            fixedPageHeader
                .padding(.horizontal, 26)
                .padding(.top, 14)
                .padding(.bottom, 12)
                .frame(maxWidth: Layout.maxContentWidth + 52, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .top)

            ScrollView {
                VStack(alignment: .leading, spacing: OpalSpacing.xl) {
                    if let status = model.statusMessage {
                        OpalNoticeBanner(tone: .loading, message: status)
                    }
                    if let error = model.bannerError {
                        OpalNoticeBanner(
                            tone: .error,
                            message: error,
                            isSelectable: true,
                            onDismiss: { model.bannerError = nil }
                        )
                    }

                    activeSectionContent
                        .id(activeSection)
                        .transition(.opacity)
                }
                .padding(.horizontal, 26)
                .padding(.top, 8)
                .padding(.bottom, 28)
                .frame(maxWidth: Layout.maxContentWidth + 52, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .top)
            }
            .clipped()
        }
    }

    private var fixedPageHeader: some View {
        HStack(alignment: .center, spacing: 14) {
            OpalIconBadge(
                systemName: activeSection.icon,
                tint: activeSection.tint,
                size: 40,
                iconSize: 18,
                cornerRadius: 12
            )

            VStack(alignment: .leading, spacing: 2.5) {
                Text(activeSection.title)
                    .font(.system(size: 26, weight: .semibold))
                    .lineLimit(1)
                Text(activeSection.subtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(OpalFluidPalette.secondaryText)
                    .lineLimit(1)
            }

            Spacer(minLength: 14)

            headerStatusCapsule

            if activeSection != .devices || workspaceDevice == nil {
                Button {
                    openFileBrowserWindow()
                } label: {
                    Label(OpalL10n.text("hub.companion.files"), systemImage: "folder.fill")
                }
                .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .regular, isPill: true))
                .help(OpalL10n.text("hub.tool.files_help"))
            }
        }
    }

    private var headerStatusCapsule: some View {
        @Bindable var prefs = model.preferences
        let online = model.isAnyChannelConnected || model.backgroundOnlineCount > 0
        let dotColor = online ? OpalFluidPalette.brandEmerald : OpalFluidPalette.brandAmber
        let statusLabel: String = {
            if model.isAuthenticated {
                return OpalL10n.format("hub.status.casting_fmt", model.activeChannelDeviceName)
            }
            if model.backgroundOnlineCount > 0 {
                return OpalL10n.format("files.device.online_count", model.backgroundOnlineCount)
            }
            if model.companionState.isConnected {
                return OpalL10n.format("hub.status.companion_fmt", model.activeChannelDeviceName)
            }
            return prefs.defaultDisplayMode == .dex ? OpalL10n.text("hub.status.dex_mode") : OpalL10n.text("hub.status.mirror_mode")
        }()

        return Button {
            showingStatusPopover.toggle()
        } label: {
            HStack(spacing: 7) {
                Circle()
                    .fill(dotColor)
                    .frame(width: 7, height: 7)
                Text(statusLabel)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(OpalFluidPalette.secondaryText)
                    .rotationEffect(.degrees(showingStatusPopover ? 180 : 0))
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 32)
            .opalFloatingGlassCapsule()
            .fixedSize(horizontal: true, vertical: false)
        }
        .buttonStyle(OpalPressStyle())
        .help(OpalL10n.text("hub.status.popover_help"))
        .popover(isPresented: $showingStatusPopover, arrowEdge: .bottom) {
            VStack(alignment: .leading, spacing: OpalSpacing.md) {
                if !model.backgroundDevices.isEmpty {
                    Text(OpalL10n.format("files.device.online_count", model.backgroundOnlineCount))
                        .font(.caption.weight(.semibold))
                    ScrollView {
                        VStack(alignment: .leading, spacing: 8) {
                            ForEach(model.backgroundDevices) { device in
                                HStack(spacing: 8) {
                                    Circle()
                                        .fill(device.state.isConnected ? Color.green : Color.orange)
                                        .frame(width: 7, height: 7)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(device.name).lineLimit(1)
                                        Text(OpalL10n.text(model.isCastingDevice(device.id) ? "files.device.casting" : (device.state.isConnected ? "files.device.online" : "files.device.offline")))
                                            .font(.caption2).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Button {
                                        model.selectFileDevice(device.id)
                                        showingStatusPopover = false
                                        openFileBrowserWindow()
                                    } label: { Image(systemName: "folder") }
                                    .buttonStyle(.borderless)
                                    .disabled(!model.canSwitchFileDevice)
                                    Button {
                                        model.disconnectBackgroundDevice(device.id)
                                    } label: { Image(systemName: "bolt.slash") }
                                    .buttonStyle(.borderless)
                                    .help(OpalL10n.text("hub.companion.disconnect_help"))
                                }
                            }
                        }
                    }
                    .frame(maxHeight: 180)
                    Button {
                        showingStatusPopover = false
                        openWindow(id: "device-notifications")
                    } label: {
                        Label(OpalL10n.text("hub.device.notifications"), systemImage: "bell")
                    }
                    .disabled(!model.preferences.notificationsSyncEnabled && !model.preferences.clipboardSyncEnabled)
                    Divider()
                }
                Text(OpalL10n.text("hub.status.default_mode_title"))
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(OpalFluidPalette.secondaryText)

                OpalSegmentedControl(
                    selection: Binding(
                        get: { prefs.defaultDisplayMode },
                        set: { newMode in
                            prefs.defaultDisplayMode = newMode
                            model.displayMode = newMode
                        }
                    ),
                    options: [
                        OpalSegmentOption(value: OpalCastDisplayMode.dex, label: OpalL10n.text("hub.mode.dex"), icon: "macwindow"),
                        OpalSegmentOption(value: OpalCastDisplayMode.mirror, label: OpalL10n.text("hub.mode.mirror"), icon: "iphone"),
                    ]
                )

                Divider()

                VStack(spacing: 4) {
                    OpalMenuActionRow(
                        title: OpalL10n.text("menu.install_apk_ellipsis"),
                        systemImage: "shippingbox"
                    ) {
                        showingStatusPopover = false
                        model.presentApkFileChooser(targetWindow: .main)
                    }

                    OpalMenuActionRow(
                        title: OpalL10n.text("hub.tool.shortcuts_help"),
                        systemImage: "sparkles.rectangle.stack"
                    ) {
                        showingStatusPopover = false
                        model.openShortcutManager()
                    }
                }
            }
            .padding(14)
            .frame(width: 280)
        }
    }

    @ViewBuilder
    private var activeSectionContent: some View {
        switch activeSection {
        case .devices:
            if let selection = workspaceDevice {
                selectedDeviceWorkspace(selection)
            } else {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .top, spacing: OpalSpacing.xl) {
                    workspaceDevices.frame(minWidth: 360, maxWidth: .infinity)
                    workspaceTools.frame(minWidth: 300, maxWidth: .infinity)
                }
                VStack(alignment: .leading, spacing: OpalSpacing.xl) {
                    workspaceDevices
                    workspaceTools
                }
            }
            }

        case .popouts:
            standaloneHistorySection
            shortcutManagerQuickCard

        case .settings:
            OpalSettingsContentView(model: model, isEmbeddedInHub: true)

        case .diagnostics:
            DiagnosticsLogView(model: model)
        }
    }

    @ViewBuilder
    private func selectedDeviceWorkspace(_ selection: WorkspaceDeviceSelection) -> some View {
        VStack(alignment: .leading, spacing: OpalSpacing.lg) {
            Button {
                workspaceDevice = nil
            } label: {
                Label(OpalL10n.text("workspace.back_devices"), systemImage: "chevron.left")
            }
            .buttonStyle(.borderless)
            .keyboardShortcut(.cancelAction)
            switch selection {
            case .adb: adbDevicesSection
            case .tether: usbTetherSection
            case .bonjour: wirelessLANSection
            }
            // The general Files window can point to another peer. This shortcut only
            // opens a window bound to the verified, connected management target.
            if let fingerprint = onlineFileTarget(for: selection) {
                Button {
                    openWindow(id: "device-files", value: fingerprint)
                } label: {
                    Label(OpalL10n.text("hub.companion.files"), systemImage: "folder")
                }
                .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .regular, isPill: true))
            }
            standaloneHistorySectionForSelection(selection)
        }
    }

    private func onlineFileTarget(for selection: WorkspaceDeviceSelection) -> String? {
        let online = model.backgroundDevices.filter { $0.state.isConnected }.map(\.id)
        let matches: [String]
        switch selection {
        case .adb(let id):
            guard let device = model.discovery.usbDevices.first(where: { $0.id == id }) else { return nil }
            matches = online.filter { model.backgroundAdbForwards[$0]?.serial == device.serial }
        case .tether(let id):
            guard let device = model.discovery.usbTetherDevices.first(where: { $0.id == id }) else { return nil }
            matches = online.filter { $0 == device.certFingerprint }
        case .bonjour(let id):
            guard let device = model.discovery.bonjourDevices.first(where: { $0.id == id }) else { return nil }
            return DeviceHubFileDestination.bonjour(
                prefix: device.fingerprintPrefix, known: model.fileDeviceChoices.map(\.id), online: Set(online)
            )
        }
        return matches.count == 1 ? matches.first : nil
    }

    private var workspaceDevices: some View {
        VStack(alignment: .leading, spacing: OpalSpacing.lg) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                TextField(OpalL10n.text("workspace.device_search"), text: $deviceSearchQuery)
                    .textFieldStyle(.plain)
                if !deviceSearchQuery.isEmpty {
                    Button { deviceSearchQuery = "" } label: { Image(systemName: "xmark.circle.fill") }
                        .buttonStyle(.borderless)
                        .accessibilityLabel(OpalL10n.text("common.cancel"))
                }
            }
            .padding(12)
            .opalGlassSurface(.card, cornerRadius: OpalRadius.tile)
            Picker(OpalL10n.text("workspace.layout"), selection: $workspaceLayout) {
                Text(OpalL10n.text("workspace.list")).tag("list")
                Text(OpalL10n.text("workspace.grid")).tag("grid")
                Text(OpalL10n.text("workspace.large")).tag("large")
            }
            .pickerStyle(.segmented)
            wirelessLANSection
            adbDevicesSection
            if model.preferences.usbTetherDiscoveryEnabled { usbTetherSection }
            if shouldShowBleNearbySection { bleNearbySection }
        }
    }

    private var workspaceTools: some View {
        VStack(alignment: .leading, spacing: OpalSpacing.lg) {
            if shouldShowCompanionCard { companionOnlineCardSection }
            if !model.popoutHistory.isEmpty || !model.popoutManager.controllers.isEmpty {
                standaloneHistorySection
            }
            manualConnectSection
        }
    }

    private var shortcutManagerQuickCard: some View {
        HStack(spacing: OpalSpacing.md) {
            OpalIconBadge(
                systemName: "sparkles.rectangle.stack.fill",
                tint: OpalFluidPalette.brandCyan,
                size: 40,
                iconSize: 18,
                cornerRadius: 12
            )
            VStack(alignment: .leading, spacing: 3) {
                Text(OpalL10n.text("hub.shortcuts.card_title"))
                    .font(.system(size: 14, weight: .semibold))
                Text(OpalL10n.text("hub.shortcuts.card_sub"))
                    .font(.system(size: 12))
                    .foregroundStyle(OpalFluidPalette.secondaryText)
            }
            Spacer(minLength: 12)
            Button(OpalL10n.text("hub.shortcuts.manage_btn")) {
                model.openShortcutManager()
            }
            .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .regular, isPill: true))
        }
        .padding(OpalSpacing.lg)
        .opalGlassSurface(.panel)
    }

    func openFileBrowserWindow() {
        openWindow(id: WindowID.fileBrowser)
        NSApp.activate(ignoringOtherApps: true)
    }
}
