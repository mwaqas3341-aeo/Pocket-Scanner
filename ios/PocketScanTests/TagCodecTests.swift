import XCTest
@testable import PocketScan

/// The label rules, tested with the **same cases** as the Android `TagCodecTest`, because the two
/// implementations share no code and the only thing keeping a scan's labels identical on both
/// phones is that both sides agree on what a label is.
final class TagCodecTests: XCTestCase {

    func testCommaBecomesSpaceRatherThanBeingDropped() {
        XCTAssertEqual(TagCodec.normalise("tax, march"), "tax march")
    }

    func testWhitespaceIsCollapsedAndTrimmed() {
        XCTAssertEqual(TagCodec.normalise("  client:   Ahmed \n"), "client: Ahmed")
    }

    func testPunctuationOnlyIsNotALabel() {
        XCTAssertNil(TagCodec.normalise("#"))
        XCTAssertNil(TagCodec.normalise("***"))
        XCTAssertNil(TagCodec.normalise("   "))
    }

    func testLongLabelIsCutToTwentyFourCharacters() {
        let long = String(repeating: "a", count: 40)
        XCTAssertEqual(TagCodec.normalise(long)?.count, 24)
    }

    func testParseDropsDuplicatesIgnoringCase() {
        XCTAssertEqual(TagCodec.parse("Tax,tax,TAX,March"), ["Tax", "March"])
    }

    func testParseCapsAtTwelve() {
        let raw = (1...20).map { "t\($0)" }.joined(separator: ",")
        XCTAssertEqual(TagCodec.parse(raw).count, 12)
    }

    func testAddIsCaseInsensitiveAndKeepsOrder() {
        var tags = TagCodec.add([], "Invoices")
        tags = TagCodec.add(tags, "invoices")
        tags = TagCodec.add(tags, "march")
        XCTAssertEqual(tags, ["Invoices", "march"])
    }

    func testAddStopsAtTwelve() {
        var tags: [String] = []
        for index in 1...15 { tags = TagCodec.add(tags, "t\(index)") }
        XCTAssertEqual(tags.count, 12)
    }

    func testRemoveIgnoresCase() {
        XCTAssertEqual(TagCodec.remove(["Invoices", "March"], "invoices"), ["March"])
    }

    func testJoinNormalisesAndDeduplicates() {
        XCTAssertEqual(TagCodec.join([" tax ", "TAX", "#", "March"]), "tax,March")
    }

    func testMergeSortsAndDeduplicates() {
        let merged = TagCodec.merge([["March", "tax"], ["Tax", "auto"]])
        XCTAssertEqual(merged, ["auto", "March", "tax"])
    }

    func testEmptyStorageReadsAsNoLabels() {
        XCTAssertEqual(TagCodec.parse(nil), [])
        XCTAssertEqual(TagCodec.parse(""), [])
        XCTAssertEqual(TagCodec.parse("  "), [])
    }
}
