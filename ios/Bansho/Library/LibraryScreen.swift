import BanshoModel
import SwiftUI
import UniformTypeIdentifiers

// The library, as Android's ui/library/LibraryScreen.kt lays it out: a page
// of cards under a wash of their own colours. A greeting in the display face
// heads it, level with the round search button floating at its upper end
// (and, once an account is connected, the mark that says how sync stands);
// under the greeting a line about what is on show, then the views (or the way
// back out of a folder) and the library's menu. The cards stand in a grid,
// and one round blue button at the foot starts something new. Above it, at
// two moments, a card offers to sync.

/// The gap above the search pill, and the pill's own height: the greeting sits level with it.
private let headTop: CGFloat = 8
private let pillHeight: CGFloat = 48

/// How long the note after a drop stays.
private let noticeSeconds: Double = 5

struct LibraryScreen: View {
    let store: LibraryStore
    /// Opens a notebook in the editor.
    let onOpen: (String) -> Void
    /// The ink of a notebook's first page, laid out at the page's size in points, or nil to show the paper alone.
    var firstPage: ((String) -> AnyView?)? = nil

    @State private var dialog: LibraryDialog?
    @State private var notice: MoveNotice?
    @State private var drag = LibraryDrag()
    @State private var searchOpen = LibraryScenes.searchOpen
    @State private var query = LibraryScenes.query
    @State private var scrolled: CGFloat = 0
    @State private var scrollRoom: CGFloat = 0
    @State private var position = ScrollPosition(edge: .top)
    @State private var buttonsWidth: CGFloat = pillHeight
    @State private var picking = false
    @State private var greeting = Greeting.now()
    @State private var offerChoices = SyncOfferChoices.forApp()
    @State private var offerHeight: CGFloat = 0
    @Environment(\.scenePhase) private var scenePhase
    @Environment(CloudSync.self) private var cloud

