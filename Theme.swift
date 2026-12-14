import SwiftUI
import AppKit

extension Color {
    init(hex: UInt32, opacity: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: opacity)
    }
}

struct TaperLatchPalette {
    let isDark: Bool
    let skyTop: Color
    let skyMid: Color
    let canvas: Color
    let surface: Color
    let surfaceMuted: Color
    let ink: Color
    let text: Color
    let secondary: Color
    let tertiary: Color
    let hairline: Color
    let blue: Color
    let tick: Color
    let blueWash: Color
    let blueSoft: Color
    let shadow: Color
    let mint: Color
    let amber: Color
    let danger: Color
    let dangerWash: Color
    let night: Color

    static let light = TaperLatchPalette(
        isDark: false,
        skyTop: Color(hex: 0x9EC6F8),
        skyMid: Color(hex: 0xD3E4F8),
        canvas: Color(hex: 0xF1F2F5),
        surface: Color(hex: 0xFFFFFF),
        surfaceMuted: Color(hex: 0xF6F7FA),
        ink: Color(hex: 0x0A0B0F),
        text: Color(hex: 0x24262C),
        secondary: Color(hex: 0x70747E),
        tertiary: Color(hex: 0xA9ADB6),
        hairline: Color(hex: 0xDFE1E6),
        blue: Color(hex: 0x0A7AFF),
        tick: Color(hex: 0x1C8FE6),
        blueWash: Color(hex: 0xE4EFFD),
        blueSoft: Color(hex: 0xBBD6F7),
        shadow: Color(hex: 0x1F3A5F),
        mint: Color(hex: 0x22B573),
        amber: Color(hex: 0xE89A1C),
        danger: Color(hex: 0xD92D20),
        dangerWash: Color(hex: 0xFEECEB),
        night: Color(hex: 0x111318)
    )

    static let dark = TaperLatchPalette(
        isDark: true,
        skyTop: Color(hex: 0x14325C),
        skyMid: Color(hex: 0x0F1F38),
        canvas: Color(hex: 0x0B0C10),
        surface: Color(hex: 0x1A1C22),
        surfaceMuted: Color(hex: 0x14161B),
        ink: Color(hex: 0xF5F6F8),
        text: Color(hex: 0xDCDEE3),
        secondary: Color(hex: 0x9498A2),
        tertiary: Color(hex: 0x5F636D),
        hairline: Color(hex: 0x2A2D35),
        blue: Color(hex: 0x2E8FFF),
        tick: Color(hex: 0x4AA8F0),
        blueWash: Color(hex: 0x15263F),
        blueSoft: Color(hex: 0x24456F),
        shadow: Color(hex: 0x000000),
        mint: Color(hex: 0x35C987),
        amber: Color(hex: 0xF0AD3D),
        danger: Color(hex: 0xF04438),
        dangerWash: Color(hex: 0x331616),
        night: Color(hex: 0x07080B)
    )

    static func current(_ scheme: ColorScheme) -> TaperLatchPalette {
        scheme == .dark ? .dark : .light
    }
}

enum TaperMetrics {
    static let margin: CGFloat = 20
    static let cardRadius: CGFloat = 18
    static let tileRadius: CGFloat = 10
}

enum TaperType {
    static let screenTitle: Font = .system(size: 26, weight: .bold)
    static let section: Font = .system(size: 16, weight: .bold)
    static let rowTitle: Font = .system(size: 14.5, weight: .medium)
    static let rowMeta: Font = .system(size: 11.5, weight: .regular, design: .monospaced)
    static let body: Font = .system(size: 13.5, weight: .regular)
    static let pill: Font = .system(size: 15, weight: .semibold)
    static let ctaPill: Font = .system(size: 17, weight: .semibold)
    static let caption: Font = .system(size: 12, weight: .medium)
}

/// Clear morning sky gradient dissolving seamlessly into cool paper grey.
struct SkyWashBackground: View {
    let palette: TaperLatchPalette

    var body: some View {
        ZStack(alignment: .top) {
            palette.canvas
            LinearGradient(
                stops: [
                    .init(color: palette.skyTop, location: 0.0),
                    .init(color: palette.skyMid, location: 0.22),
                    .init(color: palette.canvas, location: 0.56)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .frame(height: 460)
        }
        .ignoresSafeArea()
    }
}

/// Lifted white card with soft navy-tinted shadow (no nested cards).
struct LiftedCard<Content: View>: View {
    let palette: TaperLatchPalette
    var radius: CGFloat = TaperMetrics.cardRadius
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
            .background(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .fill(palette.surface)
            )
            .overlay(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(palette.hairline.opacity(palette.isDark ? 0.9 : 0.45), lineWidth: 1)
            )
            .shadow(
                color: palette.shadow.opacity(palette.isDark ? 0.35 : 0.08),
                radius: 14,
                x: 0,
                y: 5
            )
    }
}

/// Circular white icon action button matching Taper Latch top chrome.
struct CircleIconButton: View {
    let systemImage: String
    let palette: TaperLatchPalette
    var tint: Color? = nil
    var active: Bool = false
    var disabled: Bool = false
    let action: () -> Void
    @State private var hovered = false

    var body: some View {
        Button(action: action) {
            ZStack {
                Circle()
                    .fill(active ? palette.blue : palette.surface)
                    .frame(width: 36, height: 36)
                    .shadow(
                        color: (active ? palette.blue : palette.shadow).opacity(palette.isDark ? 0.35 : (hovered ? 0.18 : 0.10)),
                        radius: 8,
                        x: 0,
                        y: 3
                    )
                Image(systemName: systemImage)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(active ? Color.white : (tint ?? palette.ink))
            }
            .scaleEffect(hovered && !disabled ? 1.04 : 1.0)
            .animation(.easeOut(duration: 0.12), value: hovered)
        }
        .buttonStyle(.plain)
        .disabled(disabled)
        .opacity(disabled ? 0.45 : 1.0)
        .onHover { hovered = $0 }
    }
}

/// Service tile fallback with subtle blue gradient and SF Symbol.
struct GradientAppTile: View {
    let systemImage: String
    let palette: TaperLatchPalette
    var size: CGFloat = 38
    var warm: Bool = false

    var body: some View {
        let colors = warm
            ? [palette.amber, palette.amber.opacity(0.75)]
            : [palette.blue, palette.tick]
        return ZStack {
            RoundedRectangle(cornerRadius: size * 0.24, style: .continuous)
                .fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                .frame(width: size, height: size)
            Image(systemName: systemImage)
                .font(.system(size: size * 0.44, weight: .semibold))
                .foregroundStyle(.white)
        }
    }
}
