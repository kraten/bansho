import Foundation

/// A JSON value as kotlinx.serialization's tree holds one, which is what
/// Android's folder format reads and writes. A number, `true` or any other
/// unquoted word is kept as its text (`literal`), and read as a number or a
/// truth only when asked, the way `JsonPrimitive.intOrNull` and its kin do.
enum JsonValue: Equatable {
    case string(String)
    /// An unquoted value other than `null`: a number, `true`, `false`, or any
    /// other word kotlinx lets through.
    case literal(String)
    case null
    case array([JsonValue])
    case object(JsonObject)

    static func number(_ value: Float) -> JsonValue { .literal(JavaFloatText.string(value)) }
    static func number(_ value: Int64) -> JsonValue { .literal(String(value)) }
    static func number(_ value: Int) -> JsonValue { .literal(String(value)) }
    static func bool(_ value: Bool) -> JsonValue { .literal(value ? "true" : "false") }
    static func optionalString(_ value: String?) -> JsonValue { value.map(JsonValue.string) ?? .null }

    var object: JsonObject? {
        if case let .object(value) = self { return value }
        return nil
    }

    var array: [JsonValue]? {
        if case let .array(value) = self { return value }
        return nil
    }

    var isPrimitive: Bool {
        switch self {
        case .string, .literal, .null: true
        default: false
        }
    }

    /// `JsonPrimitive.isString`.
    var isString: Bool {
        if case .string = self { return true }
        return false
    }

    /// `JsonPrimitive.content`: the text of a primitive; nil for an array or object.
    var content: String? {
        switch self {
        case let .string(text), let .literal(text): text
        case .null: "null"
        default: nil
        }
    }

    /// `JsonPrimitive.longOrNull`.
    var longValue: Int64? { content.flatMap(KotlinxNumbers.long) }

    /// `JsonPrimitive.intOrNull`.
    var intValue: Int? {
        guard let long = longValue, long >= Int64(Int32.min), long <= Int64(Int32.max) else { return nil }
        return Int(long)
    }

    /// `JsonPrimitive.floatOrNull`: Kotlin's `toFloatOrNull` of the content.
    var floatValue: Float? { content.flatMap(JavaFloatText.parse) }

    /// `JsonPrimitive.booleanOrNull`: `true` or `false` in any case.
    var boolValue: Bool? {
        guard let text = content else { return nil }
        if equalsIgnoringCase(text, "true") { return true }
        if equalsIgnoringCase(text, "false") { return false }
        return nil
    }

    private func equalsIgnoringCase(_ a: String, _ b: String) -> Bool {
        let x = Array(a.utf16)
        let y = Array(b.utf16)
        return x.count == y.count && zip(x, y).allSatisfy { kCharEqualsIgnoringCase($0, $1) }
    }
}

/// A JSON object that keeps its keys in the order they were first put, as
/// kotlinx's does, and lets a later value under the same key win.
struct JsonObject: Equatable {
    private(set) var keys: [String] = []
    private var values: [String: JsonValue] = [:]

    init() {}

    subscript(key: String) -> JsonValue? {
        get { values[key] }
        set {
            if let newValue {
                if values.updateValue(newValue, forKey: key) == nil { keys.append(key) }
            } else if values.removeValue(forKey: key) != nil {
                keys.removeAll { $0 == key }
            }
        }
    }

    var isEmpty: Bool { keys.isEmpty }

    var entries: [(String, JsonValue)] { keys.map { ($0, values[$0]!) } }

    func string(_ key: String) -> String? {
        if case let .string(text)? = values[key] { return text }
        return nil
    }

    func int(_ key: String) -> Int? { values[key].flatMap { $0.isPrimitive ? $0.intValue : nil } }

    func long(_ key: String) -> Int64? { values[key].flatMap { $0.isPrimitive ? $0.longValue : nil } }

    func bool(_ key: String) -> Bool? { values[key].flatMap { $0.isPrimitive ? $0.boolValue : nil } }

    /// A number that is not written as text, and is finite.
    func float(_ key: String) -> Float? {
        guard let value = values[key], value.isPrimitive, !value.isString, let float = value.floatValue, float.isFinite else { return nil }
        return float
    }

