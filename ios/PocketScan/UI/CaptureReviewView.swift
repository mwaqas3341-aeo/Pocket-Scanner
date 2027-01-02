import SwiftUI

/// After the camera (or an import): pick the look, name the scan, keep it.
///
/// One screen, because the alternative — a crop screen, then a filter screen, then a save screen —
/// is three chances to lose the scan somebody just took. The filter preview is live and applies to
/// every page at once; a per-page look is a later edit on the document screen.
struct CaptureReviewView: View {

    let images: [UIImage]
    let onSave: (String, ScanFilter, [UIImage]) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name = LibraryStore.defaultName()
    @State private var filter: ScanFilter = .magic
    @State private var preview: UIImage?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                previewArea
                controls
            }
            .navigationTitle("\(images.count) \(images.count == 1 ? "page" : "pages")")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Discard") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(name, filter, images)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
        .onAppear { renderPreview() }
    }

    private var previewArea: some View {
        ZStack {
            Color(.systemGroupedBackground)
            if let preview = preview {
                Image(uiImage: preview)
                    .resizable()
                    .scaledToFit()
                    .padding(16)
                    .shadow(radius: 4, y: 2)
            } else {
                ProgressView()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var controls: some View {
        VStack(alignment: .leading, spacing: 12) {
            TextField("Name", text: $name)
                .textFieldStyle(.roundedBorder)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(ScanFilter.allCases) { option in
                        TagChip(
                            tag: option.label,
                            selected: option == filter,
                            onTap: {
                                filter = option
                                renderPreview()
                            }
                        )
                    }
                }
            }

            Text(filter.hint)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .background(.regularMaterial)
    }

    /// The preview is the first page at screen size, filtered — the same pipeline the save uses,
    /// so what is previewed is what is stored.
    private func renderPreview() {
        guard let first = images.first else { return }
        let small = ImagePipeline.preview(first, maxDimension: 1200)
        let chosen = filter
        DispatchQueue.global(qos: .userInitiated).async {
            let filtered = ImagePipeline.apply(chosen, to: small)
            DispatchQueue.main.async { preview = filtered }
        }
    }
}
