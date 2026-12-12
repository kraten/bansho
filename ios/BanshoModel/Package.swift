// swift-tools-version: 6.0
//
// The document model of the iPhone and iPad app: how notes are stored, in
// plain Swift with no UI and no rendering, so it builds and tests on a Mac in
// seconds. It must match android/core/model byte for byte. The shared vectors
// in docs/spec/fixtures are how that is checked on both sides.
//
// BanshoPencil turns Bansho strokes into PencilKit strokes and back. PencilKit
// is on the Mac too, so that is tested here as well.
//
// BanshoSync keeps the library the same on every device through the person's
// own Google Drive, as docs/spec/sync-format.md says and Android does.
import PackageDescription

let package = Package(
    name: "BanshoModel",
    platforms: [.iOS(.v18), .macOS(.v14)],
    products: [
        .library(name: "BanshoModel", targets: ["BanshoModel"]),
        .library(name: "BanshoPencil", targets: ["BanshoPencil"]),
        .library(name: "BanshoSync", targets: ["BanshoSync"]),
    ],
    targets: [
        .target(name: "BanshoModel"),
        .target(name: "BanshoPencil", dependencies: ["BanshoModel"]),
        .target(name: "BanshoSync", dependencies: ["BanshoModel"]),
        .testTarget(
            name: "BanshoModelTests",
            dependencies: ["BanshoModel"],
            // Files Android's model wrote, read by the tests to check the bytes match.
            exclude: ["KotlinGolden"]
        ),
        .testTarget(name: "BanshoPencilTests", dependencies: ["BanshoPencil", "BanshoModel"]),
        .testTarget(name: "BanshoSyncTests", dependencies: ["BanshoSync", "BanshoModel"]),
    ]
)
