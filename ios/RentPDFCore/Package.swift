// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "RentPDFCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "RentPDFCore", targets: ["RentPDFCore"])],
    targets: [
        .target(name: "RentPDFCore"),
        .testTarget(name: "RentPDFCoreTests", dependencies: ["RentPDFCore"])
    ]
)
