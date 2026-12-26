import Foundation
import CoreFoundation
import CryptoKit

/// Platform-neutral RENTPDF v1-v3 canonical JSON and content digest.
/// This is a codec, not a document/asset validator or a signing UI.
public enum RentPDFCanonical {
    public enum Failure: Error { case invalidJSON, unsupportedValue, invalidKey, limit, nonCanonical }
    public static let maxJSONBytes = 16 * 1024 * 1024
    private static let maxPayloadBytes = 32 * 1024 * 1024

    public static func encode(_ value: Any) throws -> Data {
        var result = Data()
        try append(value, depth: 0, to: &result)
        guard result.count <= maxPayloadBytes else { throw Failure.limit }
        return result
    }

    /// Reject duplicate keys, alternate escapes, floats, BOM and invalid UTF-8 by
    /// comparing the canonical output to the original bytes. Limit depth before parsing.
    public static func decodeObject(_ data: Data) throws -> [String: Any] {
        guard data.count >= 2, data.count <= maxJSONBytes,
              String(data: data, encoding: .utf8) != nil else { throw Failure.invalidJSON }
        var depth = 0, quoted = false, escaped = false
        for byte in data {
            if quoted {
                if escaped { escaped = false }
                else if byte == 92 { escaped = true }
                else if byte == 34 { quoted = false }
            } else {
                if byte == 34 { quoted = true }
                else if byte == 123 || byte == 91 {
                    depth += 1
                    guard depth <= 64 else { throw Failure.limit }
                } else if byte == 125 || byte == 93 {
                    depth -= 1
                    guard depth >= 0 else { throw Failure.invalidJSON }
                }
            }
        }
        guard depth == 0, !quoted,
              let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw Failure.invalidJSON
        }
        guard try encode(object) == data else { throw Failure.nonCanonical }
        return object
    }

    private static func write(_ value: String, to result: inout Data) {
        result.append(contentsOf: value.utf8)
    }

    private static func quote(_ string: String, to result: inout Data) {
        result.append(34)
        for scalar in string.unicodeScalars {
            switch scalar.value {
            case 34, 92:
                result.append(92)
                result.append(UInt8(scalar.value))
            case 0...31:
                write(String(format: "\\u%04x", scalar.value), to: &result)
            default:
                write(String(scalar), to: &result)
            }
        }
        result.append(34)
    }

    private static func append(_ value: Any, depth: Int, to result: inout Data) throws {
        if value is NSNull {
            write("null", to: &result)
        } else if let string = value as? String {
            quote(string, to: &result)
        } else if let number = value as? NSNumber {
            if CFGetTypeID(number) == CFBooleanGetTypeID() {
                write(number.boolValue ? "true" : "false", to: &result)
            } else {
                // Reject floating types even if they happen to have an integral value.
                let kind = String(cString: number.objCType)
                guard ["c", "C", "s", "S", "i", "I", "l", "L", "q", "Q"].contains(kind),
                      let integer = Int64(number.stringValue) else { throw Failure.unsupportedValue }
                write(String(integer), to: &result)
            }
        } else if let array = value as? [Any] {
            guard depth < 64 else { throw Failure.limit }
            result.append(91)
            for (index, item) in array.enumerated() {
                if index > 0 { result.append(44) }
                try append(item, depth: depth + 1, to: &result)
            }
            result.append(93)
        } else if let object = value as? [String: Any] {
            guard depth < 64 else { throw Failure.limit }
            result.append(123)
            for (index, key) in object.keys.sorted().enumerated() {
                guard !key.isEmpty, key.utf8.allSatisfy({
                    (65...90).contains($0) || (97...122).contains($0) ||
                    (48...57).contains($0) || [45, 46, 47, 95].contains($0)
                }) else { throw Failure.invalidKey }
                if index > 0 { result.append(44) }
                quote(key, to: &result)
                result.append(58)
                try append(object[key]!, depth: depth + 1, to: &result)
            }
            result.append(125)
        } else {
            throw Failure.unsupportedValue
        }
        guard result.count <= maxPayloadBytes else { throw Failure.limit }
    }

    public static func sha256(_ bytes: Data) -> String {
        SHA256.hash(data: bytes).map { String(format: "%02x", $0) }.joined()
    }

    public static func contentHash(documentId: String, revision: Int, document: [String: Any],
                                   participants: [String: Any]) throws -> String {
        guard UUID(uuidString: documentId)?.uuidString.lowercased() == documentId,
              (1..<1_000_000).contains(revision) else { throw Failure.invalidJSON }
        return try sha256(encode(["documentId": documentId, "revision": revision,
                                  "document": document, "participants": participants]))
    }

    /// The caller must persist an installation identifier outside portable backups.
    /// The resulting tag is opaque and is not physical-device attestation.
    public static func deviceTag(documentId: String, installationId: String) throws -> String {
        guard UUID(uuidString: documentId)?.uuidString.lowercased() == documentId,
              UUID(uuidString: installationId)?.uuidString.lowercased() == installationId else {
            throw Failure.invalidJSON
        }
        return sha256(Data("RentPDF-device-v1\u{0}\(documentId)\u{0}ios:\(installationId)".utf8))
    }
}
