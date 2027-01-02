import Foundation

/// "Is there a newer PocketScan?"
///
/// Both platforms are released from the **same git tag** in the same repository, so the release
/// feed is the single answer for both: when the Android APK goes up as `v1.26.0`, this check on an
/// iPhone sees `1.26.0` too. What differs is only where the update is *installed* from — an iPhone
/// cannot sideload an APK, so the channel decides the link:
///
/// * `testflight` — the TestFlight build (Apple distributes it, up to 10,000 testers);
/// * `appstore`   — the App Store listing, once the app is published;
/// * `sideload`   — the unsigned `.ipa` attached to the same GitHub release, for a Mac + Xcode or
///                  a signing service. Honest about being the manual path.
///
/// Nothing here is a store-review risk: it says a newer version exists and opens a link. It does
/// not download or install anything by itself.
@MainActor
final class UpdateChecker: ObservableObject {

    struct Update: Identifiable, Equatable {
        var version: String
        var notes: String
        var url: URL
        var publishedAt: Date?
        var id: String { version }
    }

    enum Channel: String {
        case testflight
        case appstore
        case sideload

        static var current: Channel {
            let raw = Bundle.main.object(forInfoDictionaryKey: "PSUpdateChannel") as? String
            return Channel(rawValue: raw ?? "testflight") ?? .testflight
        }
    }

    @Published private(set) var checking = false
    @Published private(set) var available: Update?
    @Published private(set) var lastError: String?

    private let repo: String
    private let channel: Channel

    init(repo: String? = nil, channel: Channel = .current) {
        self.repo = repo
            ?? (Bundle.main.object(forInfoDictionaryKey: "PSGitHubRepo") as? String)
            ?? "mwaqas3341-aeo/Pocket-Scanner"
        self.channel = channel
    }

    /// Checks the release feed. Safe to call on launch and from the Settings screen.
    func check(currentVersion: String = Version.current) async {
        guard !checking else { return }
        checking = true
        lastError = nil
        defer { checking = false }

        guard let url = URL(string: "https://api.github.com/repos/\(repo)/releases/latest") else {
            lastError = "The update address is not valid."
            return
        }
        var request = URLRequest(url: url)
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.timeoutInterval = 20

        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            if let http = response as? HTTPURLResponse, http.statusCode != 200 {
                lastError = "The update server answered \(http.statusCode)."
                return
            }
            let release = try JSONDecoder().decode(Release.self, from: data)
            let latest = release.tagName.trimmingCharacters(in: CharacterSet(charactersIn: "vV"))
            guard Version.isNewer(latest, than: currentVersion) else {
                available = nil
                return
            }
            available = Update(
                version: latest,
                notes: release.body ?? "",
                url: destination(for: latest, releaseHTML: release.htmlURL),
                publishedAt: release.publishedAt.flatMap(Self.parseDate)
            )
        } catch {
            lastError = "Could not check for updates. \(error.localizedDescription)"
        }
    }

    /// Where an iPhone installs this update from.
    func destination(for version: String, releaseHTML: URL?) -> URL {
        let info = Bundle.main.infoDictionary
        switch channel {
        case .testflight:
            if let raw = info?["PSTestFlightURL"] as? String,
               !raw.isEmpty,
               let url = URL(string: raw) {
                return url
            }
        case .appstore:
            if let id = info?["PSAppStoreID"] as? String,
               !id.isEmpty,
               let url = URL(string: "https://apps.apple.com/app/id\(id)") {
                return url
            }
        case .sideload:
            break
        }
        // Nothing configured yet: the release page is still the honest answer — it is where both
        // the APK and the iOS build are.
        return releaseHTML ?? URL(string: "https://github.com/\(repo)/releases/latest")!
    }

    private struct Release: Decodable {
        var tagName: String
        var body: String?
        var htmlURL: URL?
        var publishedAt: String?

        enum CodingKeys: String, CodingKey {
            case tagName = "tag_name"
            case body
            case htmlURL = "html_url"
            case publishedAt = "published_at"
        }
    }

    private static func parseDate(_ string: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.date(from: string)
    }
}
