import Combine
import UIKit

/// The library: scans, folders, trash, search, OCR and the file writes that go with them.
///
/// One observable object owns the whole library because every screen shows the same thing from a
/// different angle — the home grid, a folder, a search result, the document screen. A second
/// source of truth would mean the home screen and the document screen disagreeing about a name
/// three taps apart.
@MainActor
final class LibraryStore: ObservableObject {

    @Published private(set) var library = Library()

    let files: FileStore

    /// Which page is currently being recognised, for the "reading the page" indicator.
    @Published private(set) var ocrInProgress: Set<String> = []

    init(files: FileStore = FileStore()) {
        self.files = files
        library = files.loadLibrary()
        seedFromFilesIfNeeded()
    }

    // MARK: - Reading

    var activeDocuments: [ScanDocument] {
        library.documents
            .filter { !library.isTrashed($0.id) }
            .sorted { $0.updatedAt > $1.updatedAt }
    }

    var trashedDocuments: [ScanDocument] {
        library.documents
            .filter { library.isTrashed($0.id) }
            .sorted {
                (library.trashedAt[$0.id] ?? .distantPast) > (library.trashedAt[$1.id] ?? .distantPast)
            }
    }

    var folders: [ScanFolder] { library.folders.sorted { $0.sortOrder < $1.sortOrder } }

    var allTags: [String] { TagCodec.merge(activeDocuments.map { $0.tags }) }

    func document(_ id: String) -> ScanDocument? {
        library.documents.first { $0.id == id }
    }

    func folder(_ id: String?) -> ScanFolder? {
        guard let id = id else { return nil }
        return library.folders.first { $0.id == id }
    }

    func documents(inFolder folderId: String?) -> [ScanDocument] {
        activeDocuments.filter { $0.folderId == folderId }
    }

    func pageImage(_ page: ScanPage) -> UIImage? { files.pageImage(page.imageName) }

    func pageThumbnail(_ page: ScanPage) -> UIImage? { files.thumbImage(page.imageName) }

    func thumbnail(for document: ScanDocument) -> UIImage? {
        guard let first = document.pages.sorted(by: { $0.position < $1.position }).first else {
            return nil
        }
        return pageThumbnail(first)
    }

    /// Search across names, labels and the recognised text of every page. A hit names the page it
    /// was found on — "page 3", not "somewhere in this scan".
    func search(_ query: String) -> [SearchHit] {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !needle.isEmpty else { return [] }
        var hits: [SearchHit] = []
        for document in activeDocuments {
            if document.name.lowercased().contains(needle) {
                hits.append(SearchHit(document: document, detail: "name", pageIndex: nil))
                continue
            }
            if document.tags.contains(where: { $0.lowercased().contains(needle) }) {
                hits.append(SearchHit(document: document, detail: "label", pageIndex: nil))
                continue
            }
            if let hit = document.firstHit(for: needle) {
                hits.append(
                    SearchHit(
                        document: document,
                        detail: hit.snippet,
                        pageIndex: hit.page.position
                    )
                )
            }
        }
        return hits
    }

    struct SearchHit: Identifiable, Hashable {
        var document: ScanDocument
        var detail: String
        var pageIndex: Int?
        var id: String { document.id }
    }

    // MARK: - Creating

    /// Creates a scan from freshly captured or imported images.
    ///
    /// The filter is applied once, here, and the *filtered* image is what is stored — so the app
    /// never has to re-render a page to show it, and an export is a file copy rather than a
    /// second rendering pass.
    func createDocument(name: String, images: [UIImage], filter: ScanFilter) -> String? {
        guard !images.isEmpty else { return nil }
        var pages: [ScanPage] = []
        for (index, image) in images.enumerated() {
            let pageId = UUID().uuidString
            let filtered = ImagePipeline.apply(filter, to: image)
            let fileName = "\(pageId).jpg"
            guard files.writePage(filtered, name: fileName) != nil else { continue }
            files.writeThumb(filtered, name: fileName)
            pages.append(
                ScanPage(
                    id: pageId,
                    position: index,
                    imageName: fileName,
                    filter: filter
                )
            )
        }
        guard !pages.isEmpty else { return nil }

        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let document = ScanDocument(
            name: trimmed.isEmpty ? Self.defaultName() : trimmed,
            pages: pages
        )
        library.documents.append(document)
        save()
        recogniseInBackground(documentId: document.id)
        return document.id
    }

