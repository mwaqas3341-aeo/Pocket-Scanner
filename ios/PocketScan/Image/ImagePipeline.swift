import CoreImage
import CoreImage.CIFilterBuiltins
import UIKit

/// Turns a photographed page into a scan.
///
/// The seven looks are the Android app's seven (`ScanFilter`), built from Core Image instead of
/// Android's `ColorMatrix` — the intent is identical, the maths is the same three knobs: levels,
/// saturation, and a decision about whether the paper stays white or becomes pure white.
enum ImagePipeline {

    private static let context = CIContext(options: [.useSoftwareRenderer: false])

    static func apply(_ filter: ScanFilter, to image: UIImage) -> UIImage {
        guard filter != .original, let input = CIImage(image: image) else { return image }
        let output: CIImage

        switch filter {
        case .original:
            output = input

        case .auto:
            // Stretch the levels so the paper goes white and the ink goes dark, but keep colour.
            output = input
                .applyingFilter("CIHighlightShadowAdjust", parameters: ["inputShadowAmount": 0.6])
                .applyingFilter("CIColorControls", parameters: [
                    "inputContrast": 1.15,
                    "inputBrightness": 0.04,
                    "inputSaturation": 1.1
                ])
                .applyingFilter("CIUnsharpMask", parameters: [
                    "inputRadius": 2.0,
                    "inputIntensity": 0.5
                ])

        case .lighten:
            // For pages photographed under a lamp: brighter, no clipping of colour.
            output = input
                .applyingFilter("CIExposureAdjust", parameters: ["inputEV": 0.6])
                .applyingFilter("CIColorControls", parameters: [
                    "inputContrast": 1.05,
                    "inputSaturation": 1.05
                ])

        case .magic:
            // The "looks like a document, not a photo" filter: white paper, readable colour.
            output = input
                .applyingFilter("CIColorControls", parameters: [
                    "inputContrast": 1.35,
                    "inputSaturation": 1.35,
                    "inputBrightness": 0.06
                ])
                .applyingFilter("CIHighlightShadowAdjust", parameters: ["inputShadowAmount": 0.8])
                .applyingFilter("CIUnsharpMask", parameters: [
                    "inputRadius": 1.5,
                    "inputIntensity": 0.6
                ])

        case .gray:
            output = input
                .applyingFilter("CIPhotoEffectMono")
                .applyingFilter("CIColorControls", parameters: ["inputContrast": 1.1])

        case .bw:
            // Soft edges: threshold-ish, but grey only where the ink is ambiguous.
            output = input
                .applyingFilter("CIColorControls", parameters: [
                    "inputSaturation": 0,
                    "inputContrast": 2.2,
                    "inputBrightness": 0.05
                ])
                .applyingFilter("CIGammaAdjust", parameters: ["inputPower": 0.9])

        case .bw2:
            // Hard black and white: printed text, smallest file.
            output = input
                .applyingFilter("CIColorControls", parameters: [
                    "inputSaturation": 0,
                    "inputContrast": 4.0,
                    "inputBrightness": 0.1
                ])
                .applyingFilter("CIGammaAdjust", parameters: ["inputPower": 0.7])
        }

        guard let cgImage = context.createCGImage(output, from: input.extent) else { return image }
        // The orientation is baked in: Core Image ignores UIImage.orientation, and a page that
        // comes back rotated is worse than one that is not filtered at all.
        return UIImage(cgImage: cgImage, scale: 1, orientation: image.imageOrientation)
            .normalizedUp()
    }

    /// JPEG data, downscaled so the long edge is at most `maxDimension`.
    static func jpegData(_ image: UIImage, maxDimension: CGFloat, quality: CGFloat) -> Data? {
        image.normalizedUp().downscaled(maxDimension: maxDimension).jpegData(compressionQuality: quality)
    }

    /// A small preview, for the filter row and the library grid.
    static func preview(_ image: UIImage, maxDimension: CGFloat) -> UIImage {
        image.downscaled(maxDimension: maxDimension)
    }
}

extension UIImage {

    /// Redraws the image with its orientation baked into the pixels.
    func normalizedUp() -> UIImage {
        guard imageOrientation != .up else { return self }
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        let renderer = UIGraphicsImageRenderer(size: size, format: format)
        return renderer.image { _ in draw(in: CGRect(origin: .zero, size: size)) }
    }

    /// Scales down so the long edge is at most `maxDimension`. Never scales up.
    func downscaled(maxDimension: CGFloat) -> UIImage {
        let longest = max(size.width, size.height)
        guard longest > maxDimension, longest > 0 else { return self }
        let scale = maxDimension / longest
        let target = CGSize(width: size.width * scale, height: size.height * scale)
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in
            draw(in: CGRect(origin: .zero, size: target))
        }
    }
}
