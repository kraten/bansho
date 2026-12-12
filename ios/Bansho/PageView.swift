import BanshoModel
import SwiftUI

/// The scratch page: somewhere to write while notebooks are still to come.
struct PageView: View {
    @State private var store = PageStore()
    @State private var page: PageFile?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            if let page {
                PageCanvas(page: page) { store.save($0) }
                    .ignoresSafeArea(.container, edges: .bottom)
            }
        }
        .navigationTitle("Scratch page")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if page == nil { page = store.load() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { store.flush() }
        }
        .onDisappear { store.flush() }
    }
}
