import Foundation
import CryptoKit
import CommonCrypto

/// Password envelope for v1-v3 ZIP packages. The ZIP itself still requires
/// full archive, schema and asset validation before displaying or signing it.
public enum RentPDFEnvelope {
    public enum Failure: Error { case invalidEnvelope, passwordLength, keyDerivation }
    private static let magic = Data("RENTPDFE1".utf8)
    public static let maxZIPBytes = 64 * 1024 * 1024
    private static let headerLength = 37
    private static let tagLength = 16

    private static func deriveKey(password: String, salt: Data) throws -> SymmetricKey {
        guard !password.isEmpty, password.utf16.count <= 1024 else { throw Failure.passwordLength }
        let secret = Data(password.utf8)
        var key = Data(count: 32)
        let result = key.withUnsafeMutableBytes { (out: UnsafeMutableRawBufferPointer) in
            secret.withUnsafeBytes { (pass: UnsafeRawBufferPointer) in
                salt.withUnsafeBytes { (saltBytes: UnsafeRawBufferPointer) in
                    CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2),
                        pass.baseAddress!.assumingMemoryBound(to: Int8.self), secret.count,
                        saltBytes.baseAddress!.assumingMemoryBound(to: UInt8.self), salt.count,
                        CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), 600_000,
                        out.baseAddress!.assumingMemoryBound(to: UInt8.self), 32)
                }
            }
        }
        guard result == kCCSuccess else { throw Failure.keyDerivation }
        defer { key.resetBytes(in: 0..<32) }
        return SymmetricKey(data: key)
    }

    /// Return plaintext only after authenticating the complete envelope.
    public static func decrypt(_ data: Data, password: String) throws -> Data {
        guard data.starts(with: magic), data.count >= headerLength + tagLength,
              data.count <= headerLength + maxZIPBytes + tagLength else { throw Failure.invalidEnvelope }
        let header = Data(data.prefix(headerLength))
        let salt = header.subdata(in: 9..<25)
        let nonce = try AES.GCM.Nonce(data: header.subdata(in: 25..<37))
        let box = try AES.GCM.SealedBox(nonce: nonce,
            ciphertext: Data(data.dropFirst(headerLength).dropLast(tagLength)),
            tag: Data(data.suffix(tagLength)))
        return try AES.GCM.open(box, using: deriveKey(password: password, salt: salt), authenticating: header)
    }

    public static func encrypt(_ zip: Data, password: String) throws -> Data {
        guard zip.count <= maxZIPBytes else { throw Failure.invalidEnvelope }
        guard password.utf16.count >= 8 else { throw Failure.passwordLength }
        var random = SystemRandomNumberGenerator()
        let salt = Data((0..<16).map { _ in UInt8.random(in: 0...255, using: &random) })
        let nonce = AES.GCM.Nonce()
        let header = magic + salt + nonce.withUnsafeBytes { Data($0) }
        let box = try AES.GCM.seal(zip, using: deriveKey(password: password, salt: salt),
                                  nonce: nonce, authenticating: header)
        return header + box.ciphertext + box.tag
    }
}
