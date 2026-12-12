import BanshoSync
import Foundation
import Security

/// Refresh tokens in the Keychain: one generic password per account, under
/// the service `app.bansho.google`. Readable once the device has been
/// unlocked after starting, so a sync from the background can use it, and
/// never copied to another device: not by a backup, not by iCloud Keychain.
struct KeychainVault: RefreshTokenVault {
    static let service = "app.bansho.google"

    /// What the Keychain answered, when it was not a yes.
    struct Failure: Error, CustomStringConvertible {
        let status: OSStatus

        var description: String {
            "Keychain \(status): \(SecCopyErrorMessageString(status, nil) as String? ?? "unknown")"
        }
    }

    func load(account: String) throws -> String? {
        var query = item(account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var found: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &found)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = found as? Data else { throw Failure(status: status) }
        return String(data: data, encoding: .utf8)
    }

    func save(_ token: String, account: String) throws {
        let values: [String: Any] = [
            kSecValueData as String: Data(token.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let updated = SecItemUpdate(item(account) as CFDictionary, values as CFDictionary)
        if updated == errSecSuccess { return }
        guard updated == errSecItemNotFound else { throw Failure(status: updated) }
        let added = SecItemAdd(item(account).merging(values) { $1 } as CFDictionary, nil)
        guard added == errSecSuccess else { throw Failure(status: added) }
    }

    func remove(account: String) throws {
        let status = SecItemDelete(item(account) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure(status: status) }
    }

    private func item(_ account: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.service,
            kSecAttrAccount as String: account,
            // On the Mac too, the Keychain apps on iPhone and iPad use.
            kSecUseDataProtectionKeychain as String: true,
        ]
    }
}
