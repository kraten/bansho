import BanshoModel
import SwiftUI

// Every page of the notebook at once, on a sheet over the editor, and the
// dialog that changes a page's paper: Android's ui/editor/PagesPanel.kt.

/// A picture of a page for the pages sheet, or nil while there is none: the
/// page's paper shows until one is given.
typealias PageThumbnail = @MainActor (PageInfo) -> AnyView?

extension View {
    /// Lays the sheet of page thumbnails over the editor while `isPresented`
    /// is true. Tapping a page goes to it; each page has a menu for adding,
    /// copying, moving, re-papering and deleting, and a page can be dragged
    /// onto another's place.
    func pagesOverview(
        isPresented: Binding<Bool>,
        editor: EditorModel,
        thumbnail: @escaping PageThumbnail = { _ in nil }
    ) -> some View {
        overlay {
            if isPresented.wrappedValue {
                PagesOverview(editor: editor, thumbnail: thumbnail) { isPresented.wrappedValue = false }
            }
        }
    }

    /// Asks for the paper of the page in view while `isPresented` is true.
    func pagePaperDialog(isPresented: Binding<Bool>, editor: EditorModel) -> some View {
        banshoDialog(isPresented: isPresented, maxWidth: 480) {
            if let page = editor.pages[safe: editor.currentPage] {
                PagePaperDialog(current: page.paper) { paper in
                    isPresented.wrappedValue = false
                    editor.setPaper(editor.currentPage, paper)
                } onDismiss: {
                    isPresented.wrappedValue = false
                }
            }
        }
    }
}

/// The sheet: up to 760 wide, 88 parts in 100 of the window's height less a
/// margin, its head (the title, a page at the end, the way out) over a
/// hairline, then the pages in a grid of columns at least 132 wide. A dialog
/// window's veil, black at 60 per cent as Android's, lies behind it.
private struct PagesOverview: View {
    @Bindable var editor: EditorModel
    let thumbnail: PageThumbnail
    let onClose: () -> Void
    /// The page whose paper is being changed.
    @State private var paperFor: PageInfo?

    var body: some View {
        GeometryReader { window in
            let height = (window.size.height - 56) * 0.88
            ZStack {
                Color.black.opacity(0.6)
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onClose)
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        Text(S.pagesTitle)
                            .font(BanshoType.title)
                            .foregroundStyle(Tone.ink)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        if !editor.locked {
                            IconAction(.plus, label: S.pagesAddLast) { editor.addPage(after: editor.pages.count - 1) }
                                .frame(width: 48, height: 48)
                        }
                        IconAction(.close, label: S.pagesClose, action: onClose)
                            .frame(width: 48, height: 48)
                    }
                    .padding(.leading, 24)
                    .padding(.trailing, 8)
                    .padding(.top, 10)
                    .padding(.bottom, 6)
                    Rectangle().fill(Tone.line).frame(height: 1)
                    grid
                }
                .frame(maxWidth: 760)
                .frame(height: height)
                .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.sheet))
                .clipShape(RoundedRectangle(cornerRadius: Corners.sheet))
                .padding(.horizontal, 20)
                .contentShape(Rectangle())
                .onTapGesture {}
            }
            .frame(width: window.size.width, height: window.size.height)
        }
        .ignoresSafeArea()
        .onAppear { if Snapshot.scene("editor-paper-dialog") { paperFor = editor.pages[safe: 1] } }
        .banshoDialog(isPresented: Binding(get: { paperFor != nil }, set: { if !$0 { paperFor = nil } }), maxWidth: 480) {
            if let page = paperFor {
                PagePaperDialog(current: page.paper) { paper in
                    paperFor = nil
                    editor.setPaper(page.number - 1, paper)
                } onDismiss: {
                    paperFor = nil
                }
            }
        }
    }

    private var grid: some View {
        ScrollViewReader { scroller in
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 132), spacing: 8)], spacing: 8) {
                    ForEach(Array(editor.pages.enumerated()), id: \.element.id) { index, page in
                        PageThumb(
                            page: page,
                            current: index == editor.currentPage,
                            picture: thumbnail(page),
                            onOpen: {
                                editor.goToPage(index)
                                onClose()
                            },
                            menu: editor.locked ? nil : AnyView(menu(for: page, at: index))
                        )
                        .id(page.id)
                        .draggable(page.id) {
                            PageThumb(page: page, current: false, picture: thumbnail(page), onOpen: {}, menu: nil)
                                .frame(width: 120)
                        }
                        .dropDestination(for: String.self) { ids, _ in
                            guard !editor.locked, let id = ids.first, let from = editor.pages.firstIndex(where: { $0.id == id }), from != index else { return false }
                            editor.movePage(from: from, to: index)
                            return true
                        }
                    }
                }
                .padding(.leading, 24)
                .padding(.trailing, 12)
                .padding(.top, 20)
                .padding(.bottom, 28)
            }
            .onAppear {
                // Opens with the page in view near the top, as Android's list starts three before it.
                if let first = editor.pages[safe: max(editor.currentPage - 3, 0)] { scroller.scrollTo(first.id, anchor: .top) }
            }
        }
    }

    @ViewBuilder private func menu(for page: PageInfo, at index: Int) -> some View {
        BanshoMenuItem(S.pageAddAfter, icon: .addPage) { editor.addPage(after: index) }
        BanshoMenuItem(S.pageDuplicate, icon: .copy) { editor.duplicatePage(index) }
        BanshoMenuItem(S.pageMoveUp, icon: .arrowUp, enabled: index > 0) { editor.movePage(from: index, to: index - 1) }
        BanshoMenuItem(S.pageMoveDown, icon: .arrowDown, enabled: index < editor.pages.count - 1) { editor.movePage(from: index, to: index + 1) }
        BanshoMenuItem(S.menuPaper, icon: .paper) { paperFor = page }
        BanshoMenuItem(S.pageDelete, icon: .trash, danger: true, enabled: editor.pages.count > 1) { editor.deletePage(index) }
    }
}

