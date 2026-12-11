import SwiftUI

/// The library, still empty: the first screen of the app while the notebooks,
/// the editor and sync are brought over from Android.
struct LibraryView: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView(
                "No notebooks yet",
                systemImage: "book.closed",
                description: Text("The iPhone and iPad app is being built. Notebooks will appear here.")
            )
            .navigationTitle("Library")
        }
    }
}

#Preview {
    LibraryView()
}