    var body: some View {
        let shelf = store.shelf
        GeometryReader { window in
            let compact = window.size.width < 640
            let gutter: CGFloat = compact ? 16 : 24
            let offer = shelf.syncOffer(connected: cloud.status.connected, choices: offerChoices)
            // On a phone the offer spans the width between the margins; on a tablet it keeps to its corner.
            let offerWidth = compact ? window.size.width - gutter * 2 : 360
            // As far from the foot of the screen as from its side, and never under the home indicator or
            // against the keyboard, which is part of the safe area while it is up.
            let safeFoot = window.safeAreaInsets.bottom
            let offerFoot = safeFoot > 40 ? gutter : max(0, gutter - safeFoot)
            ZStack(alignment: .topLeading) {
                shelfView(shelf, gutter: gutter, width: window.size.width)
                // The buttons floating at the upper end. The greeting shares their line and stays clear of them.
                HStack(spacing: 10) {
                    // How sync stands, always in view once an account is connected; it steps aside while searching.
                    if cloud.status.connected && !searchOpen {
                        SyncPill(status: cloud.status) { dialog = .sync }
                    }
                    SearchPill(
                        query: $query,
                        open: searchOpen,
                        openWidth: min(window.size.width - gutter * 2, 380),
                        onOpen: { searchOpen = true },
                        onClose: {
                            query = ""
                            searchOpen = false
                        }
                    )
                }
                .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { width in
                    if !searchOpen { buttonsWidth = width }
                }
                .padding(.top, headTop)
                .padding(.trailing, gutter)
                .frame(maxWidth: .infinity, alignment: .topTrailing)
                // The offer to sync takes the create button's place at the foot until it is put away.
                if shelf.canCreate && offer == nil {
                    CreateButton(
                        startsOpen: LibraryScenes.createMenuOpen,
                        onNewNotebook: { dialog = .newNotebook },
                        onImport: { picking = true },
                        onNewFolder: { dialog = .newFolder }
                    )
                    .padding(.trailing, gutter)
                    .padding(.bottom, 20)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                }
                if let offer {
                    SyncOfferCard(
                        kind: offer,
                        connecting: cloud.connecting,
                        failure: cloud.connectFailure,
                        setUp: LibraryScenes.syncSetUp ?? cloud.isSetUp,
                        onConnect: { cloud.connect() },
                        onDismiss: { offerChoices.dismiss(offer) }
                    )
                    .frame(width: offerWidth)
                    .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { offerHeight = $0 }
                    .padding(.trailing, gutter)
                    .padding(.bottom, offerFoot)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                }
                if let notice {
                    // It stands beside the create button or the offer, and above the offer where there is no room beside it.
                    let beside = offer == nil ? 72 : offerWidth + 12
                    let fits = offer == nil || window.size.width - gutter * 2 - beside >= 280
                    MoveNoticePill(notice: notice) { if self.notice?.id == notice.id { self.notice = nil } }
                        .padding(.leading, gutter)
                        .padding(.trailing, fits ? gutter + beside : gutter)
                        .padding(.bottom, fits ? 24 : offerFoot + offerHeight + 12)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                        .id(notice.id)
                }
            }
        }
        .background(alignment: .top) {
            ZStack(alignment: .top) {
                Tone.surface
                HeadWash(colours: washColours(shelf), scrolled: scrolled, held: LibraryScenes.washHeld)
            }
            .ignoresSafeArea()
        }
        // The card being carried, over everything else on the screen.
        .overlay {
            CarriedCardLayer(drag: drag) { carried in
                switch carried {
                case .notebook(let item): NotebookFace(item: item, firstPage: firstPage)
                case .folder(let item): FolderFace(item: item)
                }
            }
        }
        .coordinateSpace(.named(librarySpace))
        .modifier(ShelfAutoScroll(drag: drag, position: $position, offset: scrolled, maxOffset: scrollRoom))
        .banshoDialog(
            isPresented: Binding(get: { dialog != nil }, set: { if !$0 { dialog = nil } }),
            maxWidth: dialog?.maxWidth ?? 440
        ) {
            if let dialog {
                LibraryDialogHost(dialog: dialog, store: store, close: { self.dialog = nil }, onOpen: open)
            }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.pdf]) { result in
            if case .success(let url) = result { bringIn(url) }
        }
        // It cannot be put away, so a second import cannot start and nothing changes under it.
        .banshoDialog(isPresented: Binding(get: { store.importing }, set: { _ in }), maxWidth: 360, dismissOnOutside: false) {
            WorkingDialog(title: S.libraryImporting)
        }
        .banshoDialog(isPresented: Binding(get: { store.importFailure != nil }, set: { if !$0 { store.importFailure = nil } })) {
            NoticeDialog(title: S.importFailedTitle, text: store.importFailure?.text ?? "") { store.importFailure = nil }
        }
        .onChange(of: query) { _, text in store.search(text) }
        // Leaving search from elsewhere (a chip, the trail) clears the field and folds it away.
        .onChange(of: store.query) { _, now in
            if now.isEmpty && !query.isEmpty {
                query = ""
                searchOpen = false
            }
        }
        // The greeting is looked at again each time the library comes back into view.
        .onChange(of: scenePhase) { _, phase in if phase == .active { greeting = Greeting.now() } }
        .onAppear {
            drag.onDrop = { what, folderId in drop(what, into: folderId) }
            if !query.isEmpty { store.search(query) }
        }
        #if DEBUG
        .task { if let path = Snapshot.environment["BANSHO_IMPORT"] { bringIn(URL(fileURLWithPath: path)) } }
        #endif
        .task { await LibraryScenes.stage(drag: drag, store: store, show: { dialog = $0 }, drop: drop) }
    }

    /// Brings in a PDF, and opens the notebook made from it.
    private func bringIn(_ url: URL) {
        Task { if let id = await store.importPdf(url) { onOpen(id) } }
    }

    // MARK: The shelf

    private func shelfView(_ shelf: LibraryShelf, gutter: CGFloat, width: CGFloat) -> some View {
        let inTrash = shelf.section == .trash
        // Cards are carried only where folders are on show: among the notebooks, not in a search.
        let carrying = shelf.section == .notebooks && !shelf.searching
        let columns = Array(repeating: GridItem(.flexible(), spacing: CardMetrics.gap, alignment: .top), count: columnCount(width - gutter * 2, compact: width < 640))
        let allFolders = store.folders
        return ScrollView {
            VStack(spacing: 0) {
                Header(
                    shelf: shelf,
                    greeting: greeting.text,
                    headRoom: buttonsWidth,
                    drag: carrying ? drag : nil,
                    store: store,
                    show: { dialog = $0 }
                )
                Color.clear.frame(height: CardMetrics.gap)
                LazyVGrid(columns: columns, alignment: .leading, spacing: CardMetrics.gap) {
                    ForEach(shelf.folders) { item in
                        let carried = Carried.folder(item)
                        FolderCard(
                            item: item,
                            onOpen: { store.openFolder(item.id) },
                            carry: carrying ? CardCarry(drag: drag, what: { carried }, inside: { folderAndInside(allFolders, item.id) }) : nil,
                            menuStartsOpen: LibraryScenes.menuOpenFor == item.folder.name
                        ) {
                            FolderMenu(folder: item.folder, store: store, show: { dialog = $0 })
                        }
                        .transition(.asymmetric(insertion: .identity, removal: .opacity))
                    }
                    ForEach(shelf.notebooks) { item in
                        let carried = Carried.notebook(item)
                        NotebookCard(
                            item: item,
                            inTrash: inTrash,
                            firstPage: firstPage,
                            onOpen: { inTrash ? store.restore(item.id) : open(item.id) },
                            carry: carrying ? CardCarry(drag: drag, what: { carried }, inside: { [] }) : nil,
                            menuStartsOpen: LibraryScenes.menuOpenFor == item.notebook.title
                        ) {
                            if inTrash {
                                TrashedMenu(item: item, store: store, show: { dialog = $0 })
                            } else {
                                NotebookMenu(item: item, store: store, show: { dialog = $0 })
                            }
                        }
                        .transition(.asymmetric(insertion: .identity, removal: .opacity))
                    }
                    if shelf.nothing && shelf.canCreate {
                        // An empty library, or an empty folder, shows where its first notebooks will stand.
                        StartCard(icon: .plus, label: S.libraryNewNotebook) { dialog = .newNotebook }
                        StartCard(icon: .import, label: S.libraryImportPdf) { picking = true }
                    }
                }
                // The cards left on the shelf close up behind one carried away.
                .animation(composeSpring(0.86, 380), value: shelf.folders.map(\.id) + shelf.notebooks.map(\.id))
            }
            .padding(.horizontal, gutter)
            // The foot is kept clear so the last row can be scrolled out from under the create button.
            .padding(.bottom, 104)
        }
        .scrollPosition($position)
        .onScrollGeometryChange(for: CGFloat.self, of: { $0.contentOffset.y + $0.contentInsets.top }) { _, offset in
            scrolled = offset
        }
        .onScrollGeometryChange(for: CGFloat.self, of: { $0.contentSize.height + $0.contentInsets.top + $0.contentInsets.bottom - $0.containerSize.height }) { _, room in
            scrollRoom = room
        }
        .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(librarySpace)) }) { drag.shelfArea = $0 }
    }

    /// As many columns of at least `CardMetrics.minWidth` as fit, as Compose's
    /// adaptive grid lays them. On a phone the cards may narrow to 160, so a
    /// phone as narrow as 375 still has two to a row, as an Android phone does.
    private func columnCount(_ width: CGFloat, compact: Bool) -> Int {
        let fit = { (least: CGFloat) in max(1, Int((width + CardMetrics.gap) / (least + CardMetrics.gap))) }
        return compact && width >= 160 * 2 + CardMetrics.gap ? max(2, fit(CardMetrics.minWidth)) : fit(CardMetrics.minWidth)
    }

    private func washColours(_ shelf: LibraryShelf) -> [WashColour] {
        headColours(notebookCovers: shelf.notebooks.map(\.notebook.cover), folderTints: shelf.folders.map(\.folder.tint))
    }

    private func open(_ id: String) {
        store.markOpened(id)
        onOpen(id)
    }

    /// Puts a carried card where it was let go, and says so, with a way to put it back.
    private func drop(_ what: Carried, into folderId: String?) {
        switch what {
        case .notebook(let item): store.move(item.id, to: folderId)
        case .folder(let item): store.moveFolder(item.id, to: folderId)
        }
        notice = MoveNotice(place: folderId.flatMap { store.folder($0)?.name }) {
            switch what {
            case .notebook(let item): store.move(item.id, to: what.from)
            case .folder(let item): store.moveFolder(item.id, to: what.from)
            }
        }
    }
}