    func array(_ key: String) -> [JsonValue] { values[key]?.array ?? [] }

    func object(_ key: String) -> JsonObject? { values[key]?.object }
}

/// kotlinx's reading of a whole number (`consumeNumericLiteral`): an optional
/// minus, digits, and an exponent that must leave a whole number, perhaps in
/// quotes. Text after the digits is allowed once a space or a JSON mark ends them.
enum KotlinxNumbers {
    static func long(_ text: String) -> Int64? {
        let source = Array(text.utf16)
        var current = 0
        while current < source.count, JsonReader.isWhitespace(source[current]) { current += 1 }
        guard current < source.count else { return nil }
        var hasQuotation = false
        if source[current] == 0x22 {
            current += 1
            guard current < source.count else { return nil }
            hasQuotation = true
        }
        var accumulator: Int64 = 0
        var exponent: Int64 = 0
        var isNegative = false
        var isExponentPositive = false
        var hasExponent = false
        let start = current
        while current < source.count {
            let ch = source[current]
            if (ch == 0x65 || ch == 0x45) && !hasExponent {
                if current == start { return nil }
                isExponentPositive = true
                hasExponent = true
                current += 1
                continue
            }
            if ch == 0x2D && hasExponent {
                if current == start { return nil }
                isExponentPositive = false
                current += 1
                continue
            }
            if ch == 0x2B && hasExponent {
                if current == start { return nil }
                isExponentPositive = true
                current += 1
                continue
            }
            if ch == 0x2D {
                if current != start { return nil }
                isNegative = true
                current += 1
                continue
            }
            if JsonReader.tokenClass(ch) != .other { break }
            current += 1
            guard ch >= 0x30, ch <= 0x39 else { return nil }
            let digit = Int64(ch - 0x30)
            if hasExponent {
                exponent = exponent &* 10 &+ digit
                continue
            }
            accumulator = accumulator &* 10 &- digit
            if accumulator > 0 { return nil }
        }
        let hasChars = current != start
        if start == current || (isNegative && start == current - 1) { return nil }
        if hasQuotation {
            guard hasChars, current < source.count, source[current] == 0x22 else { return nil }
            current += 1
        }
        if hasExponent {
            let power = isExponentPositive ? pow(10.0, Double(exponent)) : pow(10.0, -Double(exponent))
            let value = Double(accumulator) * power
            if value > Double(Int64.max) || value < Double(Int64.min) { return nil }
            if value.rounded(.down) != value { return nil }
            accumulator = value.kToLong
        }
        if isNegative { return accumulator }
        return accumulator != .min ? -accumulator : nil
    }
}

/// Why text could not be read as JSON.
struct JsonError: Error {
    let message: String
}

/// kotlinx's `Json.parseToJsonElement`, with the default (strict) settings.
/// Keys must be quoted, there are no trailing commas, and an unquoted value
/// runs to the next space or mark and is kept as written.
///
/// One difference: kotlinx reads any depth of nesting, and this refuses more
/// than ``maxDepth`` levels, since Swift frees a nested value recursively and
/// a hostile file could otherwise exhaust the stack. Bansho's own files nest
/// six deep.
struct JsonReader {
    enum TokenClass {
        case other, whitespace, invalid, comma, colon, beginObject, endObject, beginList, endList, string, stringEscape, eof
    }

    static func tokenClass(_ unit: UInt16) -> TokenClass {
        if unit >= 0x7E { return .other }
        switch unit {
        case 0x09, 0x0A, 0x0D, 0x20: return .whitespace
        case 0x00...0x20: return .invalid
        case 0x2C: return .comma
        case 0x3A: return .colon
        case 0x7B: return .beginObject
        case 0x7D: return .endObject
        case 0x5B: return .beginList
        case 0x5D: return .endList
        case 0x22: return .string
        case 0x5C: return .stringEscape
        default: return .other
        }
    }

    static func isWhitespace(_ unit: UInt16) -> Bool {
        unit == 0x20 || unit == 0x0A || unit == 0x0D || unit == 0x09
    }

    /// The deepest nesting of arrays and objects read.
    static let maxDepth = 512

