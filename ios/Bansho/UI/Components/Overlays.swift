import SwiftUI

/// The coordinate space of the app's root view. Menus, cards and dialogs are
/// laid over the whole window in it, as Compose lays its popups in a window of
/// their own, so they look the same wherever they are opened from.
let rootSpace = "bansho.root"

/// Where a popup goes: given the control it belongs to and the window, both in
/// `rootSpace`, and the popup's own measured size, the popup's top left
/// corner. The same question Compose's `PopupPositionProvider` answers, so
/// Android's placements port line for line.
typealias PopupPlacement = @MainActor (_ anchor: CGRect, _ window: CGSize, _ content: CGSize) -> CGPoint

/// What floats over the whole window: popups (menus, the cards that open from
/// the tray and the selection bar, palettes), stacked in the order they were
/// opened, and at most one dialog over them all.
@MainActor
@Observable
final class Overlays {
    struct Popup: Identifiable {
        let id: UUID
        /// The control the popup belongs to, in `rootSpace`.
        var anchor: CGRect
        var place: PopupPlacement
        /// A touch outside closes it, as a focusable Compose popup does. A
        /// popup that is part of the page (the tray's strip) leaves touches be.
        var dismissOnOutside: Bool
        var content: () -> AnyView
        var onDismiss: () -> Void
    }

    struct Dialog {
        let id: UUID
        var maxWidth: CGFloat
        /// A touch outside closes it. One that says what is being done stays until that is done.
        var dismissOnOutside: Bool
        var content: () -> AnyView
        var onDismiss: () -> Void
    }

    var popups: [Popup] = []
    var dialog: Dialog?

    func show(_ popup: Popup) {
        popups.removeAll { $0.id == popup.id }
        popups.append(popup)
    }

    func update(id: UUID, anchor: CGRect) {
        guard let index = popups.firstIndex(where: { $0.id == id }), popups[index].anchor != anchor else { return }
        popups[index].anchor = anchor
    }

    /// Closes the popup and every popup opened from it after it.
    func dismiss(id: UUID) {
        guard let index = popups.firstIndex(where: { $0.id == id }) else { return }
        let closing = popups[index...].reversed()
        popups.removeSubrange(index...)
        for popup in closing { popup.onDismiss() }
    }

    func dismissTopPopup() {
        guard let top = popups.last else { return }
        dismiss(id: top.id)
    }

    func dismissDialog() {
        guard let dialog else { return }
        self.dialog = nil
        dialog.onDismiss()
    }
}

private struct DismissPopupKey: EnvironmentKey {
    static let defaultValue: @MainActor () -> Void = {}
}

extension EnvironmentValues {
    /// Closes the popup (a menu, a card) the view is in. `BanshoMenuItem` calls it after its action.
    var dismissMenu: @MainActor () -> Void {
        get { self[DismissPopupKey.self] }
        set { self[DismissPopupKey.self] = newValue }
    }
}

/// Lays the popups and the dialog in force over the window. Placed once, over
/// the root view, which names `rootSpace`.
struct OverlayHost: View {
    @Environment(Overlays.self) private var overlays