// MARK: - The head

/// The greeting for the time of day.
struct Greeting: Equatable {
    let text: String

    static func now() -> Greeting {
        var hour = Calendar.current.component(.hour, from: Date())
        #if DEBUG
        // Android's pictures were taken in the evening, those of sync in the morning.
        if Snapshot.scene != nil { hour = LibraryScenes.greetingHour }
        #endif
        return switch hour {
        case 5...11: Greeting(text: S.libraryGreetingMorning)
        case 12...16: Greeting(text: S.libraryGreetingAfternoon)
        default: Greeting(text: S.libraryGreetingEvening)
        }
    }
}

/// The head of the library, which scrolls away with the shelf: a greeting in
/// large type, level with the buttons floating at the top and kept clear of
/// them (`headRoom` is how wide they are), a line about what is on show, then
/// the chips that choose it (or the way back out of a folder).
private struct Header: View {
    let shelf: LibraryShelf
    let greeting: String
    let headRoom: CGFloat
    let drag: LibraryDrag?
    let store: LibraryStore
    let show: (LibraryDialog) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            GreetingLine(headRoom: headRoom) {
                Text(greeting)
                    .font(BanshoType.display)
                    .tracking(-0.3)
                    .foregroundStyle(Tone.ink)
                    .lineLimit(1)
                    .frame(height: 42)
            }
            Text(subline)
                .font(BanshoType.lead)
                .foregroundStyle(Tone.body)
                .lineLimit(2)
                .lineBox(22, size: 16)
                .padding(.top, 2)
            Color.clear.frame(height: 14)
            HStack(spacing: 0) {
                if shelf.path.isEmpty {
                    SectionChips(shelf: shelf, store: store)
                } else {
                    Trail(path: shelf.path, store: store, drag: drag)
                }
                if shelf.section == .trash && shelf.trashCount > 0 {
                    TextAction(S.libraryEmptyTrashAction, color: Tone.danger) { show(.emptyTrash) }
                }
                OptionsMenu(shelf: shelf, store: store, show: show)
            }
            .frame(minHeight: 48)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The line under the greeting. At the top of the library it is a word of
    /// welcome; anywhere else it is a fact about what is on show. When there is
    /// nothing to show it says so, and it is the only place that does.
    private var subline: String {
        let count = shelf.notebooks.count
        let nothing = shelf.nothing
        if shelf.searching {
            return nothing ? S.libraryEmptySearch : S.libraryFoundCount(count)
        }
        switch shelf.section {
        case .trash:
            return nothing ? S.libraryEmptyTrash : S.libraryTrashNote
        case .favourites:
            return nothing ? S.libraryEmptyFavourites : S.libraryNotebookCount(count)
        case .notebooks:
            if nothing { return shelf.libraryEmpty ? S.libraryEmptyFirst : S.libraryEmptyFolder }
            // A folder says how many notebooks it holds, unless all it holds is other folders.
            if shelf.currentFolder != nil && count > 0 { return S.libraryNotebookCount(count) }
            return S.libraryGreetingSub
        }
    }
}

