import Foundation
import SwiftUI
import UIKit

/// Metadata published by the upstream-sync workflow on GitHub Releases.
struct UpdateInfo: Codable, Equatable {
    let platform: String
    let version: String
    let build: Int
    let upstreamSha: String?
    let publishedAt: String?
    let ipaUrl: String
    let sha256: String?
    let minIos: String?
    let notes: String?
}

/// Checks GitHub once per day for a newer TrollStore IPA built from upstream.
/// iOS does not allow silent background installation; the update alert hands
/// the user off to Safari so they can download the IPA and share it to TrollStore.
final class UpdateChecker: ObservableObject {
    static let shared = UpdateChecker()

    @Published var available: UpdateInfo?

    private let manifestURL = URL(string:
        "https://raw.githubusercontent.com/hany1123/congcong-school/ios16-trollstore/release/auto-update.json")!
    private let lastCheckKey = "csf-ios-last-update-check"

    func check(force: Bool = false) async {
        let now = Date().timeIntervalSince1970
        let last = UserDefaults.standard.double(forKey: lastCheckKey)
        guard force || now - last >= 24 * 3600 else { return }
        UserDefaults.standard.set(now, forKey: lastCheckKey)

        var request = URLRequest(url: manifestURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, _) = try? await URLSession.shared.data(for: request),
              let info = try? JSONDecoder().decode(UpdateInfo.self, from: data),
              let current = Bundle.main.infoDictionary?["CFBundleVersion"] as? String,
              let currentBuild = Int(current),
              info.build > currentBuild,
              let url = URL(string: info.ipaUrl), url.scheme == "https" else { return }
        DispatchQueue.main.async { self.available = info }
    }

    func openUpdatePage() {
        guard let info = available, let url = URL(string: info.ipaUrl) else { return }
        DispatchQueue.main.async { UIApplication.shared.open(url) }
    }
}