/// One page on the sheet: its picture, in its paper's colour and the page's
/// own proportions, ringed in blue when it is the page in view, and under it
/// its number and the way to its menu.
private struct PageThumb: View {
    let page: PageInfo
    let current: Bool
    let picture: AnyView?
    let onOpen: () -> Void
    let menu: AnyView?
    @State private var menuOpen = false

    var body: some View {
        let ratio = min(max(CGFloat(page.size.width / page.size.height), 0.4), 2.5)
        VStack(alignment: .leading, spacing: 0) {
            ZStack {
                if let picture {
                    picture
                } else {
                    // The paper itself, until there is a picture of the page.
                    Canvas { context, size in
                        let scale = size.width / CGFloat(page.size.width)
                        context.withCGContext { cg in
                            cg.scaleBy(x: scale, y: scale)
                            PagePainter.drawBackground(cg, size: page.size, paper: page.paper, scale: scale, pixel: 0.5)
                        }
                    }
                }
            }
            .aspectRatio(ratio, contentMode: .fit)
            .frame(maxWidth: .infinity)
            .background(Color(argb: page.paper.tone.argb), in: RoundedRectangle(cornerRadius: Corners.small))
            .clipShape(RoundedRectangle(cornerRadius: Corners.small))
            // The page in view wears the accent; the others a hairline, so a white page shows on the white sheet.
            .overlay(
                RoundedRectangle(cornerRadius: Corners.small)
                    .strokeBorder(current ? Tone.accent : Tone.line, lineWidth: current ? 2 : 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: Corners.small))
            .onTapGesture(perform: onOpen)
            .accessibilityElement()
            .accessibilityLabel(current ? S.pageCurrent(page.number) : S.editorPageNumber(page.number))
            .accessibilityAddTraits(current ? [.isButton, .isSelected] : .isButton)
            .padding(.trailing, 12)
            HStack(spacing: 0) {
                Text("\(page.number)")
                    .font(.system(size: 13, weight: current ? .bold : .regular))
                    .foregroundStyle(current ? Tone.accent : Tone.quiet)
                    .padding(.leading, 2)
                    .frame(maxWidth: .infinity, alignment: .leading)
                // A locked notebook's pages can be looked at and opened, but not changed.
                if let menu {
                    IconAction(.more, label: S.pageOptions(page.number), tint: Tone.quiet) { menuOpen = true }
                        .frame(width: 48)
                        .banshoMenu(isPresented: $menuOpen) { menu }
                }
            }
            .frame(height: 40)
        }
        .onAppear { if Snapshot.scene == "editor-page-menu" && page.number == 2 && menu != nil { menuOpen = true } }
    }
}

