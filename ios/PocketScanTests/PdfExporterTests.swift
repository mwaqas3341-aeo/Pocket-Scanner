import PDFKit
import XCTest
@testable import PocketScan

/// The two claims the export makes, tested on the real files:
/// the text really is extractable from the searchable PDF, and the password really does lock it.
final class PdfExporterTests: XCTestCase {

    private var folder: URL!

    override func setUpWithError() throws {
        folder = FileManager.default.temporaryDirectory
            .appendingPathComponent("PdfExporterTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: folder)
    }

    private func testImage(_ size: CGSize = CGSize(width: 600, height: 800)) -> UIImage {
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            UIColor.black.setFill()
            context.fill(CGRect(x: 60, y: 80, width: 300, height: 24))
        }
    }

    private func document(words: [OCRWord], edited: Bool = false, text: String) -> (ScanDocument, [String: UIImage]) {
        let page = ScanPage(
            id: "page-1",
            position: 0,
            imageName: "page-1.jpg",
            filter: .magic,
            ocrText: text,
            isTextEdited: edited,
            ocrWords: words
        )
        let scan = ScanDocument(id: "doc-1", name: "Invoice March", pages: [page])
        return (scan, ["page-1": testImage()])
    }

    func testSearchablePdfCarriesTheWords() throws {
        let words = [
            OCRWord(text: "INVOICE", x: 0.1, y: 0.9, width: 0.2, height: 0.03),
            OCRWord(text: "TOTAL", x: 0.1, y: 0.8, width: 0.15, height: 0.03),
            OCRWord(text: "1284", x: 0.3, y: 0.8, width: 0.1, height: 0.03)
        ]
        let (scan, images) = document(words: words, text: "INVOICE\nTOTAL 1284")
        let url = folder.appendingPathComponent("searchable.pdf")
        try PdfExporter.makePDF(
            document: scan,
            images: images,
            quality: .best,
            searchable: true,
            to: url
        )

        let pdf = try XCTUnwrap(PDFDocument(url: url))
        XCTAssertEqual(pdf.pageCount, 1)
        let text = try XCTUnwrap(pdf.string).uppercased()
        XCTAssertTrue(text.contains("INVOICE"), "the word must be extractable, got: \(text)")
        XCTAssertTrue(text.contains("1284"))
    }

    func testPlainPdfHasNoTextLayer() throws {
        let words = [OCRWord(text: "SECRET", x: 0.1, y: 0.9, width: 0.2, height: 0.03)]
        let (scan, images) = document(words: words, text: "SECRET")
        let url = folder.appendingPathComponent("plain.pdf")
        try PdfExporter.makePDF(
            document: scan,
            images: images,
            quality: .good,
            searchable: false,
            to: url
        )
        let pdf = try XCTUnwrap(PDFDocument(url: url))
        XCTAssertFalse((pdf.string ?? "").uppercased().contains("SECRET"))
    }

    func testEditedTextIsSearchableAsLines() throws {
        // A corrected page has no word boxes left; the text still has to be findable.
        let (scan, images) = document(words: [], edited: true, text: "CORRECTED TOTAL 1284")
        let url = folder.appendingPathComponent("edited.pdf")
        try PdfExporter.makePDF(
            document: scan,
            images: images,
            quality: .best,
            searchable: true,
            to: url
        )
        let pdf = try XCTUnwrap(PDFDocument(url: url))
        XCTAssertTrue((pdf.string ?? "").uppercased().contains("1284"))
    }

    func testPasswordLockKeepsTheTextAndNeedsThePassword() throws {
        let words = [OCRWord(text: "BANK", x: 0.1, y: 0.9, width: 0.2, height: 0.03)]
        let (scan, images) = document(words: words, text: "BANK")
        let open = folder.appendingPathComponent("open.pdf")
        try PdfExporter.makePDF(
            document: scan,
            images: images,
            quality: .best,
            searchable: true,
            to: open
        )

        let locked = folder.appendingPathComponent("locked.pdf")
        try PdfExporter.protect(pdfAt: open, password: "hunter2", to: locked)

        let lockedPDF = try XCTUnwrap(PDFDocument(url: locked))
        XCTAssertTrue(lockedPDF.isLocked, "the file must ask for a password")
        XCTAssertTrue(lockedPDF.unlock(withPassword: "hunter2"), "the right password opens it")
        XCTAssertTrue((lockedPDF.string ?? "").uppercased().contains("BANK"))
    }

    func testWrongPasswordDoesNotOpenTheFile() throws {
        let (scan, images) = document(words: [], text: "BANK")
        let open = folder.appendingPathComponent("open2.pdf")
        try PdfExporter.makePDF(document: scan, images: images, quality: .good, searchable: true, to: open)
        let locked = folder.appendingPathComponent("locked2.pdf")
        try PdfExporter.protect(pdfAt: open, password: "right", to: locked)

        let lockedPDF = try XCTUnwrap(PDFDocument(url: locked))
        XCTAssertFalse(lockedPDF.unlock(withPassword: "wrong"))
    }

    func testEmptyDocumentThrowsInsteadOfWritingASilentBlank() {
        let scan = ScanDocument(name: "Nothing")
        let url = folder.appendingPathComponent("empty.pdf")
        XCTAssertThrowsError(
            try PdfExporter.makePDF(
                document: scan,
                images: [:],
                quality: .good,
                searchable: true,
                to: url
            )
        )
    }
}