    private let source: [UInt16]
    private var position = 0

    private init(_ text: String) {
        source = Array(text.utf16)
    }

    static func parse(_ data: Data) throws -> JsonValue {
        var reader = JsonReader(String(decoding: data, as: UTF8.self))
        return try reader.document()
    }

    static func parse(_ text: String) throws -> JsonValue {
        var reader = JsonReader(text)
        return try reader.document()
    }

    private mutating func skipWhitespace() {
        while position < source.count, Self.isWhitespace(source[position]) { position += 1 }
    }

    private mutating func peekToken() -> TokenClass {
        skipWhitespace()
        return position < source.count ? Self.tokenClass(source[position]) : .eof
    }

    private mutating func consumeToken() -> TokenClass {
        let token = peekToken()
        if token != .eof { position += 1 }
        return token
    }

    /// kotlinx's `canConsumeValue`: something other than a closing mark, a colon or a comma comes next.
    private mutating func canConsumeValue() -> Bool {
        skipWhitespace()
        guard position < source.count else { return false }
        switch source[position] {
        case 0x7D, 0x5D, 0x3A, 0x2C: return false
        default: return true
        }
    }

    private enum Container {
        case array([JsonValue])
        case object(JsonObject, key: String)
    }

    private mutating func document() throws -> JsonValue {
        var stack: [Container] = []
        while true {
            // Read the start of a value: a whole primitive, or the opening of a container.
            var value: JsonValue
            switch peekToken() {
            case .string:
                value = .string(try string())
            case .other:
                value = literal()
            case .beginObject:
                position += 1
                if peekToken() == .comma { throw JsonError(message: "unexpected leading comma") }
                guard stack.count < Self.maxDepth else { throw JsonError(message: "nested too deep") }
                if canConsumeValue() {
                    let key = try string()
                    try expect(.colon)
                    stack.append(.object(JsonObject(), key: key))
                    continue
                }
                try expect(.endObject)
                value = .object(JsonObject())
            case .beginList:
                position += 1
                if peekToken() == .comma { throw JsonError(message: "unexpected leading comma") }
                guard stack.count < Self.maxDepth else { throw JsonError(message: "nested too deep") }
                if canConsumeValue() {
                    stack.append(.array([]))
                    continue
                }
                try expect(.endList)
                value = .array([])
            default:
                throw JsonError(message: "unexpected token at \(position)")
            }
            // Hand the value to the containers it closes, until one wants another value.
            while true {
                guard let top = stack.popLast() else {
                    skipWhitespace()
                    guard position == source.count else { throw JsonError(message: "expected the end at \(position)") }
                    return value
                }
                switch top {
                case var .array(items):
                    items.append(value)
                    switch consumeToken() {
                    case .comma:
                        guard canConsumeValue() else { throw JsonError(message: "trailing comma") }
                        stack.append(.array(items))
                    case .endList:
                        value = .array(items)
                        continue
                    default:
                        throw JsonError(message: "expected the end of the array or a comma")
                    }
                case .object(var object, let key):
                    object[key] = value
                    switch consumeToken() {
                    case .comma:
                        guard canConsumeValue() else { throw JsonError(message: "trailing comma") }
                        let next = try string()
                        try expect(.colon)
                        stack.append(.object(object, key: next))
                    case .endObject:
                        value = .object(object)
                        continue
                    default:
                        throw JsonError(message: "expected the end of the object or a comma")
                    }
                }
                break
            }
        }
    }

    private mutating func expect(_ token: TokenClass) throws {
        guard consumeToken() == token else { throw JsonError(message: "expected \(token) at \(position)") }
    }

    /// An unquoted value, up to the next space or mark; `null` is null.
    private mutating func literal() -> JsonValue {
        let start = position
        while position < source.count, Self.tokenClass(source[position]) == .other { position += 1 }
        let text = String(decoding: source[start..<position], as: UTF16.self)
        return text == "null" ? .null : .literal(text)
    }

