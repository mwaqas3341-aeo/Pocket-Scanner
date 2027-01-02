import SwiftUI

/// Settings: the version, the update check, what the app has read, and what it never does.
struct SettingsView: View {

    @ObservedObject var updates: UpdateChecker
    @ObservedObject var store: LibraryStore

    @Environment(\.dismiss) private var dismiss

    private var usedSpace: String {
        let bytes = store.files.usedBytes()
        let formatter = ByteCountFormatter()
        formatter.allowedUnits = [.useMB, .useKB]
        formatter.countStyle = .file
        return formatter.string(fromByteCount: bytes)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Version") {
                    LabeledContent("PocketScan", value: Version.display)
                    Button {
                        Task { await updates.check() }
                    } label: {
                        HStack {
                            Text("Check for updates")
                            Spacer()
                            if updates.checking {
                                ProgressView()
                            } else if let available = updates.available {
                                Text("v\(available.version)")
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                    if let available = updates.available {
                        Link("Get PocketScan \(available.version)", destination: available.url)
                    }
                    if let error = updates.lastError {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }

                Section("On this iPhone") {
                    LabeledContent("Scans", value: "\(store.activeDocuments.count)")
                    LabeledContent("Pages", value: "\(store.activeDocuments.reduce(0) { $0 + $1.pageCount })")
                    LabeledContent("Space used", value: usedSpace)
                }

                Section("Text recognition") {
                    Text("Apple's Vision reads the pages on this device. No model is downloaded and no page is uploaded.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                    NavigationLink("Languages") {
                        List(TextRecognizer.supportedLanguages(), id: \.self) { language in
                            Text(Locale.current.localizedString(forIdentifier: language) ?? language)
                        }
                        .navigationTitle("Languages")
                    }
                }

                Section("Privacy") {
                    Text("PocketScan has no account, no analytics and no third-party SDK. The camera, the recognition and the PDFs all run inside the app; a scan leaves the phone only when it is shared.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .task { await updates.check() }
        }
    }
}

/// The bin: restorable until it is emptied, exactly like the Android app.
struct TrashView: View {

    @ObservedObject var store: LibraryStore
    @Environment(\.dismiss) private var dismiss
    @State private var confirmingEmpty = false

    var body: some View {
        NavigationStack {
            List {
                if store.trashedDocuments.isEmpty {
                    Text("The bin is empty.")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(store.trashedDocuments) { document in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(document.name).font(.subheadline.weight(.medium))
                            Text("\(document.pageCount) \(document.pageCount == 1 ? "page" : "pages")")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .swipeActions {
                            Button {
                                store.restoreFromTrash(documentId: document.id)
                            } label: {
                                Label("Restore", systemImage: "arrow.uturn.backward")
                            }
                            .tint(.blue)

                            Button(role: .destructive) {
                                store.deletePermanently(documentId: document.id)
                            } label: {
                                Label("Delete", systemImage: "trash")
                            }
                        }
                    }
                }
            }
            .navigationTitle("Bin")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Done") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Empty", role: .destructive) {
                        confirmingEmpty = true
                    }
                    .disabled(store.trashedDocuments.isEmpty)
                }
            }
            .alert("Delete everything in the bin?", isPresented: $confirmingEmpty) {
                Button("Delete", role: .destructive) { store.emptyTrash() }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("The pages of these scans are removed from this iPhone. This cannot be undone.")
            }
        }
    }
}