    var body: some View {
        GeometryReader { window in
            ZStack(alignment: .topLeading) {
                ForEach(Array(overlays.popups.enumerated()), id: \.element.id) { index, popup in
                    if index == overlays.popups.count - 1, popup.dismissOnOutside {
                        // A touch anywhere outside the topmost popup closes it.
                        Color.clear
                            .contentShape(Rectangle())
                            .onTapGesture { overlays.dismiss(id: popup.id) }
                            .ignoresSafeArea()
                    }
                    PlacedPopup(popup: popup, window: window.size)
                        .environment(\.dismissMenu, { overlays.dismiss(id: popup.id) })
                }
                if let dialog = overlays.dialog {
                    // An Android dialog dims the window with black at 60%, by day and by night.
                    Color.black.opacity(0.6)
                        .ignoresSafeArea()
                        .onTapGesture { if dialog.dismissOnOutside { overlays.dismissDialog() } }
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

/// A popup measured, then put where its placement says.
private struct PlacedPopup: View {
    let popup: Overlays.Popup
    let window: CGSize
    @State private var size: CGSize = .zero

    var body: some View {
        let origin = size == .zero ? CGPoint(x: -10_000, y: -10_000) : popup.place(popup.anchor, window, size)
        popup.content()
            .fixedSize()
            .onGeometryChange(for: CGSize.self, of: { $0.size }, action: { size = $0 })
            .offset(x: origin.x, y: origin.y)
    }
}

extension View {
    /// Opens a popup from this view while `isPresented` is true, placed by
    /// `place` against this view's frame.
    func banshoPopup<Content: View>(
        isPresented: Binding<Bool>,
        dismissOnOutside: Bool = true,
        place: @escaping PopupPlacement,
        @ViewBuilder content: @escaping () -> Content
    ) -> some View {
        modifier(PopupAnchor(
            isPresented: isPresented,
            dismissOnOutside: dismissOnOutside,
            place: place,
            content: { AnyView(content()) }
        ))
    }

    /// Hangs a Bansho menu from this view while `isPresented` is true, as
    /// Android's `BanshoMenu` hangs from its anchor: a white card with a
    /// hairline edge and a soft shadow, 6 below the control, lined up with one
    /// of its edges, opening upwards when there is no room below.
    func banshoMenu<Content: View>(
        isPresented: Binding<Bool>,
        edge: HorizontalEdge = .leading,
        gap: CGFloat = 6,
        minWidth: CGFloat = 112,
        @ViewBuilder content: @escaping () -> Content
    ) -> some View {
        banshoPopup(isPresented: isPresented, place: MenuPlacement.below(edge: edge, gap: gap)) {
            MenuCard(minWidth: minWidth, content: content)
        }
    }

    /// Shows a dialog over the whole window while `isPresented` is true.
    func banshoDialog<Content: View>(
        isPresented: Binding<Bool>,
        maxWidth: CGFloat = 440,
        dismissOnOutside: Bool = true,
        @ViewBuilder content: @escaping () -> Content
    ) -> some View {
        modifier(DialogAnchor(isPresented: isPresented, maxWidth: maxWidth, dismissOnOutside: dismissOnOutside, content: { AnyView(content()) }))
    }
}

enum MenuPlacement {
    /// Below the control, lined up with its leading or trailing edge, kept 8 in
    /// from the window's sides; above it when it does not fit below.
    static func below(edge: HorizontalEdge, gap: CGFloat) -> PopupPlacement {
        { anchor, window, size in
            let margin: CGFloat = 8
            var x = edge == .leading ? anchor.minX : anchor.maxX - size.width
            x = min(max(x, margin), max(margin, window.width - size.width - margin))
            var y = anchor.maxY + gap
            if y + size.height > window.height - margin, anchor.minY - gap - size.height >= margin {
                y = anchor.minY - gap - size.height
            }
            return CGPoint(x: x, y: max(margin, y))
        }
    }
}

/// The white card of a menu: 16 corners, a hairline, Material's 8 dp shadow.
struct MenuCard<Content: View>: View {
    /// Material's drop-down menu is at least 112 wide and otherwise wraps what it holds.
    var minWidth: CGFloat = 112
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content() }
            .padding(.vertical, 8)
            .frame(minWidth: minWidth, alignment: .leading)
            .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.card))
            .overlay(RoundedRectangle(cornerRadius: Corners.card).strokeBorder(Tone.line, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: Corners.card))
            .background(RoundedRectangle(cornerRadius: Corners.card).fill(Tone.surface).shadow(color: Tone.shadow, radius: 8, x: 0, y: 4))
    }
}

private struct PopupAnchor: ViewModifier {
    @Binding var isPresented: Bool
    let dismissOnOutside: Bool
    let place: PopupPlacement
    let content: () -> AnyView
    @Environment(Overlays.self) private var overlays
    @State private var frame: CGRect = .zero
    @State private var id = UUID()

    func body(content view: Content) -> some View {
        view
            .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(rootSpace)) }) { new in
                frame = new
                if isPresented { overlays.update(id: id, anchor: new) }
            }
            .onChange(of: isPresented, initial: true) { _, shown in
                if shown {
                    overlays.show(.init(
                        id: id, anchor: frame, place: place, dismissOnOutside: dismissOnOutside,
                        content: content,
                        onDismiss: { isPresented = false }
                    ))
                } else {
                    overlays.dismiss(id: id)
                }
            }
            .onDisappear { if isPresented { isPresented = false } }
    }
}

private struct DialogAnchor: ViewModifier {
    @Binding var isPresented: Bool
    let maxWidth: CGFloat
    let dismissOnOutside: Bool
    let content: () -> AnyView
    @Environment(Overlays.self) private var overlays
    @State private var id = UUID()

    func body(content view: Content) -> some View {
        view.onChange(of: isPresented, initial: true) { _, shown in
            if shown {
                overlays.dialog = .init(id: id, maxWidth: maxWidth, dismissOnOutside: dismissOnOutside, content: content, onDismiss: { isPresented = false })
            } else if overlays.dialog?.id == id {
                overlays.dialog = nil
            }
        }
        // A screen that goes takes its dialog with it: one left up would cover the next screen for good.
        .onDisappear { if overlays.dialog?.id == id { overlays.dialog = nil } }
    }
}
