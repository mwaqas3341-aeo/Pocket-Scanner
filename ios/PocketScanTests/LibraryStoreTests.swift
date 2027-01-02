import XCTest
@testable import PocketScan

/// The library, its files, and the rules that are easy to break: a label is never applied twice,
/// a folder is matched by name, a deleted scan takes its pages with it.
final class LibraryStoreTests: XCTestCase {

    private var root: URL!
    private var store: LibraryStore!

    override func setUp() async throws {
        root = FileManager.default.temporaryDirectory
            .appendingPathComponent("LibraryStoreTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        store = await LibraryStore(files: FileStore(root: root))
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: root)
    }

    private func image() -> UIImage {
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 40, height: 56), format: format)
            .image { context in
                UIColor.white.setFill()
                context.fill(CGRect(x: 0, y: 0, width: 40, height: 56))
            }
    }

    func testCreateDocumentWritesPagesAndThumbnails() async throws {
        let id = await store.createDocument(name: "March", images: [image(), image()], filter: .magic)
        let documentId = try XCTUnwrap(id)
        let document = try XCTUnwrap(await store.document(documentId))
        XCTAssertEqual(document.pageCount, 2)
        XCTAssertEqual(document.name, "March")

        let first = try XCTUnwrap(document.pages.first)
        XCTAssertTrue(
            FileManager.default.fileExists(atPath: store.files.pageURL(first.imageName).path),
            "the page image must be on disk"
        )
    }

    func testEmptyNameFallsBackToADatedName() async throws {
        let id = await store.createDocument(name: "   ", images: [image()], filter: .original)
        let document = try XCTUnwrap(await store.document(try XCTUnwrap(id)))
        XCTAssertTrue(document.name.hasPrefix("Scan — "))
    }

    func testLabelsAreDeduplicatedIgnoringCase() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        await store.addTag(documentId: id, tag: "Tax")
        await store.addTag(documentId: id, tag: "tax")
        let document = try XCTUnwrap(await store.document(id))
        XCTAssertEqual(document.tags, ["Tax"])
    }

    func testFolderIsMatchedByName() async throws {
        let first = await store.createFolder(name: "Invoices")
        let second = await store.createFolder(name: "invoices ")
        XCTAssertEqual(first, second, "the same folder, whatever the spacing and case")
        XCTAssertEqual(await store.folders.count, 1)
    }

    func testMovingIntoAFolderAndOutOfIt() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        let folderId = try XCTUnwrap(await store.createFolder(name: "Invoices"))
        await store.move(documentId: id, toFolder: folderId)
        XCTAssertEqual(await store.documents(inFolder: folderId).count, 1)
        await store.move(documentId: id, toFolder: nil)
        XCTAssertEqual(await store.documents(inFolder: nil).count, 1)
    }

    func testDeletingAFolderKeepsTheScans() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        let folderId = try XCTUnwrap(await store.createFolder(name: "Invoices"))
        await store.move(documentId: id, toFolder: folderId)
        await store.deleteFolder(id: folderId)
        XCTAssertEqual(await store.folders.count, 0)
        let document = try XCTUnwrap(await store.document(id))
        XCTAssertNil(document.folderId, "the scan goes back to the top level, it does not vanish")
    }

    func testTrashThenRestore() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        await store.moveToTrash(documentId: id)
        XCTAssertEqual(await store.activeDocuments.count, 0)
        XCTAssertEqual(await store.trashedDocuments.count, 1)
        await store.restoreFromTrash(documentId: id)
        XCTAssertEqual(await store.activeDocuments.count, 1)
    }

    func testDeletePermanentlyRemovesThePages() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        let document = try XCTUnwrap(await store.document(id))
        let page = try XCTUnwrap(document.pages.first)
        await store.moveToTrash(documentId: id)
        await store.deletePermanently(documentId: id)
        XCTAssertNil(await store.document(id))
        XCTAssertFalse(FileManager.default.fileExists(atPath: store.files.pageURL(page.imageName).path))
    }

    func testCorrectedTextIsSearchableAndDropsTheWordBoxes() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        let document = try XCTUnwrap(await store.document(id))
        let page = try XCTUnwrap(document.pages.first)

        await store.updatePageText(documentId: id, pageId: page.id, text: "corrected total 1284")
        let updated = try XCTUnwrap(await store.document(id)?.pages.first)
        XCTAssertEqual(updated.ocrText, "corrected total 1284")
        XCTAssertTrue(updated.isTextEdited)
        XCTAssertTrue(updated.ocrWords.isEmpty)
        XCTAssertEqual(await store.search("1284").count, 1)
    }

    func testSearchNamesThePageItFound() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "March", images: [image(), image()], filter: .original))
        let document = try XCTUnwrap(await store.document(id))
        let second = try XCTUnwrap(document.pages.last)
        await store.updatePageText(documentId: id, pageId: second.id, text: "invoice 1284 due")

        let hits = await store.search("1284")
        XCTAssertEqual(hits.first?.pageIndex, 1, "the hit must name page 2, not the scan")
    }

    func testTheLastPageCannotBeDeleted() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "A", images: [image()], filter: .original))
        let page = try XCTUnwrap(await store.document(id)?.pages.first)
        await store.deletePage(documentId: id, pageId: page.id)
        XCTAssertEqual(await store.document(id)?.pageCount, 1)
    }

    func testLibrarySurvivesARelaunch() async throws {
        let id = try XCTUnwrap(await store.createDocument(name: "March", images: [image()], filter: .magic))
        await store.addTag(documentId: id, tag: "tax")

        // A second store on the same folder is exactly what a relaunch looks like.
        let reopened = await LibraryStore(files: FileStore(root: root))
        let document = try XCTUnwrap(await reopened.document(id))
        XCTAssertEqual(document.name, "March")
        XCTAssertEqual(document.tags, ["tax"])
        XCTAssertEqual(document.pages.first?.filter, .magic)
    }
}