/// Places the greeting level with the buttons floating at the top when it fits
/// beside them, `headRoom` being how wide they are. Where it would not, on a
/// narrow phone, it drops below them whole rather than being cut short.
private struct GreetingLine: Layout {
    let headRoom: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 400
        let (_, y, text) = place(width, subviews)
        return CGSize(width: width, height: max(y + text.height, headTop + pillHeight))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let text = subviews.first else { return }
        let (fit, y, _) = place(bounds.width, subviews)
        text.place(at: CGPoint(x: bounds.minX, y: bounds.minY + y), proposal: ProposedViewSize(width: fit, height: nil))
    }

    private func place(_ width: CGFloat, _ subviews: Subviews) -> (CGFloat, CGFloat, CGSize) {
        guard let text = subviews.first else { return (width, 0, .zero) }
        let natural = text.sizeThatFits(.unspecified)
        let beside = width - (headRoom + 12)
        if natural.width <= beside {
            return (natural.width, headTop + max(0, (pillHeight - natural.height) / 2), natural)
        }
        let size = text.sizeThatFits(ProposedViewSize(width: width, height: nil))
        return (width, headTop + pillHeight + 10, size)
    }
}

/// The three views of the library. The one in force is a tinted pill with its
/// name; the others wait as bare icons.
private struct SectionChips: View {
    let shelf: LibraryShelf
    let store: LibraryStore

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                chip(.notebooks, S.libraryTabNotebooks, nil)
                chip(.favourites, S.libraryTabFavourites, .star)
                chip(.trash, S.libraryTabTrash, .trash)
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollClipDisabled()
        // Hangs by the chip's own padding so its first word lines up with the greeting.
        .offset(x: -4)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func chip(_ section: LibrarySection, _ label: String, _ icon: BanshoIcon?) -> some View {
        FilterChip(
            text: label,
            selected: shelf.section == section && !shelf.searching,
            icon: icon,
            nameOnlyWhenChosen: true
        ) {
            store.showSection(section)
        }
    }
}

