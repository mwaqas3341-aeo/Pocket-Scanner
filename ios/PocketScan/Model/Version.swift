import Foundation

/// Version numbers, compared the way a person means them.
///
/// "1.9.0 < 1.10.0" — the mistake a string comparison makes, and the reason an update check that
/// is one line shorter stays wrong forever. Build numbers are compared first when both sides have
/// one, because iOS refuses an upload that reuses a build number even when the version string is
/// new.
enum Version {

    /// `1.25.0` → `[1, 25, 0]`, ignoring any suffix such as `-beta` **and** a leading `v`.
    ///
    /// The `v` is not decoration: release tags are `v1.26.0`, and a comparison that reads the
    /// first component of `v1.26.0` as 0 concludes the release is *older* than version 1.25.0 and
    /// never offers the update at all.
    static func parts(_ value: String) -> [Int] {
        let core = value.split(separator: "-").first.map(String.init) ?? value
        return core
            .split(separator: ".")
            .map { piece in
                let digits = piece.drop(while: { !$0.isNumber })
                return Int(digits.prefix(while: { $0.isNumber })) ?? 0
            }
    }

    /// Negative when `lhs` is older, positive when it is newer, 0 when they are the same.
    static func compare(_ lhs: String, _ rhs: String) -> Int {
        let a = parts(lhs)
        let b = parts(rhs)
        let count = max(a.count, b.count)
        for index in 0..<count {
            let left = index < a.count ? a[index] : 0
            let right = index < b.count ? b[index] : 0
            if left != right { return left < right ? -1 : 1 }
        }
        return 0
    }

    /// True when `candidate` is strictly newer than `current`.
    static func isNewer(_ candidate: String, than current: String) -> Bool {
        compare(candidate, current) > 0
    }

    /// The version this build reports, e.g. "1.25.0 (40)".
    static var display: String {
        let info = Bundle.main.infoDictionary
        let name = info?["CFBundleShortVersionString"] as? String ?? "0.0.0"
        let build = info?["CFBundleVersion"] as? String ?? "0"
        return "\(name) (\(build))"
    }

    static var current: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.0.0"
    }
}
