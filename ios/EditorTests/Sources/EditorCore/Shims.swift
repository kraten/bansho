// What the shared editor files take from the rest of the app, which the tests do not build.
extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}