/// The way out of a folder: home, then every folder down to the open one,
/// which is named in blue. Home and the folders above can take a carried card
/// too: each lights up while a card is carried over it.
private struct Trail: View {
    let path: [Folder]
    let store: LibraryStore
    let drag: LibraryDrag?

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 0) {
                Crumb(drag: drag, folderId: nil) {
                    LibraryIconAction(.home, label: S.libraryHome, tint: Tone.body) { store.openFolder(nil) }
                }
                ForEach(Array(path.enumerated()), id: \.element.id) { index, folder in
                    IconView(.chevronRight, size: 18, color: Tone.quiet)
                    if index == path.count - 1 {
                        Text(folder.name)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(Tone.accent)
                            .lineLimit(1)
                            .padding(.horizontal, 14)
                    } else {
                        Crumb(drag: drag, folderId: folder.id) {
                            TextAction(folder.name) { store.openFolder(folder.id) }
                        }
                    }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollClipDisabled()
        // The house hangs in the margin by its own padding, so its drawing keeps the page's left edge.
        .offset(x: -12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A place in the trail a carried card can be dropped on. It swells and fills with blue while one is over it.
private struct Crumb<Content: View>: View {
    let drag: LibraryDrag?
    let folderId: String?
    @ViewBuilder let content: () -> Content

    var body: some View {
        if let drag {
            let key = trailTargetKey(folderId)
            let lit: CGFloat = drag.over == key ? 1 : 0
            content()
                .background(Tone.accentSoft.opacity(lit), in: Capsule())
                .scaleEffect(1 + 0.1 * lit)
                .animation(composeSpring(0.6, 480), value: lit)
                .dropTarget(drag, key: key, folderId: folderId)
        } else {
            content()
        }
    }
}

/// The library's menu: a new folder, the order of the shelf, how the app looks, sync, and the licences.
private struct OptionsMenu: View {
    let shelf: LibraryShelf
    let store: LibraryStore
    let show: (LibraryDialog) -> Void
    @State private var open = LibraryScenes.optionsMenuOpen

    var body: some View {
        LibraryIconAction(.more, label: S.libraryOptions) { open = true }
            .libraryMenu(isPresented: $open) {
                if shelf.canCreate {
                    BanshoMenuItem(S.libraryNewFolder, icon: .folderAdd) { show(.newFolder) }
                }
                menuSection(S.librarySort)
                BanshoMenuItem(S.librarySortRecent, icon: .clock, checked: store.prefs.sort == .recent) { store.setSort(.recent) }
                BanshoMenuItem(S.librarySortName, icon: .sortName, checked: store.prefs.sort == .name) { store.setSort(.name) }
                BanshoMenuItem(S.librarySortCreated, icon: .calendar, checked: store.prefs.sort == .created) { store.setSort(.created) }
                menuSection(S.appearanceTitle)
                BanshoMenuItem(S.appearanceSystem, icon: .themeSystem, checked: store.appearance == .system) { store.setAppearance(.system) }
                BanshoMenuItem(S.appearanceLight, icon: .themeLight, checked: store.appearance == .light) { store.setAppearance(.light) }
                BanshoMenuItem(S.appearanceDark, icon: .themeDark, checked: store.appearance == .dark) { store.setAppearance(.dark) }
                Tone.line.frame(height: 1).padding(.vertical, 4)
                BanshoMenuItem(S.syncMenu, icon: .sync) { show(.sync) }
                BanshoMenuItem(S.libraryLicences, icon: .licence) { show(.licences) }
            }
    }

    private func menuSection(_ text: String) -> some View {
        SectionLabel(text)
            .padding(.horizontal, 16)
            .padding(.top, 10)
            .padding(.bottom, 2)
    }
}

/// Search, floating at the head of the library: a round button that opens out
/// into a field when it is asked for and folds away again when it is closed.
private struct SearchPill: View {
    @Binding var query: String
    let open: Bool
    let openWidth: CGFloat
    let onOpen: () -> Void
    let onClose: () -> Void
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 0) {
            if !open {
                LibraryIconAction(.search, label: S.librarySearchOpen, action: onOpen)
            } else {
                // Stands exactly where the button's own glass stood, so nothing jumps as the pill opens.
                IconView(.search, size: 24, color: Tone.quiet)
                    .padding(.leading, 12)
                ZStack(alignment: .leading) {
                    if query.isEmpty {
                        Text(S.librarySearchHint).font(BanshoType.body).foregroundStyle(Tone.quiet).lineLimit(1)
                    }
                    TextField("", text: $query)
                        .font(BanshoType.body)
                        .foregroundStyle(Tone.ink)
                        .tint(Tone.accent)
                        .focused($focused)
                        .submitLabel(.search)
                        .onSubmit { focused = false }
                }
                .padding(.leading, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                LibraryIconAction(.close, label: S.librarySearchClose, tint: Tone.quiet, action: onClose)
            }
        }
        .frame(width: open ? openWidth : pillHeight, height: pillHeight, alignment: .leading)
        .background(Tone.surface)
        .overlay(Capsule().strokeBorder(Tone.line, lineWidth: 1))
        .clipShape(Capsule())
        .background(Capsule().fill(Tone.surface).floatShadow())
        .animation(fastOutSlowIn(220), value: open)
        // Opening the pill is asking to type: the cursor goes to the field and the keyboard comes up with it.
        .onChange(of: open, initial: true) { _, now in
            if now { focused = true }
        }
    }
}

/// The round button at the foot of the library that starts something new.
private struct CreateButton: View {
    let onNewNotebook: () -> Void
    let onImport: () -> Void
    let onNewFolder: () -> Void
    @State private var open: Bool

    init(startsOpen: Bool, onNewNotebook: @escaping () -> Void, onImport: @escaping () -> Void, onNewFolder: @escaping () -> Void) {
        self.onNewNotebook = onNewNotebook
        self.onImport = onImport
        self.onNewFolder = onNewFolder
        _open = State(initialValue: startsOpen)
    }

    var body: some View {
        Button { open = true } label: { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    Circle()
                        .fill(pressed ? Tone.accentPressed : Tone.accent)
                        .frame(width: 56, height: 56)
                        .overlay(IconView(.plus, size: 26, color: Tone.onAccent))
                        // The one shadow in the library with colour in it: the button's own blue, cast straight down.
                        .background(Circle().fill(Tone.accent).floatShadow(drop: 6, blur: 14, color: Tone.accent.opacity(0.36)))
                        .contentShape(Circle())
                )
            })
            .accessibilityLabel(S.libraryCreate)
            .libraryMenu(isPresented: $open) {
                BanshoMenuItem(S.libraryNewNotebook, icon: .notebook, action: onNewNotebook)
                BanshoMenuItem(S.libraryImportPdf, icon: .import, action: onImport)
                BanshoMenuItem(S.libraryNewFolder, icon: .folderAdd, action: onNewFolder)
            }
    }
}

