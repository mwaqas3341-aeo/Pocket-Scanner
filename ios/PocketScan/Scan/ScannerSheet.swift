import SwiftUI
import VisionKit

/// The camera, with Apple's own page detection.
///
/// `VNDocumentCameraViewController` is the same view the Files app and Notes use: it finds the
/// edges of the sheet, keeps shooting as you move, and hands back **already cropped and
/// perspective-corrected** pages. That is the whole reason the iOS app needs no separate crop
/// screen to be usable — the correction that the Android build does by hand happens inside the
/// system camera before the app ever sees a pixel.
struct ScannerSheet: UIViewControllerRepresentable {

    /// Cropped page images, in the order they were shot.
    var onFinish: ([UIImage]) -> Void
    var onCancel: () -> Void

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let controller = VNDocumentCameraViewController()
        controller.delegate = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: VNDocumentCameraViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        private let parent: ScannerSheet

        init(_ parent: ScannerSheet) { self.parent = parent }

        func documentCameraViewController(
            _ controller: VNDocumentCameraViewController,
            didFinishWith scan: VNDocumentCameraScan
        ) {
            var images: [UIImage] = []
            for index in 0..<scan.pageCount {
                images.append(scan.imageOfPage(at: index))
            }
            parent.onFinish(images)
        }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            parent.onCancel()
        }

        func documentCameraViewController(
            _ controller: VNDocumentCameraViewController,
            didFailWithError error: Error
        ) {
            parent.onCancel()
        }
    }
}

/// True when this device can scan at all — the simulator cannot, and the button should say so
/// instead of opening a black screen.
var canScanWithCamera: Bool {
    VNDocumentCameraViewController.isSupported
}
