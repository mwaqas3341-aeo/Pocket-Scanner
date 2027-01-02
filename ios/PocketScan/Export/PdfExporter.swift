import PDFKit
import UIKit

/// Builds the PDFs: a searchable one, an ordinary one, and a password-protected one.
///
/// The searchable PDF is the important one. It looks exactly like the scan — the page image is
/// drawn full-bleed on an A4 sheet — but every recognised word is drawn again on top of itself in
/// **clear** ink at its own position. A clear glyph is still a glyph: the text operators go into
/// the content stream, so ⌘F, Preview, Acrobat, Chrome, Files and Google Drive all find the words
/// and select them, and nothing is visible that was not already in the image.
enum PdfExporter {

    enum Quality: String, CaseIterable, Identifiable {
        case good
        case best
        case excellent

        var id: String { rawValue }

        var label: String {
            switch self {
            case .good: return "Good"
            case .best: return "Best"
            case .excellent: return "Excellent"
            }
        }

        var hint: String {
            switch self {
            case .good: return "Smallest file"
            case .best: return "Recommended"
            case .excellent: return "Largest file"
            }
        }

        /// JPEG compression used when the page is embedded.
        var compression: CGFloat {
            switch self {
            case .good: return 0.7
            case .best: return 0.85
            case .excellent: return 0.95
            }
        }
    }

    /// A4 at 72 dpi: 595 × 842 points. The scan is fitted inside with its aspect ratio kept.
    static let a4 = CGSize(width: 595, height: 842)

    enum ExportError: LocalizedError {
        case noPages
        case couldNotWrite

        var errorDescription: String? {
            switch self {
            case .noPages: return "This scan has no pages yet."
            case .couldNotWrite: return "The PDF could not be written. Check the space left on this iPhone."
            }
        }
    }

    /// Builds the PDF and returns the file it wrote.
    ///
    /// - Parameter images: page id → image, so the caller decides whether it is re-reading files
    ///   or reusing what is already on screen.
    static func makePDF(
        document: ScanDocument,
        images: [String: UIImage],
        quality: Quality,
        searchable: Bool,
        to url: URL
    ) throws {
        let pages = document.pages.sorted { $0.position < $1.position }
        guard !pages.isEmpty else { throw ExportError.noPages }

        let format = UIGraphicsPDFRendererFormat()
        format.documentInfo = [
            kCGPDFContextTitle as String: document.name,
            kCGPDFContextCreator as String: "PocketScan",
            kCGPDFContextAuthor as String: "PocketScan"
        ]
        let renderer = UIGraphicsPDFRenderer(bounds: CGRect(origin: .zero, size: a4), format: format)

        let data = renderer.pdfData { context in
            for page in pages {
                context.beginPage()
                draw(page: page, image: images[page.id], searchable: searchable)
            }
        }

        do {
            try data.write(to: url, options: .atomic)
        } catch {
            throw ExportError.couldNotWrite
        }
    }

    /// Puts a password on a PDF.
    ///
    /// PDFKit does the encryption; the text layer survives because the document is simply
    /// re-written with a key, not re-rendered. The user password is what the recipient types;
    /// the owner password (with a suffix) is what stops casual editing.
    @discardableResult
    static func protect(pdfAt source: URL, password: String, to target: URL) throws -> URL {
        let trimmed = password.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw ExportError.couldNotWrite }
        guard let document = PDFDocument(url: source) else { throw ExportError.couldNotWrite }

