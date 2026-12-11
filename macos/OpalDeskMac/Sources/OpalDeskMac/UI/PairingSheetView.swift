import OpalDeskCore
import SwiftUI
import CoreImage

/// Secure TOFU certificate verification and interactive host-consent pairing dialog.
public struct PairingSheetView: View {
    public let context: PairingPromptContext
    public let onRequestPairing: () -> Void
    public let onReversePairing: () -> Void
    public let onCancel: () -> Void

    public init(
        context: PairingPromptContext,
        onRequestPairing: @escaping () -> Void,
        onReversePairing: @escaping () -> Void = {},
        onCancel: @escaping () -> Void
    ) {
        self.context = context
        self.onRequestPairing = onRequestPairing
        self.onReversePairing = onReversePairing
        self.onCancel = onCancel
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: OpalSpacing.lg) {
            OpalSheetHeader(
                icon: "lock.shield.fill",
                iconTint: .accentColor,
                title: OpalL10n.text("pairing.title"),
                subtitle: "\(context.displayName)\(context.model.isEmpty ? "" : " · \(context.model)")"
            )

            VStack(alignment: .leading, spacing: OpalSpacing.sm) {
                Label(OpalL10n.text("pairing.verify_label"), systemImage: "checkmark.seal")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)

                HStack {
                    Text(context.shortFingerprint)
                        .font(.system(size: 16, weight: .semibold, design: .monospaced))
                        .textSelection(.enabled)
                    Spacer()
                    StatusBadgeView(text: "SHA-256", color: .accentColor)
                }
                .padding(.horizontal, OpalSpacing.md)
                .padding(.vertical, 11)
                .opalGlassSurface(.card, cornerRadius: OpalRadius.card)

                Text(OpalL10n.text("pairing.instructions"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if context.isSubmitting, let secret = context.reverseSecret {
                VStack(spacing: OpalSpacing.sm) {
                    if let image = qrImage(secret: secret) {
                        Image(decorative: image, scale: 1)
                            .interpolation(.none)
                            .resizable()
                            .scaledToFit()
                            .frame(width: 192, height: 192)
                            .padding(18)
                            .background(.white, in: RoundedRectangle(cornerRadius: 12))
                    }
                    Text(OpalL10n.text("pairing.reverse_hint"))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
            } else if context.isSubmitting {
                OpalNoticeBanner(
                    tone: .loading,
                    title: OpalL10n.text("pairing.submitting_title"),
                    message: OpalL10n.text("pairing.submitting_msg")
                )
            }

            if let errorMessage = context.errorMessage {
                OpalNoticeBanner(tone: .error, message: errorMessage)
            }

            if !context.isSubmitting {
                Button(OpalL10n.text("pairing.reverse_action"), action: onReversePairing)
                    .buttonStyle(OpalLiquidButtonStyle(variant: .prominent, size: .regular, isPill: true))
                    .frame(maxWidth: .infinity)
            }
            HStack {
                Button(context.isSubmitting ? OpalL10n.text("pairing.cancel_request") : OpalL10n.text("common.cancel"), role: .cancel, action: onCancel)
                    .buttonStyle(OpalLiquidButtonStyle(variant: .secondary, size: .regular, isPill: true))
                    .keyboardShortcut(.cancelAction)

                Spacer()

                Button(primaryActionTitle, action: onRequestPairing)
                    .buttonStyle(OpalLiquidButtonStyle(variant: .prominent, size: .regular, isPill: true))
                    .disabled(context.isSubmitting)
                    .keyboardShortcut(.defaultAction)
            }
        }
        .padding(OpalSpacing.xxl)
        .opalModalSheetChrome(width: 480)
    }

    private func qrImage(secret: String) -> CGImage? {
        guard let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        filter.setValue(Data(("opalcast://approve/" + secret).utf8), forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")
        guard let output = filter.outputImage else { return nil }
        let scaled = output.transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        return CIContext().createCGImage(scaled, from: scaled.extent)
    }

    private var primaryActionTitle: String {
        if context.isSubmitting { return OpalL10n.text("pairing.waiting") }
        return context.errorMessage == nil ? OpalL10n.text("pairing.trust_and_pair") : OpalL10n.text("pairing.resend")
    }
}
