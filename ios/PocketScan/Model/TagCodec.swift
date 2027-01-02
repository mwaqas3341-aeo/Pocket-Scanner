import Foundation

/// Labels on a scan — the iOS twin of the Android `TagCodec`, with the **same rules**: no commas,
/// no newlines, nothing that is only punctuation, no duplicates that differ only in case, twelve
/// labels of at most twenty-four characters each.
///
/// It is a separate implementation rather than a shared one because Swift and Kotlin share no
/// code, so the only way to keep them honest is a test on each side with the same cases
/// (`TagCodecTests` here, `TagCodecTest` there).
enum TagCodec {

    static let separator = ","
    static let maxTags = 12
    static let maxTagLength = 24

    private static let whitespace = try! NSRegularExpression(pattern: "\\s+")

    /// Turns whatever was typed into a label, or nil when it is not one.
    ///
    /// A comma becomes a space rather than an error: people type "tax, march" as one entry all
    /// the time, and silently dropping the second half would be worse than storing "tax march".
    static func normalise(_ value: String) -> String? {
        var cleaned = value
            .replacingOccurrences(of: separator, with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
        let range = NSRange(cleaned.startIndex..., in: cleaned)
        cleaned = whitespace.stringByReplacingMatches(in: cleaned, range: range, withTemplate: " ")
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.count > maxTagLength {
            cleaned = String(cleaned.prefix(maxTagLength)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if cleaned.isEmpty { return nil }
        // "#" or "***" on its own is a slip of the thumb, not a label worth keeping.
        let hasLetterOrDigit = cleaned.contains { $0.isLetter || $0.isNumber }
        return hasLetterOrDigit ? cleaned : nil
    }

    /// Reads a stored column back into labels, dropping anything normalise would not have written.
    static func parse(_ raw: String?) -> [String] {
        guard let raw = raw, !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return []
        }
        var seen = Set<String>()
        var result: [String] = []
        for piece in raw.components(separatedBy: separator) {
            guard let tag = normalise(piece) else { continue }
            let key = tag.lowercased()
            if seen.insert(key).inserted { result.append(tag) }
            if result.count == maxTags { break }
        }
        return result
    }

    /// Writes labels to storage: normalised, de-duplicated, capped.
    static func join(_ tags: [String]) -> String {
        var seen = Set<String>()
        var result: [String] = []
        for raw in tags {
            guard let tag = normalise(raw) else { continue }
            let key = tag.lowercased()
            if seen.insert(key).inserted { result.append(tag) }
            if result.count == maxTags { break }
        }
        return result.joined(separator: separator)
    }

    /// Adds one label, keeping the user's order; a duplicate (any case) changes nothing.
    static func add(_ tags: [String], _ value: String) -> [String] {
        guard let cleaned = normalise(value) else { return tags }
        if tags.contains(where: { $0.lowercased() == cleaned.lowercased() }) { return tags }
        if tags.count >= maxTags { return tags }
        return tags + [cleaned]
    }

    static func remove(_ tags: [String], _ value: String) -> [String] {
        tags.filter { $0.lowercased() != value.lowercased() }
    }

    static func contains(_ tags: [String], _ value: String) -> Bool {
        tags.contains { $0.lowercased() == value.lowercased() }
    }

    /// Sorted, de-duplicated labels across every scan, for the filter row.
    static func merge(_ rows: [[String]]) -> [String] {
        var seen = Set<String>()
        var result: [String] = []
        for tags in rows {
            for tag in tags {
                if seen.insert(tag.lowercased()).inserted { result.append(tag) }
            }
        }
        return result.sorted { $0.lowercased() < $1.lowercased() }
    }
}
