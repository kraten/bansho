import SwiftUI

/// The coordinate space of the app's root view. Menus and dialogs are laid
/// over the whole window in it, as Compose lays its popups in a window of
/// their own, so they look the same wherever they are opened from.
let rootSpace = "bansho.root"

/// What floats over the whole window: at most one menu and one dialog at a
/// time. Put in the environment by `OverlayHost`'s owner, the app's root.
@MainActor
@Observable
final class Overlays {
    struct MenuPresentation {
        let id: UUID
        /// The control the menu hangs from, in `rootSpace`.
        var anchor: CGRect
        /// Which edge of the control the menu lines up with.
        var edge: HorizontalEdge
        /// How far below the control the card starts (Android's `DpOffset(0, 6)`).
        var gap: CGFloat
        var minWidth: CGFloat
        var content: () -> AnyView
        var onDismiss: () -> Void
    }

    struct DialogPresentation {
        let id: UUID
        var maxWidth: CGFloat
        var content: () -> AnyView
        var onDismiss: () -> Void
    }

    var menu: MenuPresentation?
    var dialog: DialogPresentation?

    func dismissMenu() {
        guard let menu else { return }
        self.menu = nil
        menu.onDismiss()
    }

    func dismissDialog() {
        guard let dialog else { return }
        self.dialog = nil
        dialog.onDismiss()
    }
}

private struct DismissMenuKey: EnvironmentKey {
    static let defaultValue: @MainActor () -> Void = {}
}

extension EnvironmentValues {
    /// Closes the menu the view is in. `BanshoMenuItem` calls it after its action.
    var dismissMenu: @MainActor () -> Void {
        get { self[DismissMenuKey.self] }
        set { self[DismissMenuKey.self] = newValue }
    }
}

/// Lays the menu and the dialog in force over the window. Placed once, over
/// the root view, which names `rootSpace`.
struct OverlayHost: View {
    @Environment(Overlays.self) private var overlays

    var body: some View {
        GeometryReader { window in
            ZStack(alignment: .topLeading) {
                if let menu = overlays.menu {
                    // A touch anywhere outside the card closes it, as a Compose popup does.
                    Color.clear
                        .contentShape(Rectangle())
                        .onTapGesture { overlays.dismissMenu() }
                        .ignoresSafeArea()
                    MenuCard(menu: menu, window: window.frame(in: .named(rootSpace)))
                        .environment(\.dismissMenu, { overlays.dismissMenu() })
                        .id(menu.id)
                }
                if let dialog = overlays.dialog {
                    Tone.scrim
                        .ignoresSafeArea()
                        .onTapGesture { overlays.dismissDialog() }
                    dialog.content()
                        .frame(maxWidth: dialog.maxWidth)
                        .padding(24)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .id(dialog.id)
                }
            }
        }
    }
}

/// The white card of a menu, placed under its control and kept inside the window.
private struct MenuCard: View {
    let menu: Overlays.MenuPresentation
    let window: CGRect
    @State private var size: CGSize = .zero

    var body: some View {
        let margin: CGFloat = 8
        var x = menu.edge == .leading ? menu.anchor.minX : menu.anchor.maxX - size.width
        x = min(max(x, window.minX + margin), window.maxX - size.width - margin)
        var y = menu.anchor.maxY + menu.gap
        if y + size.height > window.maxY - margin, menu.anchor.minY - menu.gap - size.height > window.minY + margin {
            // No room below: open upwards from the control instead.
            y = menu.anchor.minY - menu.gap - size.height
        }
        return ScrollView(.vertical) {
            VStack(alignment: .leading, spacing: 0) { menu.content() }
                .padding(.vertical, 8)
                .frame(minWidth: menu.minWidth, alignment: .leading)
                .fixedSize(horizontal: true, vertical: false)
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(maxHeight: max(120, window.height - 2 * margin))
        .fixedSize(horizontal: true, vertical: true)
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.card))
        .overlay(RoundedRectangle(cornerRadius: Corners.card).strokeBorder(Tone.line, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: Corners.card))
        // Material's menu shadow at 8 dp elevation: deeper than a bar's.
        .shadow(color: Tone.shadow, radius: 8, x: 0, y: 4)
        .onGeometryChange(for: CGSize.self, of: { $0.size }, action: { size = $0 })
        .offset(x: x, y: y)
        .opacity(size == .zero ? 0.001 : 1)
    }
}

extension View {
    /// Hangs a Bansho menu from this view while `isPresented` is true, as
    /// Android's `BanshoMenu` hangs from its anchor.
    func banshoMenu<Content: View>(
        isPresented: Binding<Bool>,
        edge: HorizontalEdge = .leading,
        gap: CGFloat = 6,
        minWidth: CGFloat = 200,
        @ViewBuilder content: @escaping () -> Content
    ) -> some View {
        modifier(MenuAnchor(isPresented: isPresented, edge: edge, gap: gap, minWidth: minWidth, content: { AnyView(content()) }))
    }

    /// Shows a dialog over the whole window while `isPresented` is true.
    func banshoDialog<Content: View>(
        isPresented: Binding<Bool>,
        maxWidth: CGFloat = 440,
        @ViewBuilder content: @escaping () -> Content
    ) -> some View {
        modifier(DialogAnchor(isPresented: isPresented, maxWidth: maxWidth, content: { AnyView(content()) }))
    }
}

private struct MenuAnchor: ViewModifier {
    @Binding var isPresented: Bool
    let edge: HorizontalEdge
    let gap: CGFloat
    let minWidth: CGFloat
    let content: () -> AnyView
    @Environment(Overlays.self) private var overlays
    @State private var frame: CGRect = .zero
    @State private var id = UUID()

    func body(content view: Content) -> some View {
        view
            .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(rootSpace)) }) { frame = $0 }
            .onChange(of: isPresented, initial: true) { _, shown in
                if shown {
                    id = UUID()
                    let mine = id
                    overlays.menu = .init(
                        id: mine, anchor: frame, edge: edge, gap: gap, minWidth: minWidth,
                        content: content,
                        onDismiss: { isPresented = false }
                    )
                } else if overlays.menu?.id == id {
                    overlays.menu = nil
                }
            }
    }
}

private struct DialogAnchor: ViewModifier {
    @Binding var isPresented: Bool
    let maxWidth: CGFloat
    let content: () -> AnyView
    @Environment(Overlays.self) private var overlays
    @State private var id = UUID()

    func body(content view: Content) -> some View {
        view.onChange(of: isPresented, initial: true) { _, shown in
            if shown {
                id = UUID()
                overlays.dialog = .init(id: id, maxWidth: maxWidth, content: content, onDismiss: { isPresented = false })
            } else if overlays.dialog?.id == id {
                overlays.dialog = nil
            }
        }
    }
}