    private mutating func string() throws -> String {
        guard peekToken() == .string else { throw JsonError(message: "expected a quotation mark at \(position)") }
        position += 1
        var out: [UInt16] = []
        while true {
            guard position < source.count else { throw JsonError(message: "unterminated string") }
            let unit = source[position]
            position += 1
            if unit == 0x22 { break }
            if unit != 0x5C {
                out.append(unit)
                continue
            }
            guard position < source.count else { throw JsonError(message: "unterminated escape") }
            let escape = source[position]
            position += 1
            switch escape {
            case 0x75: // u
                guard position + 4 <= source.count else { throw JsonError(message: "short unicode escape") }
                var value: UInt16 = 0
                for _ in 0..<4 {
                    let hex = source[position]
                    position += 1
                    let digit: UInt16
                    switch hex {
                    case 0x30...0x39: digit = hex - 0x30
                    case 0x61...0x66: digit = hex - 0x61 + 10
                    case 0x41...0x46: digit = hex - 0x41 + 10
                    default: throw JsonError(message: "not a hex digit in a unicode escape")
                    }
                    value = value << 4 | digit
                }
                out.append(value)
            case 0x62: out.append(0x08)
            case 0x74: out.append(0x09)
            case 0x6E: out.append(0x0A)
            case 0x66: out.append(0x0C)
            case 0x72: out.append(0x0D)
            case 0x2F, 0x22, 0x5C: out.append(escape)
            default: throw JsonError(message: "invalid escaped character")
            }
        }
        return String(decoding: out, as: UTF16.self)
    }
}

/// kotlinx's printing of a JSON tree: pretty, with four spaces and a space
/// after each colon, every array item and object entry on its own line; or
/// compact, with no spaces at all.
enum JsonWriter {
    static func text(_ value: JsonValue, pretty: Bool) -> String {
        var out: [UInt16] = []
        write(value, pretty: pretty, level: 0, into: &out)
        return String(decoding: out, as: UTF16.self)
    }

    private static func write(_ value: JsonValue, pretty: Bool, level: Int, into out: inout [UInt16]) {
        switch value {
        case let .string(text):
            quote(text, into: &out)
        case let .literal(text):
            out += text.utf16
        case .null:
            out += "null".utf16
        case let .array(items):
            out.append(0x5B)
            for (i, item) in items.enumerated() {
                if i > 0 { out.append(0x2C) }
                newline(pretty, level + 1, &out)
                write(item, pretty: pretty, level: level + 1, into: &out)
            }
            if !items.isEmpty { newline(pretty, level, &out) }
            out.append(0x5D)
        case let .object(object):
            out.append(0x7B)
            for (i, (key, item)) in object.entries.enumerated() {
                if i > 0 { out.append(0x2C) }
                newline(pretty, level + 1, &out)
                quote(key, into: &out)
                out.append(0x3A)
                if pretty { out.append(0x20) }
                write(item, pretty: pretty, level: level + 1, into: &out)
            }
            if !object.isEmpty { newline(pretty, level, &out) }
            out.append(0x7D)
        }
    }

    private static func newline(_ pretty: Bool, _ level: Int, _ out: inout [UInt16]) {
        guard pretty else { return }
        out.append(0x0A)
        out += [UInt16](repeating: 0x20, count: level * 4)
    }

    /// kotlinx's `printQuoted`: the quote and the backslash escaped, the
    /// control characters by name or as `\u00xx` in lower case, everything
    /// else as it is.
    private static func quote(_ text: String, into out: inout [UInt16]) {
        let hex = Array("0123456789abcdef".utf16)
        out.append(0x22)
        for unit in text.utf16 {
            switch unit {
            case 0x22: out += [0x5C, 0x22]
            case 0x5C: out += [0x5C, 0x5C]
            case 0x09: out += [0x5C, 0x74]
            case 0x08: out += [0x5C, 0x62]
            case 0x0A: out += [0x5C, 0x6E]
            case 0x0D: out += [0x5C, 0x72]
            case 0x0C: out += [0x5C, 0x66]
            case 0x00...0x1F: out += [0x5C, 0x75, 0x30, 0x30, hex[Int(unit >> 4)], hex[Int(unit & 0xF)]]
            default: out.append(unit)
            }
        }
        out.append(0x22)
    }
}