        let options: [PDFDocumentWriteOption: Any] = [
            .userPasswordOption: trimmed,
            .ownerPasswordOption: trimmed + "#owner"
        ]
        guard document.write(to: target, withOptions: options) else {
            throw ExportError.couldNotWrite
        }
        return target
    }

    /// One JPG per page plus a `.txt` of its text — the "images + text" export, which keeps the
    /// pages searchable once they leave the app (gallery, Files, Spotlight, Drive).
    static func writeImages(
        document: ScanDocument,
        images: [String: UIImage],
        to directory: URL,
        quality: CGFloat
    ) throws -> [URL] {
        let pages = document.pages.sorted { $0.position < $1.position }
        guard !pages.isEmpty else { throw ExportError.noPages }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)

        var written: [URL] = []
        for page in pages {
            guard let image = images[page.id] else { continue }
            let base = "\(document.name) \(page.position + 1)"
            let jpg = directory.appendingPathComponent("\(base).jpg")
            if let data = image.jpegData(compressionQuality: quality) {
                try? data.write(to: jpg, options: .atomic)
                written.append(jpg)
            }
            if !page.ocrText.isEmpty {
                let txt = directory.appendingPathComponent("\(base).txt")
                try? page.ocrText.write(to: txt, atomically: true, encoding: .utf8)
                written.append(txt)
            }
        }
        let wholeText = pages.map { $0.ocrText }.joined(separator: "\n\n")
        if !wholeText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let txt = directory.appendingPathComponent("\(document.name).txt")
            try? wholeText.write(to: txt, atomically: true, encoding: .utf8)
            written.append(txt)
        }
        return written
    }

    // MARK: - Drawing

    private static func draw(page: ScanPage, image: UIImage?, searchable: Bool) {
        let pageRect = CGRect(origin: .zero, size: a4)
        UIColor.white.setFill()
        UIRectFill(pageRect)

        var imageRect = pageRect
        if let image = image {
            let scale = min(a4.width / image.size.width, a4.height / image.size.height)
            let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
            imageRect = CGRect(
                x: (a4.width - size.width) / 2,
                y: (a4.height - size.height) / 2,
                width: size.width,
                height: size.height
            )
            image.draw(in: imageRect)
        }

        guard searchable else { return }

        if !page.ocrWords.isEmpty {
            drawWordLayer(page: page, imageRect: imageRect)
        } else if !page.ocrText.isEmpty {
            // Corrected text, or a page recognised before word boxes existed: laid out as
            // invisible wrapped lines. Less precise than word boxes and still fully searchable.
            drawLineLayer(text: page.ocrText, in: imageRect)
        }
    }

    /// Each word drawn clear, exactly where it sits on the page image.
    private static func drawWordLayer(page: ScanPage, imageRect: CGRect) {
        for word in page.ocrWords {
            // Vision: origin bottom-left, y up. UIKit drawing: origin top-left, y down.
            let x = imageRect.minX + CGFloat(word.x) * imageRect.width
            let width = CGFloat(word.width) * imageRect.width
            let height = CGFloat(word.height) * imageRect.height
            let y = imageRect.minY + (1 - CGFloat(word.y) - CGFloat(word.height)) * imageRect.height
            guard width > 0.5, height > 0.5 else { continue }

            let attributes: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: max(height * 0.8, 1)),
                .foregroundColor: UIColor.clear
            ]
            (word.text as NSString).draw(
                in: CGRect(x: x, y: y, width: max(width, 1), height: max(height * 1.5, 1)),
                withAttributes: attributes
            )
        }
    }

    /// The whole page's text as invisible lines inside the page area.
    private static func drawLineLayer(text: String, in rect: CGRect) {
        let style = NSMutableParagraphStyle()
        style.lineBreakMode = .byWordWrapping
        let fontSize: CGFloat = 6
        let attributes: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: fontSize),
            .foregroundColor: UIColor.clear,
            .paragraphStyle: style
        ]
        let width = max(rect.width, 1)
        var y = rect.minY
        for line in text.components(separatedBy: .newlines) where !line.trimmingCharacters(in: .whitespaces).isEmpty {
            guard y < rect.maxY else { break }
            let height = ceil(fontSize * 1.6)
            (line as NSString).draw(
                in: CGRect(x: rect.minX, y: y, width: width, height: height),
                withAttributes: attributes
            )
            y += height
        }
    }
}