// MARK: - After a drop

/// Where a dropped card went, and how to put it back where it was.
struct MoveNotice {
    let id = UUID()
    let place: String?
    let undo: () -> Void
}

/// Says where a dropped card went, with a way to put it back. It rises into
/// place, never hidden on the way, and goes by itself after a few seconds.
private struct MoveNoticePill: View {
    let notice: MoveNotice
    let onDone: () -> Void
    @State private var rise: CGFloat = 1

    var body: some View {
        HStack(spacing: 0) {
            IconView(.moveToFolder, size: 20, color: Tone.accent)
            Color.clear.frame(width: 12, height: 1)
            Text(S.libraryMovedTo(notice.place ?? S.libraryHome))
                .font(BanshoType.action)
                .foregroundStyle(Tone.ink)
                .lineLimit(1)
            Color.clear.frame(width: 6, height: 1)
            TextAction(S.libraryMovedUndo, color: Tone.accent) {
                notice.undo()
                onDone()
            }
        }
        .padding(.leading, 18)
        .padding(.trailing, 6)
        .frame(minHeight: 52)
        .background(Capsule().fill(Tone.surface))
        .overlay(Capsule().strokeBorder(Tone.line, lineWidth: 1))
        .background(Capsule().fill(Tone.surface).floatShadow(drop: 6, blur: 16))
        .frame(maxWidth: 460)
        .offset(y: rise * 36)
        .task {
            withAnimation(composeSpring(0.7, 420)) { rise = 0 }
            try? await Task.sleep(for: .seconds(noticeSeconds))
            if !Task.isCancelled { onDone() }
        }
    }
}

