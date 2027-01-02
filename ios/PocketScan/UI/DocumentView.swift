import SwiftUI

/// One scan: its pages, its labels, its folder — and the exports.
struct DocumentView: View {

    let documentId: String
    @ObservedObject var store: LibraryStore

    @State private var showingRename = false
    @State private var showingTagPrompt = false
    @State private var showingPasswordPrompt = false
    @State private var passwordText = ""
    @State private var shareItems: [Any]?
    @State private var showingShare = false
    @State private var isExporting = false
    @State private var openPage: ScanPage?
    @State private var errorMessage: String?
    @State private var showingDeletePage = false
    @State private var pageToDelete: ScanPage?

    private var document: ScanDocument? { store.document(documentId) }

    var body: some View {
        Group {
            if let document = document {
                content(document)
            } else {
                ContentUnavailableView("This scan is gone", systemImage: "trash")
            }
        }
        .navigationTitle(document?.name ?? "Scan")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { toolbar }
        .sheet(isPresented: $showingRename) {
            TextPromptSheet(
                title: "Rename scan",
                placeholder: "Name",
                initialValue: document?.name ?? ""
            ) { name in
                store.rename(documentId: documentId, to: name)
            }
        }
        .sheet(isPresented: $showingTagPrompt) {
            TextPromptSheet(
                title: "Add label",
                message: "Up to 12 labels, 24 characters each.",
                placeholder: "Label",
                confirmLabel: "Add"
            ) { tag in
                store.addTag(documentId: documentId, tag: tag)
            }
        }
        .sheet(isPresented: $showingShare) {
            if let items = shareItems {
                ShareSheet(items: items)
            }
        }
        .sheet(item: $openPage) { page in
            PageView(
                documentId: documentId,
                page: page,
                store: store,
                onDelete: {
                    pageToDelete = page
                    openPage = nil
                    showingDeletePage = true
                }
            )
        }
        .alert("Delete this page?", isPresented: $showingDeletePage) {
            Button("Delete", role: .destructive) {
                if let page = pageToDelete {
                    store.deletePage(documentId: documentId, pageId: page.id)
                }
                pageToDelete = nil
            }
            Button("Cancel", role: .cancel) { pageToDelete = nil }
        } message: {
            Text("The page image is removed from this scan. This cannot be undone.")
        }
        .alert(
            "Error",
            isPresented: Binding(
                get: { errorMessage != nil },
                set: { if !$0 { errorMessage = nil } }
            )
        ) {
            Button("OK") { errorMessage = nil }
        } message: {
            Text(errorMessage ?? "")
        }
        .sheet(isPresented: $showingPasswordPrompt) {
            PasswordExportSheet { password in
                showingPasswordPrompt = false
                export(password: password)
            }
        }
    }

    // MARK: - Content

