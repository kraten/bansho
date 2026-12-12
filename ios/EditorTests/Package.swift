// swift-tools-version: 6.0
//
// Tests of the editor's logic that needs no drawing: the session (undo,
// live edits, stacking), the selection's frame, the shape tools' drafts,
// restyling, and which things lie over the ink. The sources are the app's
// own files, linked in from ios/Bansho, so what is tested is what ships.
import PackageDescription

let package = Package(
    name: "EditorTests",
    platforms: [.macOS(.v14)],
    dependencies: [.package(path: "../BanshoModel")],
    targets: [
        .target(name: "EditorCore", dependencies: [.product(name: "BanshoModel", package: "BanshoModel")]),
        .testTarget(name: "EditorCoreTests", dependencies: ["EditorCore", .product(name: "BanshoModel", package: "BanshoModel")]),
    ]
)
