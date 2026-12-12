import SwiftUI

/// Stands in for the library until its port from Android is in.
struct LibraryView: View {
    var body: some View {
        Text(S.appName).font(BanshoType.display).foregroundStyle(Tone.ink)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Tone.surface)
    }
}
