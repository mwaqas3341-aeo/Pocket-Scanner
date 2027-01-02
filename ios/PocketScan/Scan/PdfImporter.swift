import PDFKit
import UIKit

/// Pulls the pages out of an existing PDF into a scan.
///
/// PDFKit renders pages at whatever size is asked for, so an import is a real page image at scan
/// resolution rather than a screenshot. It also *unlocks* a protected file: `PDFDocument.isLocked`
/// and `unlock(withPassword:)` are the whole feature the Android build needed a second library
/// for. A wrong password is a message and a retry, never "the file may be damaged".
enum PdfImporter {

    enum Failure: LocalizedError, Equatable {
        case needsPassword
        case wrongPassword
        case unreadable

        var errorDescription: String? {
            switch self {
            case .needsPassword: return "This PDF is password protected."
            case .wrongPassword: return "That password did not open the PDF."
            case .unreadable: return "That file could not be opened. It may be damaged."
            }
        }
    }

    static let maxPages = 60

    /// Renders up to [maxPages] pages. `password` is nil on the first try.
    static func render(url: URL, password: String?) throws -> [UIImage] {
        // A file picked from Files/iCloud arrives as a security-scoped URL.
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }

        guard let document = PDFDocument(url: url) else { throw Failure.unreadable }

        if document.isLocked {
            guard let password = password, !password.isEmpty else { throw Failure.needsPassword }
            guard document.unlock(withPassword: password) else { throw Failure.wrongPassword }
        }

        let count = min(document.pageCount, maxPages)
        guard count > 0 else { throw Failure.unreadable }

        var images: [UIImage] = []
        for index in 0..<count {
            guard let page = document.page(at: index) else { continue }
            let bounds = page.bounds(for: .mediaBox)
            guard bounds.width > 0, bounds.height > 0 else { continue }
            let scale = min(1700 / bounds.width, 3)
            let size = CGSize(
                width: max(bounds.width * scale, 1),
                height: max(bounds.height * scale, 1)
            )
            images.append(page.thumbnail(of: size, for: .mediaBox))
        }
        guard !images.isEmpty else { throw Failure.unreadable }
        return images
    }
}
