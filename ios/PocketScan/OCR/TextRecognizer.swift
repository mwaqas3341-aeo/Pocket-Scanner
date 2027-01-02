import UIKit
import Vision

/// On-device text recognition with Apple's Vision framework.
///
/// No model to download and no network: Spanish, French, German, Italian, Portuguese, Chinese,
/// Japanese, Korean, Russian, Ukrainian, Arabic, Hebrew, Thai, Vietnamese and Turkish ship with
/// iOS, which is more than the Android build could offer — the platform's OCR is simply wider.
///
/// Two outputs are kept per page, and both are needed:
/// * `text` — the page as lines, which is what the search box and the text editor use;
/// * `words` — each word with the box it sits in, which is what lets the exported PDF carry an
///   invisible text layer exactly on top of the scanned words.
enum TextRecognizer {

    struct Result {
        var text: String
        var words: [OCRWord]
    }

    /// Recognition languages to prefer, best first. Empty means "whatever Vision picks".
    static func supportedLanguages() -> [String] {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        return (try? request.supportedRecognitionLanguages()) ?? []
    }

    /// Runs OCR synchronously; call it off the main thread.
    static func recognise(_ image: UIImage, languages: [String] = []) -> Result {
        guard let cgImage = image.normalizedUp().cgImage else {
            return Result(text: "", words: [])
        }

        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        if !languages.isEmpty {
            request.recognitionLanguages = languages.filter { language in
                supportedLanguages().contains(language)
            }
        }

        let handler = VNImageRequestHandler(cgImage: cgImage, orientation: .up, options: [:])
        do {
            try handler.perform([request])
        } catch {
            return Result(text: "", words: [])
        }

        let observations = request.results ?? []
        var lines: [String] = []
        var words: [OCRWord] = []

        for observation in observations {
            guard let candidate = observation.topCandidates(1).first else { continue }
            lines.append(candidate.string)

            // Boxes are already normalised with the origin at the bottom-left, which is the space
            // the PDF exporter needs after one vertical flip — see PdfExporter.
            for run in candidate.rangesOfRecognisedTextByWord() {
                guard run.text.isEmpty == false else { continue }
                let box = run.box
                words.append(
                    OCRWord(
                        text: run.text,
                        x: Double(box.origin.x),
                        y: Double(box.origin.y),
                        width: Double(box.size.width),
                        height: Double(box.size.height)
                    )
                )
            }
        }

        return Result(text: lines.joined(separator: "\n"), words: words)
    }
}

// MARK: - Word boxes

/// Vision reports a recognised string with no per-word geometry, so each word's box is measured
/// inside the line's box by proportion of the text length. It is an approximation — every word is
/// still on its own line and in the right order, and the whole line's box is real — which is all
/// a searchable text layer needs: the point is that ⌘F finds the word and the highlight lands on
/// the right line, not that the box is pixel-perfect.
private extension VNRecognizedText {

    struct WordRun {
        var text: String
        var box: CGRect
    }

    func rangesOfRecognisedTextByWord() -> [WordRun] {
        let text = string
        guard !text.isEmpty else { return [] }
        // Vision answers with a rectangle *observation*, not a CGRect — and it can throw.
        // `try?` flattens the optional, so this is the observation itself.
        guard let observation = try? boundingBox(for: text.startIndex..<text.endIndex) else {
            return [WordRun(text: text, box: .zero)]
        }
        let lineBox = observation.boundingBox

        var runs: [WordRun] = []
        let total = max(Double(text.count), 1)
        var index = text.startIndex
        while index < text.endIndex {
            while index < text.endIndex, text[index].isWhitespace {
                index = text.index(after: index)
            }
            guard index < text.endIndex else { break }
            let start = index
            while index < text.endIndex, !text[index].isWhitespace {
                index = text.index(after: index)
            }
            let word = String(text[start..<index])
            let offset = Double(text.distance(from: text.startIndex, to: start))
            let fraction = offset / total
            let widthFraction = Double(word.count) / total
            runs.append(
                WordRun(
                    text: word,
                    box: CGRect(
                        x: lineBox.origin.x + lineBox.width * fraction,
                        y: lineBox.origin.y,
                        width: lineBox.width * widthFraction,
                        height: lineBox.height
                    )
                )
            )
        }
        return runs
    }
}
