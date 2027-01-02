import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// The home screen: every scan, the folders, the labels, and the one button that matters.
struct HomeView: View {

    @EnvironmentObject private var store: LibraryStore
    @ObservedObject var updates: UpdateChecker

    @State private var searchText = ""
    @State private var selectedFolder: String?
    @State private var selectedTag: String?
    @State private var showingScanner = false
    @State private var showingSettings = false
    @State private var showingTrash = false
    @State private var showingNewFolder = false
    @State private var pickedPhotos: [PhotosPickerItem] = []
    @State private var capturedImages: [UIImage] = []
    @State private var showingReview = false
    @State private var showingPDFPicker = false
    @State private var pdfPasswordPrompt = false
    @State private var pdfPassword = ""
    @State private var pdfURL: URL?
    @State private var pdfError: String?
    @State private var importBusy = false

    private var documents: [ScanDocument] {
        var list = store.documents(inFolder: selectedFolder)
        if let tag = selectedTag {
            list = list.filter { document in
                document.tags.contains { $0.lowercased() == tag.lowercased() }
            }
        }
        return list
    }

    private var hits: [LibraryStore.SearchHit] { store.search(searchText) }

    private var isSearching: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Group {
                if isSearching {
                    searchResults
                } else if documents.isEmpty {
                    emptyState
                } else {
                    libraryGrid
                }
            }
            .navigationTitle("PocketScan")
            .searchable(text: $searchText, prompt: "Search names, labels and text")
            .toolbar { toolbarContent }
            .sheet(isPresented: $showingScanner) {
                ScannerSheet(
                    onFinish: { images in
                        showingScanner = false
                        capturedImages = images
                        showingReview = true
                    },
                    onCancel: { showingScanner = false }
                )
                .ignoresSafeArea()
            }
            .sheet(isPresented: $showingReview) {
                CaptureReviewView(images: capturedImages) { name, filter, images in
                    _ = store.createDocument(name: name, images: images, filter: filter)
                }
            }
            .sheet(isPresented: $showingSettings) {
                SettingsView(updates: updates, store: store)
            }
            .sheet(isPresented: $showingTrash) {
                TrashView(store: store)
            }
            .sheet(isPresented: $showingNewFolder) {
                TextPromptSheet(
                    title: "New folder",
                    placeholder: "Folder name",
                    confirmLabel: "Create"
                ) { name in
                    let id = store.createFolder(name: name)
                    selectedFolder = id
                }
            }
            .sheet(isPresented: $pdfPasswordPrompt) {
                PDFPasswordSheet(
                    fileName: pdfURL?.lastPathComponent ?? "PDF",
                    error: pdfError,
                    onOpen: { password in
                        guard let url = pdfURL else { return }
                        importPDF(url: url, password: password)
                    },
                    onCancel: {
                        pdfPasswordPrompt = false
                        pdfURL = nil
                    }
                )
            }
            .fileImporter(
                isPresented: $showingPDFPicker,
                allowedContentTypes: [.pdf],
                allowsMultipleSelection: false
            ) { result in
                switch result {
                case .success(let urls):
                    guard let url = urls.first else { return }
                    pdfURL = url
                    pdfError = nil
                    importPDF(url: url, password: nil)
                case .failure:
                    pdfError = "That file could not be opened."
                    pdfPasswordPrompt = true
                }
            }
            .onChange(of: pickedPhotos) { _, items in
                importPhotos(items)
            }
            .overlay {
                if importBusy {
                    ProgressView("Reading the file…")
                        .padding(18)
                        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
                }
            }
        }
    }

    // MARK: - Pieces

    private var libraryGrid: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if !store.folders.isEmpty || !store.allTags.isEmpty {
                    filterRow
                }
                SectionHeader(
                    title: selectedFolderName ?? "All scans",
                    subtitle: "\(documents.count) \(documents.count == 1 ? "scan" : "scans")"
                )
                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: 118), spacing: 12)],
                    spacing: 14
                ) {
                    ForEach(documents) { document in
                        NavigationLink {
                            DocumentView(documentId: document.id, store: store)
                        } label: {
                            DocumentCard(
                                document: document,
                                thumbnail: store.thumbnail(for: document)
                            )
                        }
                        .buttonStyle(.plain)
                        .contextMenu {
                            Button {
                                store.moveToTrash(documentId: document.id)
                            } label: {
                                Label("Move to bin", systemImage: "trash")
                            }
                            Menu("Move to folder") {
                                Button("None") { store.move(documentId: document.id, toFolder: nil) }
                                ForEach(store.folders) { folder in
                                    Button(folder.name) {
                                        store.move(documentId: document.id, toFolder: folder.id)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
    }

    private var selectedFolderName: String? {
        guard let selectedFolder = selectedFolder else { return nil }
        return store.folder(selectedFolder)?.name
    }

    private var filterRow: some View {
        VStack(alignment: .leading, spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    TagChip(
                        tag: "All",
                        selected: selectedFolder == nil,
                        onTap: { selectedFolder = nil }
                    )
                    ForEach(store.folders) { folder in
                        TagChip(
                            tag: folder.name,
                            selected: selectedFolder == folder.id,
                            onTap: {
                                selectedFolder = selectedFolder == folder.id ? nil : folder.id
                            }
                        )
                    }
                }
            }
            if !store.allTags.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(store.allTags, id: \.self) { tag in
                            TagChip(
                                tag: tag,
                                selected: selectedTag?.lowercased() == tag.lowercased(),
                                onTap: {
                                    selectedTag = selectedTag?.lowercased() == tag.lowercased()
                                        ? nil
                                        : tag
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private var searchResults: some View {
        List {
            if hits.isEmpty {
                ContentUnavailableView.search(text: searchText)
            } else {
                ForEach(hits) { hit in
                    NavigationLink {
                        DocumentView(documentId: hit.document.id, store: store)
                    } label: {
                        HStack(spacing: 12) {
                            if let thumbnail = store.thumbnail(for: hit.document) {
                                Image(uiImage: thumbnail)
                                    .resizable()
                                    .scaledToFill()
                                    .frame(width: 44, height: 56)
                                    .clipShape(RoundedRectangle(cornerRadius: 6))
                            }
                            VStack(alignment: .leading, spacing: 3) {
                                Text(hit.document.name).font(.subheadline.weight(.medium))
                                Text(hit.detail)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(2)
                            }
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
    }

    private var emptyState: some View {
        ContentUnavailableView {
            Label("No scans yet", systemImage: "doc.viewfinder")
        } description: {
            Text("Scan a page with the camera, or import photos and PDFs. Everything stays on this iPhone.")
        } actions: {
            Button("Scan a page") { showingScanner = true }
                .buttonStyle(.borderedProminent)
        }
    }

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Menu {
                Button {
                    showingNewFolder = true
                } label: {
                    Label("New folder", systemImage: "folder.badge.plus")
                }
                Button {
                    showingTrash = true
                } label: {
                    Label("Bin", systemImage: "trash")
                }
                Divider()
                Button {
                    showingSettings = true
                } label: {
                    Label("Settings", systemImage: "gearshape")
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
        }
        ToolbarItem(placement: .topBarTrailing) {
            Menu {
                Button {
                    showingScanner = true
                } label: {
                    Label("Scan with camera", systemImage: "camera")
                }
                PhotosPicker(
                    selection: $pickedPhotos,
                    maxSelectionCount: 20,
                    matching: .images
                ) {
                    Label("Import photos", systemImage: "photo.on.rectangle")
                }
                Button {
                    showingPDFPicker = true
                } label: {
                    Label("Import PDF file", systemImage: "doc.text")
                }
            } label: {
                Image(systemName: "plus.circle.fill")
            }
        }
    }

    // MARK: - Importing

    private func importPhotos(_ items: [PhotosPickerItem]) {
        guard !items.isEmpty else { return }
        importBusy = true
        Task {
            var images: [UIImage] = []
            for item in items {
                if let data = try? await item.loadTransferable(type: Data.self),
                   let image = UIImage(data: data) {
                    images.append(image)
                }
            }
            await MainActor.run {
                importBusy = false
                pickedPhotos = []
                guard !images.isEmpty else { return }
                capturedImages = images
                showingReview = true
            }
        }
    }

    /// The same flow as the Android import: open, and if it is locked ask for the password rather
    /// than calling the file damaged.
    private func importPDF(url: URL, password: String?) {
        importBusy = true
        Task {
            let result = await Task.detached(priority: .userInitiated) {
                Result { try PdfImporter.render(url: url, password: password) }
            }.value

            await MainActor.run {
                importBusy = false
                switch result {
                case .success(let images):
                    pdfPasswordPrompt = false
                    pdfError = nil
                    capturedImages = images
                    showingReview = true
                    pdfURL = nil
                    pdfPassword = ""
                case .failure(let error):
                    if let failure = error as? PdfImporter.Failure, failure != .unreadable {
                        // Locked, or the password was not the right one: ask, and say why.
                        pdfError = failure == .wrongPassword
                            ? "That password did not open the PDF. Try again."
                            : nil
                        pdfPasswordPrompt = true
                    } else {
                        pdfPasswordPrompt = false
                        pdfError = "That file could not be opened. It may be damaged."
                    }
                }
            }
        }
    }
}

/// The password prompt for a locked PDF: one field, the reason, and a way back.
struct PDFPasswordSheet: View {
    let fileName: String
    let error: String?
    let onOpen: (String) -> Void
    let onCancel: () -> Void

    @State private var password = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("This PDF is password protected. Type the password it was saved with — it is used on this iPhone only, and nothing is uploaded.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                Section {
                    TextField("Password", text: $password)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    if let error = error {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("\(fileName)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        onCancel()
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Open") {
                        onOpen(password)
                        password = ""
                    }
                    .disabled(password.isEmpty)
                }
            }
        }
        .presentationDetents([.height(320)])
    }
}
