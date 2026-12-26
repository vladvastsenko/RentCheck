import Foundation
import XCTest
@testable import RentPDFCore

final class CanonicalTests: XCTestCase {
    private var fixtures: URL {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { url.deleteLastPathComponent() }
        return url.appendingPathComponent("docs/fixtures")
    }

    func testIndependentFixtureHashes() throws {
        for name in ["canonical-payload", "v2-canonical-payload", "v3-canonical-payload", "v3-lease-canonical-payload"] {
            let bytes = try Data(contentsOf: fixtures.appendingPathComponent(name + ".json"))
            let expected = try String(contentsOf: fixtures.appendingPathComponent(name + ".sha256"), encoding: .utf8)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let object = try RentPDFCanonical.decodeObject(bytes)
            XCTAssertEqual(try RentPDFCanonical.encode(object), bytes)
            XCTAssertEqual(RentPDFCanonical.sha256(bytes), expected)
            XCTAssertEqual(try RentPDFCanonical.contentHash(
                documentId: XCTUnwrap(object["documentId"] as? String),
                revision: XCTUnwrap(object["revision"] as? Int),
                document: XCTUnwrap(object["document"] as? [String: Any]),
                participants: XCTUnwrap(object["participants"] as? [String: Any])), expected)
        }
    }

    func testRejectNonCanonicalAndMalformedJSON() throws {
        for text in ["{\"a\":1,\"a\":1}", "{\"a\": 1}", "{\"a\":1.0}", "{\"a\":1e0}",
                     "{\"a\":-0}", "{\"a\":9223372036854775808}", "{\"a\":\"\\n\"}", "{\"ä\":1}",
                     "{\"a\":\"\\ud800\"}", "{\"a\":" + String(repeating: "[", count: 64) +
                        "0" + String(repeating: "]", count: 64) + "}"] {
            XCTAssertThrowsError(try RentPDFCanonical.decodeObject(Data(text.utf8)), text)
        }
        XCTAssertThrowsError(try RentPDFCanonical.decodeObject(Data([123, 34, 97, 34, 58, 34, 255, 34, 125])))
    }

    func testExactUnicodeAndIntegers() throws {
        let text = "{\"a\":-9223372036854775808,\"b\":9223372036854775807,\"n\":null,\"s\":\"😀é/\\u000a\",\"t\":true}"
        let bytes = Data(text.utf8)
        XCTAssertEqual(try RentPDFCanonical.encode(RentPDFCanonical.decodeObject(bytes)), bytes)
        XCTAssertNotEqual(try RentPDFCanonical.encode(["s": "é"]), try RentPDFCanonical.encode(["s": "e\u{301}"]))
    }

    func testEncryptedFixtureAndRoundTrip() throws {
        let encrypted = try Data(contentsOf: fixtures.appendingPathComponent("v1-encrypted.rentpdf"))
        let plain = try Data(contentsOf: fixtures.appendingPathComponent("v1-ready.rentpdf"))
        let password = "Test-ÄΩ-12345"
        XCTAssertEqual(try RentPDFEnvelope.decrypt(encrypted, password: password), plain)
        XCTAssertThrowsError(try RentPDFEnvelope.decrypt(encrypted, password: "wrong-password"))
        var tampered = encrypted
        tampered[tampered.count - 1] ^= 1
        XCTAssertThrowsError(try RentPDFEnvelope.decrypt(tampered, password: password))
        let first = try RentPDFEnvelope.encrypt(plain, password: password)
        let second = try RentPDFEnvelope.encrypt(plain, password: password)
        XCTAssertNotEqual(first, second)
        XCTAssertEqual(try RentPDFEnvelope.decrypt(first, password: password), plain)
    }

    func testDocumentScopedDeviceTag() throws {
        let doc = "00000000-0000-0000-0000-00000000012c"
        let install = "00000000-0000-0000-0000-000000000001"
        XCTAssertEqual(try RentPDFCanonical.deviceTag(documentId: doc, installationId: install),
            RentPDFCanonical.sha256(Data("RentPDF-device-v1\u{0}\(doc)\u{0}ios:\(install)".utf8)))
        XCTAssertNotEqual(try RentPDFCanonical.deviceTag(documentId: doc, installationId: install),
            try RentPDFCanonical.deviceTag(documentId: install, installationId: install))
    }
}
