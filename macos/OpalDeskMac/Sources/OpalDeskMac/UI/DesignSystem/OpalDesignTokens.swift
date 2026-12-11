import AppKit
import OpalDeskCore
import SwiftUI

// MARK: - Fluid Palette (LightIsle / iOS 26-Inspired Cool Alabaster & Deep Twilight Slate)

/// Single-source adaptive color palette bridging LightIsle's crisp luminous content cards
/// with Apple Liquid Glass floating navigation and chrome.
enum OpalFluidPalette {
    private static func adaptive(
        light: (Double, Double, Double),
        dark: (Double, Double, Double)
    ) -> Color {
        Color(nsColor: NSColor(name: nil) { appearance in
            let isDark = appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
            let c = isDark ? dark : light
            return NSColor(
                srgbRed: c.0 / 255.0,
                green: c.1 / 255.0,
                blue: c.2 / 255.0,
                alpha: 1.0
            )
        })
    }

    static let canvasTop = adaptive(light: (239, 243, 251), dark: (15, 19, 28))
    static let canvasBottom = adaptive(light: (231, 237, 248), dark: (21, 26, 38))

    static let cardTop = adaptive(light: (255, 255, 255), dark: (34, 42, 56))
    static let cardBottom = adaptive(light: (247, 250, 255), dark: (26, 33, 45))
    static let cardHover = adaptive(light: (233, 239, 250), dark: (46, 58, 78))

    static let cardItemTop = adaptive(light: (250, 252, 255), dark: (38, 47, 62))
    static let cardItemBottom = adaptive(light: (242, 246, 253), dark: (30, 38, 51))

    static let rim = adaptive(light: (204, 215, 234), dark: (72, 86, 110))
    static let divider = adaptive(light: (214, 222, 236), dark: (58, 70, 90))

    static let brandBlue = adaptive(light: (69, 107, 180), dark: (145, 172, 237))
    static let brandCyan = adaptive(light: (8, 128, 168), dark: (90, 204, 238))
    static let brandViolet = adaptive(light: (124, 66, 206), dark: (190, 152, 248))
    static let brandIndigo = adaptive(light: (87, 80, 200), dark: (162, 158, 255))
    static let brandEmerald = adaptive(light: (33, 135, 97), dark: (97, 189, 152))
    static let brandAmber = adaptive(light: (212, 118, 12), dark: (246, 194, 96))
    static let brandRed = adaptive(light: (220, 48, 52), dark: (255, 108, 114))

    /// Saturated iOS phone-banner green & red for circular call controls.
    static let iosCallGreen = Color(red: 52.0 / 255.0, green: 199.0 / 255.0, blue: 89.0 / 255.0)
    static let iosCallRed = Color(red: 255.0 / 255.0, green: 59.0 / 255.0, blue: 48.0 / 255.0)

    static let secondaryText = adaptive(light: (70, 83, 101), dark: (184, 194, 209))
    static let tertiaryText = adaptive(light: (100, 113, 132), dark: (160, 172, 190))

    static let onAccent = Color.white

    static let cardShadowOpacity: Double = 0.06
    static let cardShadowRadius: CGFloat = 14
    static let cardShadowY: CGFloat = 4
}

// MARK: - Section Accent Environment Key

private struct OpalSectionAccentKey: EnvironmentKey {
    static let defaultValue: Color = OpalFluidPalette.brandBlue
}

extension EnvironmentValues {
    var opalAccent: Color {
        get { self[OpalSectionAccentKey.self] }
        set { self[OpalSectionAccentKey.self] = newValue }
    }
}

// MARK: - Spatial & Geometric Tokens (Single Source of Truth)