    /// Adds pages to an existing scan, keeping the pages already there.
    func appendPages(documentId: String, images: [UIImage], filter: ScanFilter) {
        guard let index = library.documents.firstIndex(where: { $0.id == documentId }) else {
            return
        }
        var nextPosition = (library.documents[index].pages.map { $0.position }.max() ?? -1) + 1
        for image in images {
            let pageId = UUID().uuidString
            let filtered = ImagePipeline.apply(filter, to: image)
            let fileName = "\(pageId).jpg"
            guard files.writePage(filtered, name: fileName) != nil else { continue }
            files.writeThumb(filtered, name: fileName)
            library.documents[index].pages.append(
                ScanPage(
                    id: pageId,
                    position: nextPosition,
                    imageName: fileName,
                    filter: filter
                )
            )
            nextPosition += 1
        }
        library.documents[index].updatedAt = Date()
        save()
        recogniseInBackground(documentId: documentId)
    }

    /// Removes a page. The last page cannot go: a scan with no pages is a row that cannot be
    /// opened, and "delete this scan" is a different action that already exists.
    func deletePage(documentId: String, pageId: String) {
        guard let dIndex = library.documents.firstIndex(where: { $0.id == documentId }) else { return }
        guard library.documents[dIndex].pages.count > 1 else { return }
        guard let page = library.documents[dIndex].pages.first(where: { $0.id == pageId }) else { return }
        library.documents[dIndex].pages.removeAll { $0.id == pageId }
        files.deletePage(page.imageName)
        renumber(documentIndex: dIndex)
        library.documents[dIndex].updatedAt = Date()
        save()
    }

    /// Applies a different look to a page, and re-reads its text because the image changed.
    func setFilter(documentId: String, pageId: String, filter: ScanFilter) {
        guard let dIndex = library.documents.firstIndex(where: { $0.id == documentId }),
              let pIndex = library.documents[dIndex].pages.firstIndex(where: { $0.id == pageId })
        else { return }
        let page = library.documents[dIndex].pages[pIndex]
        guard page.filter != filter else { return }

        // The stored image is already filtered, so the page is re-derived from it by applying the
        // new look to the *current* image. Re-filtering an already filtered page compounds the
        // levels, which is why filters that overshoot (B&W 2) are applied last and never stacked.
        guard let current = files.pageImage(page.imageName) else { return }
        let updated = ImagePipeline.apply(filter, to: current)
        files.writePage(updated, name: page.imageName)
        files.writeThumb(updated, name: page.imageName)

        library.documents[dIndex].pages[pIndex].filter = filter
        library.documents[dIndex].pages[pIndex].ocrText = ""
        library.documents[dIndex].pages[pIndex].ocrWords = []
        library.documents[dIndex].pages[pIndex].isTextEdited = false
        library.documents[dIndex].updatedAt = Date()
        save()
        recognisePage(documentId: documentId, pageId: pageId)
    }

    // MARK: - Editing

    func rename(documentId: String, to name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let index = library.documents.firstIndex(where: { $0.id == documentId })
        else { return }
        library.documents[index].name = trimmed
        library.documents[index].updatedAt = Date()
        save()
    }

    func addTag(documentId: String, tag: String) {
        guard let index = library.documents.firstIndex(where: { $0.id == documentId }) else { return }
        let updated = TagCodec.add(library.documents[index].tags, tag)
        guard updated != library.documents[index].tags else { return }
        library.documents[index].tags = updated
        library.documents[index].updatedAt = Date()
        save()
    }

    func removeTag(documentId: String, tag: String) {
        guard let index = library.documents.firstIndex(where: { $0.id == documentId }) else { return }
        library.documents[index].tags = TagCodec.remove(library.documents[index].tags, tag)
        library.documents[index].updatedAt = Date()
        save()
    }

    func move(documentId: String, toFolder folderId: String?) {
        guard let index = library.documents.firstIndex(where: { $0.id == documentId }) else { return }
        library.documents[index].folderId = folderId
        library.documents[index].updatedAt = Date()
        save()
    }

    @discardableResult
    func createFolder(name: String) -> String? {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        // Matched ignoring case: "Invoices" and "invoices" are the same folder to a person, and a
        // restore should not produce two of them.
        if let existing = library.folders.first(where: {
            $0.name.lowercased() == trimmed.lowercased()
        }) {
            return existing.id
        }
        let sortOrder = (library.folders.map { $0.sortOrder }.max() ?? 0) + 1
        let folder = ScanFolder(name: trimmed, sortOrder: sortOrder)
        library.folders.append(folder)
        save()
        return folder.id
    }

    func renameFolder(id: String, to name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let index = library.folders.firstIndex(where: { $0.id == id })
        else { return }
        library.folders[index].name = trimmed
        save()
    }

    /// Deletes the folder, not the scans: they go back to the top level rather than vanishing.
    func deleteFolder(id: String) {
        library.folders.removeAll { $0.id == id }
        for index in library.documents.indices where library.documents[index].folderId == id {
            library.documents[index].folderId = nil
        }
        save()
    }