    private func content(_ document: ScanDocument) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if !document.tags.isEmpty || document.folderId != nil {
                    VStack(alignment: .leading, spacing: 8) {
                        if !document.tags.isEmpty {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(document.tags, id: \.self) { tag in
                                        TagChip(
                                            tag: tag,
                                            onTap: {},
                                            onRemove: {
                                                store.removeTag(documentId: documentId, tag: tag)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        if let folder = store.folder(document.folderId) {
                            Label(folder.name, systemImage: "folder")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding(.horizontal, 16)
                }

                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: 108), spacing: 10)],
                    spacing: 12
                ) {
                    ForEach(document.pages.sorted(by: { $0.position < $1.position })) { page in
                        Button {
                            openPage = page
                        } label: {
                            VStack(spacing: 4) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 8)
                                        .fill(Color(.secondarySystemBackground))
                                    if let image = store.pageThumbnail(page) {
                                        Image(uiImage: image)
                                            .resizable()
                                            .scaledToFit()
                                            .padding(3)
                                    }
                                    if store.ocrInProgress.contains(page.id) {
                                        ProgressView()
                                            .padding(6)
                                            .background(.ultraThinMaterial, in: Circle())
                                    }
                                }
                                .aspectRatio(0.72, contentMode: .fit)
                                Text("Page \(page.position + 1)")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)

                exportSection(document)
            }
            .padding(.vertical, 12)
        }
        .overlay {
            if isExporting {
                ProgressView("Building the file…")
                    .padding(18)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
            }
        }
    }

    private func exportSection(_ document: ScanDocument) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(
                title: "Export",
                subtitle: document.pages.allSatisfy { !$0.ocrText.isEmpty } ? "text ready" : nil
            )
            VStack(spacing: 8) {
                exportRow("Searchable PDF", detail: "Looks like the scan, text is selectable", icon: "doc.richtext") {
                    export(password: nil)
                }
                exportRow("PDF with a password", detail: "Lock the file you share", icon: "lock.doc") {
                    showingPasswordPrompt = true
                }
                exportRow("Images + text", detail: "JPG per page and a .txt", icon: "photo.stack") {
                    exportImages(document)
                }
                exportRow("Copy text", detail: "All recognised text to the clipboard", icon: "doc.on.doc") {
                    UIPasteboard.general.string = document.searchableText
                }
            }
            .padding(.horizontal, 16)
        }
    }

    private func exportRow(
        _ title: String,
        detail: String,
        icon: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .frame(width: 26)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.subheadline.weight(.medium))
                    Text(detail).font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "square.and.arrow.up")
                    .foregroundStyle(.secondary)
            }
            .padding(12)
            .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .disabled(isExporting)
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            Menu {
                Button { showingRename = true } label: {
                    Label("Rename", systemImage: "pencil")
                }
                Button { showingTagPrompt = true } label: {
                    Label("Add label", systemImage: "tag")
                }
                Menu {
                    Button("None") { store.move(documentId: documentId, toFolder: nil) }
                    ForEach(store.folders) { folder in
                        Button(folder.name) {
                            store.move(documentId: documentId, toFolder: folder.id)
                        }
                    }
                } label: {
                    Label("Move to folder", systemImage: "folder")
                }
                Divider()
                Button {
                    store.recogniseInBackground(documentId: documentId)
                } label: {
                    Label("Read the pages again", systemImage: "text.viewfinder")
                }
                Divider()
                Button(role: .destructive) {
                    store.moveToTrash(documentId: documentId)
                } label: {
                    Label("Move to bin", systemImage: "trash")
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
        }
    }

    // MARK: - Exporting

    private func imagesById() -> [String: UIImage] {
        guard let document = document else { return [:] }
        var images: [String: UIImage] = [:]
        for page in document.pages {
            if let image = store.pageImage(page) { images[page.id] = image }
        }
        return images
    }

    private func export(password: String?) {
        guard let document = document else { return }
        isExporting = true
        let images = imagesById()
        let files = store.files
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let url = files.exportURL(named: document.name, extension: "pdf")
                try PdfExporter.makePDF(
                    document: document,
                    images: images,
                    quality: .best,
                    searchable: true,
                    to: url
                )
                var finalURL = url
                if let password = password, !password.trimmingCharacters(in: .whitespaces).isEmpty {
                    let locked = files.exportURL(named: document.name + " (locked)", extension: "pdf")
                    finalURL = try PdfExporter.protect(pdfAt: url, password: password, to: locked)
                }
                let result = finalURL
                DispatchQueue.main.async {
                    isExporting = false
                    shareItems = [result]
                    showingShare = true
                }
            } catch {
                DispatchQueue.main.async {
                    isExporting = false
                    errorMessage = error.localizedDescription
                }
            }
        }
    }

    private func exportImages(_ document: ScanDocument) {
        isExporting = true
        let images = imagesById()
        let files = store.files
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let folder = files.exportsURL.appendingPathComponent(document.name, isDirectory: true)
                let written = try PdfExporter.writeImages(
                    document: document,
                    images: images,
                    to: folder,
                    quality: 0.85
                )
                DispatchQueue.main.async {
                    isExporting = false
                    shareItems = written
                    showingShare = true
                }
            } catch {
                DispatchQueue.main.async {
                    isExporting = false
                    errorMessage = error.localizedDescription
                }
            }
        }
    }
}

/// Full-screen page, with the recognised text underneath and editable.
struct PageView: View {

    let documentId: String
    let page: ScanPage
    @ObservedObject var store: LibraryStore
    let onDelete: () -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var text: String = ""
    @State private var editing = false

    private var livePage: ScanPage {
        store.document(documentId)?.pages.first { $0.id == page.id } ?? page
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if let image = store.pageImage(livePage) {
                        Image(uiImage: image)
                            .resizable()
                            .scaledToFit()
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                            .padding(.horizontal, 12)
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Recognised text")
                                .font(.headline)
                            Spacer()
                            if livePage.isTextEdited {
                                Text("edited")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        if editing {
                            TextEditor(text: $text)
                                .frame(minHeight: 180)
                                .font(.callout)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 8)
                                        .stroke(Color(.separator))
                                )
                        } else if livePage.ocrText.isEmpty {
                            Text("No text on this page yet.")
                                .font(.callout)
                                .foregroundStyle(.secondary)
                        } else {
                            Text(livePage.ocrText)
                                .font(.callout)
                        }
                    }
                    .padding(.horizontal, 16)
                }
                .padding(.vertical, 12)
            }
            .navigationTitle("Page \(livePage.position + 1)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Done") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        if editing {
                            Button("Save the text") {
                                store.updatePageText(
                                    documentId: documentId,
                                    pageId: page.id,
                                    text: text
                                )
                                editing = false
                            }
                        } else {
                            Button {
                                text = livePage.ocrText
                                editing = true
                            } label: {
                                Label("Correct the text", systemImage: "pencil")
                            }
                        }
                        Button {
                            store.recognisePage(documentId: documentId, pageId: page.id)
                        } label: {
                            Label("Read the page again", systemImage: "text.viewfinder")
                        }
                        Button {
                            UIPasteboard.general.string = livePage.ocrText
                        } label: {
                            Label("Copy the text", systemImage: "doc.on.doc")
                        }
                        Divider()
                        Button(role: .destructive, action: onDelete) {
                            Label("Delete page", systemImage: "trash")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                }
            }
        }
    }
}

/// Password for a locked export: typed twice, never stored.
struct PasswordExportSheet: View {
    let onLock: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var first = ""
    @State private var second = ""

    private var matches: Bool { !first.isEmpty && first == second }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("The file asks for this password when it is opened. It is not stored anywhere — if it is lost, the file cannot be opened.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                Section {
                    TextField("Password", text: $first)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("Type it again", text: $second)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    if !second.isEmpty && !matches {
                        Text("The two passwords are different.")
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("Lock the PDF")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lock and share") {
                        onLock(first)
                        dismiss()
                    }
                    .disabled(!matches)
                }
            }
        }
        .presentationDetents([.medium])
    }
}
