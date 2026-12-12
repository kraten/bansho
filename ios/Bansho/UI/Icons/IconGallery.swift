import SwiftUI

extension View {
    /// In a debug build, the icon gallery in place of this view when the scene
    /// asked for is "icons" (see `Snapshot`); otherwise this view as it is.
    @ViewBuilder
    func iconGalleryIfAsked() -> some View {
        #if DEBUG
        if Snapshot.scene == "icons" {
            IconGallery()
        } else {
            self
        }
        #else
        self
        #endif
    }
}

#if DEBUG
/// Every icon, for checking the drawings against Android's: first the row
/// Android's gallery render shows (GalleryScreenshotTest, 36 points apart by
/// 10), then all of them at 48 points with their names, each on a faint square
/// that is its 24 unit grid, then a few with parts that overlap, in the
/// see-through disabled colour.
struct IconGallery: View {
    private let androidRow: [BanshoIcon] = [
        .back, .chevronRight, .chevronDown, .undo, .redo, .plus, .close, .check, .more,
        .search, .pages, .star, .starFilled, .share, .trash, .folder, .notebook,
        .grid, .addPage, .tune, .minus, .edit, .fitWidth,
    ]

    private let overlapping: [BanshoIcon] = [.heading, .themeSystem, .trash, .pages, .starFilled, .lasso]

    private let columns = Array(repeating: GridItem(.fixed(92), spacing: 8), count: 12)

    var body: some View {
        VStack(alignment: .leading, spacing: 22) {
            HStack(spacing: 10) {
                ForEach(androidRow, id: \.self) { IconView($0, size: 36) }
            }
            LazyVGrid(columns: columns, alignment: .leading, spacing: 12) {
                ForEach(BanshoIcon.allCases, id: \.self) { icon in
                    VStack(spacing: 4) {
                        IconView(icon, size: 48)
                            .background(Tone.field)
                        Text(icon.rawValue)
                            .font(.system(size: 11))
                            .foregroundStyle(Tone.quiet)
                            .lineLimit(1)
                    }
                    .frame(width: 92)
                }
            }
            HStack(spacing: 16) {
                ForEach(overlapping, id: \.self) { IconView($0, size: 36, color: Tone.disabled) }
            }
        }
        .padding(.horizontal, 40)
        .padding(.vertical, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Tone.surface)
    }
}
#endif
