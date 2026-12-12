import SwiftUI

/// The library: for now a single scratch page, while the notebooks, the
/// editor and sync are brought over from Android.
struct LibraryView: View {
    var body: some View {
        NavigationStack {
            List {
                Section {
                    NavigationLink {
                        PageView()
                    } label: {
                        Label("Scratch page", systemImage: "pencil.and.scribble")
                    }
                } footer: {
                    Text("Notebooks come next. What you write here stays on this device.")
                }
            }
            .navigationTitle("Library")
        }
    }
}

#Preview {
    LibraryView()
}
