import XCTest
@testable import PocketScan

/// The comparison that decides whether the app offers an update. Getting it wrong is silent:
/// either every launch nags, or a real update is never offered — and "1.9.0 vs 1.10.0" is where a
/// string comparison would fail.
final class VersionTests: XCTestCase {

    func testNumericComparisonIsNotLexicographic() {
        XCTAssertTrue(Version.isNewer("1.10.0", than: "1.9.0"))
        XCTAssertFalse(Version.isNewer("1.9.0", than: "1.10.0"))
    }

    func testSameVersionIsNotNewer() {
        XCTAssertFalse(Version.isNewer("1.25.0", than: "1.25.0"))
        XCTAssertEqual(Version.compare("1.25.0", "1.25.0"), 0)
    }

    func testMissingSegmentsCountAsZero() {
        XCTAssertFalse(Version.isNewer("1.25", than: "1.25.0"))
        XCTAssertTrue(Version.isNewer("1.25.1", than: "1.25"))
    }

    func testSuffixIsIgnored() {
        XCTAssertFalse(Version.isNewer("1.25.0-beta", than: "1.25.0"))
        XCTAssertTrue(Version.isNewer("1.26.0-beta", than: "1.25.9"))
    }

    func testLargeBuildJump() {
        XCTAssertTrue(Version.isNewer("2.0.0", than: "1.99.99"))
    }

    func testParsing() {
        XCTAssertEqual(Version.parts("1.25.0"), [1, 25, 0])
        XCTAssertEqual(Version.parts("1.25"), [1, 25])
        XCTAssertEqual(Version.parts("v1.25.0"), [1, 25, 0])
    }
}