    func moveToTrash(documentId: String) {
        library.trashedAt[documentId] = Date()
        save()
    }

    func restoreFromTrash(documentId: String) {
        library.trashedAt.removeValue(forKey: documentId)
        save()
    }

    /// Gone for good: the row, the pages and the thumbnails.
    func deletePermanently(documentId: String) {
        guard let document = document(documentId) else { return }
        for page in document.pages { files.deletePage(page.imageName) }
        library.documents.removeAll { $0.id == documentId }
        library.trashedAt.removeValue(forKey: documentId)
        save()
    }

    func emptyTrash() {
        for document in trashedDocuments { deletePermanently(documentId: document.id) }
    }

    // MARK: - Text

    /// Saves a correction to a page's text.
    ///
    /// An edit is not a scratchpad: the page's own text is replaced, the scan's searchable text
    /// follows immediately, and the word boxes are dropped because they no longer describe these
    /// words — the searchable PDF then lays the corrected text out as lines instead.
    func updatePageText(documentId: String, pageId: String, text: String) {
        guard let dIndex = library.documents.firstIndex(where: { $0.id == documentId }),
              let pIndex = library.documents[dIndex].pages.firstIndex(where: { $0.id == pageId })
        else { return }
        library.documents[dIndex].pages[pIndex].ocrText = text
        library.documents[dIndex].pages[pIndex].isTextEdited = true
        library.documents[dIndex].pages[pIndex].ocrWords = []
        library.documents[dIndex].updatedAt = Date()
        save()
    }

    func recogniseInBackground(documentId: String) {
        guard let document = document(documentId) else { return }
        for page in document.pages where page.ocrText.isEmpty {
            recognisePage(documentId: documentId, pageId: page.id)
        }
    }

    /// Re-reads one page. Deliberately throws the current text away: this is the "start over"
    /// button, and asking for confirmation on a button that says "read again" is noise.
    func recognisePage(documentId: String, pageId: String, languages: [String] = []) {
        guard let document = document(documentId),
              let page = document.pages.first(where: { $0.id == pageId }),
              let image = files.pageImage(page.imageName)
        else { return }
        ocrInProgress.insert(pageId)

        DispatchQueue.global(qos: .userInitiated).async {
            let result = TextRecognizer.recognise(image, languages: languages)
            DispatchQueue.main.async { [weak self] in
                guard let self = self else { return }
                self.ocrInProgress.remove(pageId)
                guard let dIndex = self.library.documents.firstIndex(where: { $0.id == documentId }),
                      let pIndex = self.library.documents[dIndex].pages.firstIndex(where: { $0.id == pageId }),
                      !self.library.documents[dIndex].pages[pIndex].isTextEdited
                else { return }
                self.library.documents[dIndex].pages[pIndex].ocrText = result.text
                self.library.documents[dIndex].pages[pIndex].ocrWords = result.words
                self.files.saveLibrary(self.library)
            }
        }
    }

    // MARK: - Housekeeping

    private func renumber(documentIndex: Int) {
        let sorted = library.documents[documentIndex].pages.sorted { $0.position < $1.position }
        library.documents[documentIndex].pages = sorted.enumerated().map { index, page in
            var page = page
            page.position = index
            return page
        }
    }

    private func save() {
        files.saveLibrary(library)
    }

    /// A library that is empty but has page files on disk means `library.json` was lost (or the
    /// app was reinstalled over its container). Rather than showing an empty home screen while
    /// somebody's scans sit on disk, the pages are adopted into one scan so they can be recovered.
    private func seedFromFilesIfNeeded() {
        guard library.documents.isEmpty else { return }
        let contents = (try? FileManager.default.contentsOfDirectory(
            at: files.pagesURL,
            includingPropertiesForKeys: nil
        )) ?? []
        let jpegs = contents.filter { $0.pathExtension.lowercased() == "jpg" }.sorted {
            $0.lastPathComponent < $1.lastPathComponent
        }
        guard !jpegs.isEmpty else { return }

        let pages = jpegs.enumerated().map { index, url in
            ScanPage(
                position: index,
                imageName: url.lastPathComponent,
                filter: .original
            )
        }
        library.documents.append(
            ScanDocument(name: "Recovered scan", createdAt: Date(), pages: pages)
        )
        save()
        recogniseInBackground(documentId: library.documents[0].id)
    }

    /// "Scan — 30 Dec 2026", the name a scan gets when the field is left empty.
    static func defaultName(date: Date = Date()) -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = "d MMM yyyy"
        return "Scan — \(formatter.string(from: date))"
    }

    /// How many scans mention a label — the count shown beside each chip.
    func count(tag: String) -> Int {
        activeDocuments.filter { document in
            document.tags.contains { $0.lowercased() == tag.lowercased() }
        }.count
    }
}
