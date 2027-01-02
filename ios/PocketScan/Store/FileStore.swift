import UIKit

/// Where the scans live on disk.
///
/// `Documents/PocketScan/` — inside the app's own container, so it is included in an iCloud or
/// Finder backup of the device and nothing is ever uploaded by us. The library itself is
/// `library.json`; every page is a JPEG whose name is the page id.
struct FileStore {

    let root: URL

    init() {
        let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        root = documents.appendingPathComponent("PocketScan", isDirectory: true)
        createDirectories()
    }

    /// Tests point at a temporary folder so they never touch a real library.
    init(root: URL) {
        self.root = root
        createDirectories()
    }

    var libraryURL: URL { root.appendingPathComponent("library.json") }
    var pagesURL: URL { root.appendingPathComponent("pages", isDirectory: true) }
    var thumbsURL: URL { root.appendingPathComponent("thumbs", isDirectory: true) }
    var exportsURL: URL { root.appendingPathComponent("exports", isDirectory: true) }

    private func createDirectories() {
        for directory in [root, pagesURL, thumbsURL, exportsURL] {
            try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        }
    }

    // MARK: - Pages

    func pageURL(_ name: String) -> URL { pagesURL.appendingPathComponent(name) }
    func thumbURL(_ name: String) -> URL {
        thumbsURL.appendingPathComponent(name.replacingOccurrences(of: ".jpg", with: ""))
    }

    /// Writes a page image, downscaled to what a scan actually needs, and returns its file name.
    ///
    /// 2400 px on the long edge is ~200 dpi on A4: sharper than the printed page, and it keeps a
    /// forty-page scan in the tens of megabytes rather than the hundreds.
    @discardableResult
    func writePage(_ image: UIImage, name: String) -> String? {
        guard let data = ImagePipeline.jpegData(image, maxDimension: 2400, quality: 0.9) else {
            return nil
        }
        do {
            try data.write(to: pageURL(name), options: .atomic)
            return name
        } catch {
            return nil
        }
    }

    func writeThumb(_ image: UIImage, name: String) {
        guard let data = ImagePipeline.jpegData(image, maxDimension: 400, quality: 0.7) else { return }
        try? data.write(to: thumbURL(name), options: .atomic)
    }

    func pageImage(_ name: String) -> UIImage? {
        UIImage(contentsOfFile: pageURL(name).path)
    }

    func thumbImage(_ name: String) -> UIImage? {
        if let thumb = UIImage(contentsOfFile: thumbURL(name).path) { return thumb }
        return pageImage(name)
    }

    func deletePage(_ name: String) {
        try? FileManager.default.removeItem(at: pageURL(name))
        try? FileManager.default.removeItem(at: thumbURL(name))
    }

    // MARK: - Library

    func loadLibrary() -> Library {
        guard let data = try? Data(contentsOf: libraryURL) else { return Library() }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return (try? decoder.decode(Library.self, from: data)) ?? Library()
    }

    func saveLibrary(_ library: Library) {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(library) else { return }
        try? data.write(to: libraryURL, options: .atomic)
    }

    // MARK: - Exports

    /// A fresh, empty file URL for an export. The name is safe for a share sheet and for Files.
    func exportURL(named name: String, extension ext: String) -> URL {
        let safe = name
            .replacingOccurrences(of: "/", with: "-")
            .replacingOccurrences(of: ":", with: "-")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let base = safe.isEmpty ? "PocketScan" : safe
        var url = exportsURL.appendingPathComponent("\(base).\(ext)")
        var counter = 2
        while FileManager.default.fileExists(atPath: url.path) {
            url = exportsURL.appendingPathComponent("\(base) \(counter).\(ext)")
            counter += 1
        }
        return url
    }

    /// How much space the scans take, for the Settings screen.
    func usedBytes() -> Int64 {
        let keys: [URLResourceKey] = [.fileSizeKey]
        var total: Int64 = 0
        for directory in [pagesURL, thumbsURL] {
            let files = (try? FileManager.default.contentsOfDirectory(
                at: directory,
                includingPropertiesForKeys: keys
            )) ?? []
            for file in files {
                let size = (try? file.resourceValues(forKeys: Set(keys)))?.fileSize ?? 0
                total += Int64(size)
            }
        }
        return total
    }
}