/// Continuous squircle corner radius scale shared across all macOS OpalDesk windows, cards, and controls.
enum OpalRadius {
    /// Immersive overlay dialogs & floating call HUD banner.
    static let stageOverlay: CGFloat = 30
    /// Primary elevated content panels & floating sidebar rail.
    static let panel: CGFloat = 26
    /// Floating standalone popout window outer corner radius.
    static let popoutWindow: CGFloat = 26
    /// Nested luminous cards, sheet hero blocks, grouped settings containers.
    static let card: CGFloat = 22
    /// Interactive tiles, history cards, file grid tiles, inline callout banners.
    static let tile: CGFloat = 18
    /// Controls, buttons, search inputs, text editors, sidebar selection pills.
    static let control: CGFloat = 14
    /// Compact thumbnails, artwork icons, small inner indicators.
    static let thumbnail: CGFloat = 10
}

/// Consistent spacing rhythm derived from a 4pt layout grid.
enum OpalSpacing {
    static let xxs: CGFloat = 4
    static let xs: CGFloat = 6
    static let sm: CGFloat = 8
    static let md: CGFloat = 12
    static let lg: CGFloat = 16
    static let xl: CGFloat = 20
    static let xxl: CGFloat = 24
}

/// Standard hit-target and icon dimensions respecting Apple HIG minimum targets.
enum OpalControlSize {
    static let iconButtonCompact: CGFloat = 28
    static let iconButtonRegular: CGFloat = 32
    static let badgeIconSmall: CGFloat = 32
    static let badgeIconMedium: CGFloat = 38
    static let badgeIconHero: CGFloat = 46
    static let appIconLarge: CGFloat = 56
}

/// Fluid spring motion curves aligned with LightIsle; helpers collapse cleanly under Reduce Motion.
enum OpalMotion {
    static let quick: Animation = .easeOut(duration: 0.16)
    static let hover: Animation = .easeOut(duration: 0.15)
    static let smooth: Animation = .spring(response: 0.30, dampingFraction: 0.86)
    static let fluid: Animation = .spring(response: 0.28, dampingFraction: 0.86)
    static let navigation: Animation = .spring(response: 0.36, dampingFraction: 0.88)

    static func animation(_ preferred: Animation, reduceMotion: Bool) -> Animation? {
        reduceMotion ? nil : preferred
    }
}

/// Semantic color and deterministic identity palette tokens (Light/Dark + High Contrast adaptive).
enum OpalPalette {
    static let appMonogramColors: [Color] = [
        OpalFluidPalette.brandBlue,
        OpalFluidPalette.brandCyan,
        OpalFluidPalette.brandIndigo,
        OpalFluidPalette.brandAmber,
        OpalFluidPalette.brandViolet,
        OpalFluidPalette.brandEmerald,
        .pink,
        .teal,
    ]

    static func monogramColor(for key: String) -> Color {
        let stableHash = key.unicodeScalars.reduce(UInt64(5381)) { acc, scalar in
            ((acc << 5) &+ acc) &+ UInt64(scalar.value)
        }
        return appMonogramColors[Int(stableHash % UInt64(appMonogramColors.count))]
    }
}

extension ActiveTransportKind {
    var badgeColor: Color {
        switch self {
        case .wiredUSB: return OpalFluidPalette.brandBlue
        case .wirelessADB: return OpalFluidPalette.brandAmber
        case .wirelessWiFi: return OpalFluidPalette.brandEmerald
        }
    }
}

/// Minimal dark canvas chrome color matching the projected Android display stage.
enum CanvasTheme {
    /// Deep slate-obsidian canvas `#0B0E14` matching dark projected display chrome.
    static let canvasBackground = Color(red: 0.043, green: 0.055, blue: 0.078)
    static let canvasNSColor = NSColor(calibratedRed: 0.043, green: 0.055, blue: 0.078, alpha: 1.0)
}

/// Unified native macOS `NSOpenPanel` helper for selecting an `adb` binary without duplicating dialog setup.
@MainActor
enum OpalFilePanels {
    static func pickAdbExecutable() -> URL? {
        let panel = NSOpenPanel()
        panel.title = OpalL10n.text("app.adb.panel_title")
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        panel.showsHiddenFiles = true
        return panel.runModal() == .OK ? panel.url : nil
    }
}
