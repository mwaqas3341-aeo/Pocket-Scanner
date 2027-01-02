import Foundation

/// The seven scan looks, with the same ids the Android app stores (`original`, `auto`, …).
///
/// The ids matter: a backup written on Android and restored on an iPhone (or the other way
/// round, once the Drive backups meet in the middle) has to resolve to the same look. The raw
/// value *is* the stored id, so there is nothing to keep in sync by hand.
enum ScanFilter: String, Codable, CaseIterable, Identifiable, Hashable {
    case original
    case auto
    case lighten
    case magic
    case gray
    case bw
    case bw2

    var id: String { rawValue }

    var label: String {
        switch self {
        case .original: return "Original"
        case .auto: return "Auto"
        case .lighten: return "Lighten"
        case .magic: return "Magic Color"
        case .gray: return "Gray"
        case .bw: return "B&W"
        case .bw2: return "B&W 2"
        }
    }

    var hint: String {
        switch self {
        case .original: return "No enhancement"
        case .auto: return "Stretch levels, keep colour"
        case .lighten: return "Brighter, for colourful pages"
        case .magic: return "Readable colour, small file"
        case .gray: return "Smallest file"
        case .bw: return "Printed text, soft edges"
        case .bw2: return "Hard black & white, smallest"
        }
    }

    /// Unknown ids from an older or newer build fall back to `original` instead of failing the
    /// whole library — a filter is a preference, not a reason to lose somebody's scans.
    static func from(id: String?) -> ScanFilter {
        guard let id = id, let filter = ScanFilter(rawValue: id) else { return .original }
        return filter
    }
}

/// One recognised word and where it sits on the page, in normalised page coordinates
/// (origin **bottom-left**, both axes 0…1 — the same space Vision reports).
struct OCRWord: Codable, Hashable {
    var text: String
    var x: Double
    var y: Double
    var width: Double
    var height: Double
}

/// One page of a scan.
struct ScanPage: Codable, Identifiable, Hashable {
    var id: String
    var position: Int
    /// File name inside `pages/` — relative, so a fresh install can restore the same JSON.
    var imageName: String
    var filter: ScanFilter
    var ocrText: String
    /// True once a person corrected the text: the word boxes no longer match the words, so the
    /// searchable PDF falls back to laid-out lines for this page.
    var isTextEdited: Bool
    var ocrWords: [OCRWord]
    var createdAt: Date

    init(
        id: String = UUID().uuidString,
        position: Int,
        imageName: String,
        filter: ScanFilter,
        ocrText: String = "",
        isTextEdited: Bool = false,
        ocrWords: [OCRWord] = [],
        createdAt: Date = Date()
    ) {
        self.id = id
        self.position = position
        self.imageName = imageName
        self.filter = filter
        self.ocrText = ocrText
        self.isTextEdited = isTextEdited
        self.ocrWords = ocrWords
        self.createdAt = createdAt
    }
}

/// A scan: pages, labels, and the folder it lives in.
struct ScanDocument: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var createdAt: Date
    var updatedAt: Date
    var tags: [String]
    var folderId: String?
    var pages: [ScanPage]

    init(
        id: String = UUID().uuidString,
        name: String,
        createdAt: Date = Date(),
        updatedAt: Date = Date(),
        tags: [String] = [],
        folderId: String? = nil,
        pages: [ScanPage] = []
    ) {
        self.id = id
        self.name = name
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.tags = tags
        self.folderId = folderId
        self.pages = pages
    }

    var pageCount: Int { pages.count }

    /// Everything searchable about the scan, in one string.
    var searchableText: String {
        pages.map { $0.ocrText }.joined(separator: "\n")
    }

    /// The first page that mentions `query`, with the sentence around it — the same
    /// page-level hit the Android app shows, so search does not lie about *where* the word is.
    func firstHit(for query: String) -> (page: ScanPage, snippet: String)? {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !needle.isEmpty else { return nil }
        for page in pages {
            let text = page.ocrText
            guard let range = text.lowercased().range(of: needle) else { continue }
            let lower = max(text.startIndex, text.index(range.lowerBound, offsetBy: -40, limitedBy: text.startIndex) ?? text.startIndex)
            let upper = min(text.endIndex, text.index(range.upperBound, offsetBy: 40, limitedBy: text.endIndex) ?? text.endIndex)
            let snippet = text[lower..<upper]
                .replacingOccurrences(of: "\n", with: " ")
                .trimmingCharacters(in: .whitespaces)
            return (page, "page \(page.position + 1) · \(snippet)")
        }
        return nil
    }
}

/// A folder, by name. Backups carry the **name**, never the id: a folder row on the next phone
/// is a different row.
struct ScanFolder: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var sortOrder: Int

    init(id: String = UUID().uuidString, name: String, sortOrder: Int = 0) {
        self.id = id
        self.name = name
        self.sortOrder = sortOrder
    }
}

/// The whole library as one JSON file.
struct Library: Codable {
    var documents: [ScanDocument] = []
    var folders: [ScanFolder] = []
    /// Document id → when it was moved to the bin. Trash is a date, not a second list, so a
    /// scan cannot be in two places at once.
    var trashedAt: [String: Date] = [:]
    /// Bumped when the on-disk shape changes, so a future version can migrate rather than crash.
    var version: Int = 1

    func isTrashed(_ id: String) -> Bool { trashedAt[id] != nil }
}