// MARK: - Menus

private struct NotebookMenu: View {
    let item: NotebookSummary
    let store: LibraryStore
    let show: (LibraryDialog) -> Void

    var body: some View {
        let notebook = item.notebook
        BanshoMenuItem(S.notebookRename, icon: .edit) { show(.rename(item)) }
        BanshoMenuItem(
            notebook.favorite ? S.notebookFavouriteRemove : S.notebookFavouriteAdd,
            // The star as the notebook has it now: an outline to make it a favourite, filled to take that away.
            icon: notebook.favorite ? .starFilled : .star
        ) {
            store.setFavourite(item.id, !notebook.favorite)
        }
        BanshoMenuItem(S.notebookDuplicate, icon: .copy) { store.duplicate(item.id, title: S.notebookCopyTitle(notebook.title)) }
        BanshoMenuItem(S.notebookMove, icon: .moveToFolder) { show(.move(item)) }
        SectionLabel(S.notebookCoverColour)
            .padding(.horizontal, 12)
            .padding(.top, 8)
        // Read live, so the ring moves as soon as a colour is picked, with the menu still open.
        let cover = store.notebook(item.id)?.notebook.cover ?? notebook.cover
        HStack(spacing: 0) {
            ForEach(coverColors.indices, id: \.self) { index in
                Swatch(color: coverColors[index], selected: index == floorMod(cover, coverColors.count), label: S.coverColourLabel(index + 1), diameter: 20) {
                    store.setCover(item.id, index)
                }
            }
        }
        .padding(.horizontal, 4)
        BanshoMenuItem(S.notebookTrash, icon: .trash, danger: true) { store.trash(item.id) }
    }
}

private struct TrashedMenu: View {
    let item: NotebookSummary
    let store: LibraryStore
    let show: (LibraryDialog) -> Void

    var body: some View {
        BanshoMenuItem(S.notebookRestore, icon: .restore) { store.restore(item.id) }
        BanshoMenuItem(S.notebookDeleteForever, icon: .deleteForever, danger: true) { show(.deleteForever(item)) }
    }
}

/// A folder's menu: its name, where it lives, its colour, and the way to be rid of it.
private struct FolderMenu: View {
    let folder: Folder
    let store: LibraryStore
    let show: (LibraryDialog) -> Void

    var body: some View {
        BanshoMenuItem(S.folderRename, icon: .edit) { show(.renameFolder(folder)) }
        BanshoMenuItem(S.folderMove, icon: .moveToFolder) { show(.moveFolder(folder)) }
        SectionLabel(S.folderColour)
            .padding(.horizontal, 12)
            .padding(.top, 8)
        let current = folderTintIndex(store.folder(folder.id) ?? folder)
        HStack(spacing: 0) {
            ForEach(Array(folderColourOrder.enumerated()), id: \.offset) { place, index in
                Swatch(color: folderTints[index].card, selected: index == current, label: S.folderColourLabel(place + 1), diameter: 20) {
                    store.setFolderColour(folder.id, index)
                }
            }
        }
        .padding(.horizontal, 4)
        BanshoMenuItem(S.folderDelete, icon: .trash, danger: true) { show(.deleteFolder(folder)) }
    }
}
