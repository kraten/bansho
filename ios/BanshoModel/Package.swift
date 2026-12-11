// swift-tools-version: 6.0
//
// The document model of the iPhone and iPad app: how notes are stored, in
// plain Swift with no UI and no rendering, so it builds and tests on a Mac in
// seconds. It must match android/core/model byte for byte. The shared vectors
// in docs/spec/fixtures are how that is checked on both sides.
import PackageDescription

let package = Package(
    name: "BanshoModel",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "BanshoModel", targets: ["BanshoModel"]),
    ],
    targets: [
        .target(name: "BanshoModel"),
        .testTarget(name: "BanshoModelTests", dependencies: ["BanshoModel"]),
    ]
)
