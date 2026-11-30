// Android: (no file of its own: GOG's tokens are sealed by a Keystore key in services/GOGAccount.kt; the free count's ledger id is a hash of ANDROID_ID, android/SERVER.md §4)
import Foundation
import Security

/// One item in the Keychain: this device only (it never travels in a backup to
/// another phone), readable after the first unlock (so work iOS finishes in the
/// background can still read it). The Keychain keeps an item when the app is
/// deleted: what GOG's sign-in and the free count's ledger id both rely on.
struct KeychainItem {
    let service: String
    let account: String

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
    }

    func read() -> Data? {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }

    func write(_ data: Data) {
        let update: [String: Any] = [kSecValueData as String: data]
        if SecItemUpdate(query as CFDictionary, update as CFDictionary) == errSecItemNotFound {
            var add = query
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    func delete() { SecItemDelete(query as CFDictionary) }
}
