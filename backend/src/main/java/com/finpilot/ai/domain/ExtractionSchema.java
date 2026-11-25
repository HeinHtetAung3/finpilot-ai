package com.finpilot.ai.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import com.finpilot.common.money.CurrencyCode;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Version 1 of the extraction output: the strict shape a provider's answer must have before anything is stored
 * (security-design §13). A provider's answer is untrusted, so unknown or missing keys, wrong types, over-long text,
 * control characters, and values that are not what their field says are all rejected as a whole. Nothing is executed
 * and no free text outside these fields survives.
 *
 * <pre>{@code
 * { "supplierName": {"value": "…" | null, "confidence": 0.97 | null}, …,
 *   "lines": [ {"description": {…}, "quantity": {…}, "unitPrice": {…}} ] }
 * }</pre>
 */
public final class ExtractionSchema {

    public static final int VERSION = 1;
    /** Far above any valid answer (50 lines), far below anything that could hurt. */
    static final int MAX_JSON_CHARS = 100_000;
    static final int MAX_LINES = 50;

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\p{Cf}]");

    /** Field → accepted values. The limits are those of the invoice form, so a valid value can be confirmed as is. */
    private static final Map<String, Predicate<String>> HEADER = new LinkedHashMap<>();
    private static final Map<String, Predicate<String>> LINE = new LinkedHashMap<>();
    static {
        HEADER.put("supplierName", text(200));
        HEADER.put("purchaseOrderNumber", text(40));
        HEADER.put("invoiceNumber", text(50).and(v -> v.matches(".*[A-Za-z0-9].*")));
        HEADER.put("invoiceDate", ExtractionSchema::isDate);
        HEADER.put("dueDate", ExtractionSchema::isDate);
        HEADER.put("currency", v -> v.matches(CurrencyCode.PATTERN));
        HEADER.put("subtotalAmount", decimal(15, 2));
        HEADER.put("taxAmount", decimal(15, 2));
        HEADER.put("totalAmount", decimal(15, 2));
        LINE.put("description", text(300));
        LINE.put("quantity", decimal(9, 3));
        LINE.put("unitPrice", decimal(15, 4));
    }

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private ExtractionSchema() {
    }

    /** The validated fields in document order, or {@link InvalidAnswerException}. */
    public static List<Field> parse(String json) {
        if (json == null || json.length() > MAX_JSON_CHARS) {
            throw new InvalidAnswerException("answer missing or too long");
        }
        JsonNode root;
        try {
            root = JSON.readTree(json);
        }
        catch (JacksonException ex) {
            throw new InvalidAnswerException("not JSON");
        }
        Set<String> expected = new TreeSet<>(HEADER.keySet());
        expected.add("lines");
        requireKeys(root, expected);

        List<Field> fields = new ArrayList<>();
        HEADER.forEach((name, rule) -> fields.add(field(name, root.get(name), rule)));
        JsonNode lines = root.get("lines");
        if (!lines.isArray() || lines.size() > MAX_LINES) {
            throw new InvalidAnswerException("lines");
        }
        for (int i = 0; i < lines.size(); i++) {
            JsonNode line = lines.get(i);
            requireKeys(line, LINE.keySet());
            for (Map.Entry<String, Predicate<String>> entry : LINE.entrySet()) {
                fields.add(field("lines[" + i + "]." + entry.getKey(), line.get(entry.getKey()), entry.getValue()));
            }
        }
        return fields;
    }

    /** The validated fields as JSON (only what passed, in canonical order), for traceability. */
    public static String canonicalJson(List<Field> fields) {
        Map<String, Object> root = new LinkedHashMap<>();
        for (Field f : fields) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("value", f.value());
            entry.put("confidence", f.confidence());
            root.put(f.path(), entry);
        }
        return JSON.writeValueAsString(root);
    }

    /** Position of a field in the schema: header fields first, then line by line. */
    public static int order(String path) {
        int bracket = path.indexOf('[');
        if (bracket < 0) {
            return List.copyOf(HEADER.keySet()).indexOf(path);
        }
        int line = Integer.parseInt(path.substring(bracket + 1, path.indexOf(']')));
        return HEADER.size() + line * LINE.size()
                + List.copyOf(LINE.keySet()).indexOf(path.substring(path.indexOf('.') + 1));
    }

    private static Field field(String path, JsonNode node, Predicate<String> rule) {
        requireKeys(node, Set.of("value", "confidence"));
        JsonNode value = node.get("value");
        JsonNode confidence = node.get("confidence");
        if (!value.isNull() && !value.isString()) {
            throw new InvalidAnswerException(path + ".value type");
        }
        if (!confidence.isNull() && !confidence.isNumber()) {
            throw new InvalidAnswerException(path + ".confidence type");
        }
        BigDecimal score = null;
        if (confidence.isNumber()) {
            score = confidence.decimalValue();
            if (score.signum() < 0 || score.compareTo(BigDecimal.ONE) > 0) {
                throw new InvalidAnswerException(path + ".confidence range");
            }
            score = score.setScale(3, RoundingMode.HALF_UP);
        }
        String text = value.isNull() ? null : value.asString().strip();
        if (text != null && (CONTROL.matcher(text).find() || !rule.test(text))) {
            throw new InvalidAnswerException(path + ".value");
        }
        return new Field(path, text, score);
    }

    private static void requireKeys(JsonNode node, Set<String> expected) {
        if (node == null || !node.isObject() || !new TreeSet<>(node.propertyNames()).equals(new TreeSet<>(expected))) {
            throw new InvalidAnswerException("unexpected or missing keys");
        }
    }

    private static Predicate<String> text(int max) {
        return v -> !v.isEmpty() && v.length() <= max;
    }

    /** Plain non-negative decimal text, e.g. {@code 1080.00}: no signs, exponents or separators. */
    private static Predicate<String> decimal(int integerDigits, int fractionDigits) {
        Pattern pattern = Pattern.compile("[0-9]{1," + integerDigits + "}(\\.[0-9]{1," + fractionDigits + "})?");
        return v -> pattern.matcher(v).matches();
    }

    private static boolean isDate(String value) {
        try {
            return value.length() == 10 && LocalDate.parse(value) != null;
        }
        catch (DateTimeException ex) {
            return false;
        }
    }

    /** {@code value} null = not found in the document; {@code confidence} null = the provider gave none. */
    public record Field(String path, String value, BigDecimal confidence) {
    }

    /** Names the offending field at most, never the value. */
    public static final class InvalidAnswerException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        InvalidAnswerException(String what) {
            super("Invalid extraction answer: " + what);
        }
    }
}
