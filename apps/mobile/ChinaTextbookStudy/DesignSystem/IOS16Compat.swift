import SwiftUI

/// iOS 16 compatible replacement for SwiftUI.ContentUnavailableView (iOS 17+).
struct CompatContentUnavailableView: View {
    let title: String
    let systemImage: String
    let description: Text?

    init(_ title: String, systemImage: String, description: Text? = nil) {
        self.title = title
        self.systemImage = systemImage
        self.description = description
    }

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: systemImage)
                .font(.system(size: 44))
                .foregroundStyle(DuoColors.inkSofter)
            Text(title)
                .duoFont(.heading)
                .foregroundStyle(DuoColors.ink)
            description?
                .duoFont(.body)
                .foregroundStyle(DuoColors.inkMuted)
                .multilineTextAlignment(.center)
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// `.presentationBackground` is iOS 16.4+; on iOS 16.0-16.3 keep the system sheet background.
extension View {
    func compatClearPresentationBackground() -> some View {
        if #available(iOS 16.4, *) {
            return AnyView(self.compatClearPresentationBackground())
        }
        return AnyView(self)
    }

    /// `.compatScrollBounceBasedOnSize()` is iOS 16.4+.
    func compatScrollBounceBasedOnSize() -> some View {
        if #available(iOS 16.4, *) {
            return AnyView(self.compatScrollBounceBasedOnSize())
        }
        return AnyView(self)
    }

    /// `.symbolEffect(.pulse)` is iOS 17+; use a plain scale pulse on iOS 16.
    func compatPulseEffect(active: Bool) -> some View {
        guard active else { return AnyView(self) }
        return AnyView(self.modifier(CompatPulseModifier()))
    }
}

private struct CompatPulseModifier: ViewModifier {
    @State private var pulsing = false
    func body(content: Content) -> some View {
        content
            .scaleEffect(pulsing ? 1.18 : 1.0)
            .animation(.easeInOut(duration: 0.7).repeatForever(autoreverses: true), value: pulsing)
            .onAppear { pulsing = true }
    }
}