/// Lets the paper of one page be changed after the fact: the rulings, each a
/// small sheet with its name, then the paper's colour.
struct PagePaperDialog: View {
    let current: Paper
    let onApply: (Paper) -> Void
    let onDismiss: () -> Void
    @State private var template: PaperTemplate? = Snapshot.scene("editor-paper-dialog") ? .dots : nil
    @State private var tone: PaperTone? = Snapshot.scene("editor-paper-dialog") ? .mist : nil

    var body: some View {
        let template = template ?? current.template
        let tone = tone ?? current.tone
        BanshoDialog(title: S.pagePaperTitle) {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 12) {
                    ForEach(PaperTemplate.allCases, id: \.self) { option in
                        PaperChoice(template: option, tone: tone, selected: option == template) { self.template = option }
                    }
                }
                VStack(alignment: .leading, spacing: 4) {
                    SectionLabel(S.dialogPaperTone)
                    HStack(spacing: 0) {
                        ForEach(PaperTone.allCases, id: \.self) { option in
                            Swatch(color: Color(argb: option.argb), selected: option == tone, label: option.label) { self.tone = option }
                        }
                    }
                }
            }
        } actions: {
            TextAction(S.actionCancel, action: onDismiss)
            BanshoButton(S.paperApply, weight: .primary) { onApply(Paper(template: template, tone: tone)) }
        }
    }
}

/// A small sheet showing a paper pattern, with its name under it: Android's
/// `PaperChoice`, which the new-notebook dialog shows too.
struct PaperChoice: View {
    let template: PaperTemplate
    let tone: PaperTone
    let selected: Bool
    let action: () -> Void

    var body: some View {
        VStack(spacing: 6) {
            Canvas { context, size in drawPaperChoice(&context, size, template: template, tone: tone) }
                .padding(selected ? 4 : 0)
                .frame(width: 54, height: 72)
                .overlay { if selected { Rectangle().strokeBorder(Tone.accent, lineWidth: 2) } }
            Text(template.label)
                .font(BanshoType.note)
                .foregroundStyle(selected ? Tone.ink : Tone.quiet)
                .lineLimit(1)
        }
        .padding(4)
        .contentShape(Rectangle())
        .onTapGesture(perform: action)
        .accessibilityElement()
        .accessibilityLabel(template.label)
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }
}

/// The marks of a paper on a small sheet, every 8 points, as Android's paper choice draws them.
private func drawPaperChoice(_ context: inout GraphicsContext, _ size: CGSize, template: PaperTemplate, tone: PaperTone) {
    context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Color(argb: tone.argb)))
    let rule = Color(argb: tone.rulingArgb)
    let accent = Color(argb: tone.accentRulingArgb)
    let step: CGFloat = 8
    let hair: CGFloat = 1
    func line(_ a: CGPoint, _ b: CGPoint, _ color: Color, _ width: CGFloat = hair) {
        var path = Path()
        path.move(to: a)
        path.addLine(to: b)
        context.stroke(path, with: .color(color), lineWidth: width)
    }
    /// Evenly spaced positions across `extent`, centred, with at least half a step of margin at both ends.
    func steps(_ extent: CGFloat) -> [CGFloat] {
        let count = Int((extent - step) / step) + 1
        let first = (extent - CGFloat(count - 1) * step) / 2
        return (0..<count).map { first + CGFloat($0) * step }
    }
    switch template {
    case .blank: break
    case .ruled:
        var y = step * 1.6
        while y < size.height - step * 0.6 {
            line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule)
            y += step
        }
    case .grid:
        for y in steps(size.height) { line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule) }
        for x in steps(size.width) { line(CGPoint(x: x, y: 0), CGPoint(x: x, y: size.height), rule) }
    case .dots:
        for y in steps(size.height) {
            for x in steps(size.width) {
                let r = hair * 0.9
                context.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)), with: .color(accent))
            }
        }
    case .cornell:
        // As the page itself has it: a title band, the cue column beside the notes, the summary.
        let head = step * 1.4
        let cue = size.width * 0.3
        let summary = size.height * 0.78
        var y = head + step
        while y < summary - step * 0.5 {
            line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule)
            y += step
        }
        y = summary + step
        while y < size.height - step * 0.4 {
            line(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y), rule)
            y += step
        }
        line(CGPoint(x: 0, y: head), CGPoint(x: size.width, y: head), accent, hair * 1.5)
        line(CGPoint(x: cue, y: head), CGPoint(x: cue, y: summary), accent, hair * 1.5)
        line(CGPoint(x: 0, y: summary), CGPoint(x: size.width, y: summary), accent, hair * 1.5)
    }
}
