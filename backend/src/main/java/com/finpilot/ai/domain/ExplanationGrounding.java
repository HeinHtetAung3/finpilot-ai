package com.finpilot.ai.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.finpilot.ai.domain.Explanation.Item;

/**
 * Accepts an AI wording of an explanation only if it stays with the facts. Deterministic and deliberately strict: in
 * doubt the fixed wording is shown, which is always correct.
 * <ul>
 *   <li>one item per discrepancy; code and line are kept from the facts;</li>
 *   <li>every number in an item occurs in the same item of the facts (in the summary: anywhere in the facts); amounts
 *       in words ("twice", "three") are refused;</li>
 *   <li>bounded plain text: no markup, links or control characters;</li>
 *   <li>no advice to bypass a control: approving, waiving, overriding, ignoring, paying.</li>
 * </ul>
 * It checks numbers and words, not meaning: two values of the same item could still be mixed up. That is why the stored
 * values stay next to the explanation and why AI wording is labelled.
 */
public final class ExplanationGrounding {

    static final int MAX_SUMMARY = 500;
    static final int MAX_TEXT = 500;

    /** With a sign, a leading separator and trailing letters, so "-4", ".5" and "5k" are not mistaken for 4 and 5. */
    private static final Pattern NUMBER = Pattern.compile(
            "(?:(?<![^\\s(])[-\\u2212])?[.,]?[0-9]+(?:[.,][0-9]+)*\\p{L}*");
    private static final Pattern PLAIN = Pattern.compile("[0-9]+(?:\\.[0-9]+)?|[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]+)?");
    private static final Pattern FORBIDDEN_TEXT = Pattern.compile(
            "[\\p{Cntrl}\\p{Cf}<>@\\[\\]{}`*#]|[\\p{N}&&[^0-9]]|://|\\p{L}\\.\\p{L}{2,}");
    private static final Pattern FORBIDDEN_WORD = Pattern.compile("\\b(?:"
            + "(?:approv|waiv|overrid|overrul|ignor|bypass|skip|paid|delet|accept)\\w*|pay(?!able)\\w*"
            + "|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|twenty|thirty|forty|fifty|half|twice"
            + "|doubl\\w*|tripl\\w*|dozens?|hundreds?|thousands?|millions?)\\b", Pattern.CASE_INSENSITIVE);

    private ExplanationGrounding() {
    }

    /** One reworded discrepancy, in the order of the facts. */
    public record Wording(String cause, String nextStep) {
    }

    /** The explanation with the new wording, or empty when the wording does not stay with the facts. */
    public static Optional<Explanation> accept(Explanation facts, String summary, List<Wording> wordings) {
        if (wordings.size() != facts.items().size()) {
            return Optional.empty();
        }
        Set<String> all = new HashSet<>(numbers(facts.summary()));
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < wordings.size(); i++) {
            Item fact = facts.items().get(i);
            Wording wording = wordings.get(i);
            Set<String> allowed = numbers(fact.cause() + " " + fact.nextStep());
            all.addAll(allowed);
            if (!acceptable(wording.cause(), MAX_TEXT, fact.cause(), allowed)
                    || !acceptable(wording.nextStep(), MAX_TEXT, fact.nextStep(), allowed)) {
                return Optional.empty();
            }
            items.add(new Item(fact.code(), fact.invoiceLine(), wording.cause().strip(), wording.nextStep().strip()));
        }
        return acceptable(summary, MAX_SUMMARY, facts.summary(), all)
                ? Optional.of(new Explanation(summary.strip(), items)) : Optional.empty();
    }

    private static boolean acceptable(String text, int max, String fact, Set<String> allowed) {
        if (text == null || text.isBlank() || text.strip().length() > max || FORBIDDEN_TEXT.matcher(text).find()) {
            return false;
        }
        Matcher word = FORBIDDEN_WORD.matcher(text);
        while (word.find()) { // a word the facts themselves use (a supplier's name, say) is fine
            if (!fact.toLowerCase(Locale.ROOT).contains(word.group().toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return allowed.containsAll(numbers(text));
    }

    /** Numbers by value: "1,080.00", "1080" and "1080.0" are the same. Anything unusual only equals itself. */
    static Set<String> numbers(String text) {
        Set<String> numbers = new HashSet<>();
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            String token = matcher.group();
            numbers.add(PLAIN.matcher(token).matches()
                    ? new BigDecimal(token.replace(",", "")).stripTrailingZeros().toPlainString() : token);
        }
        return numbers;
    }
}
