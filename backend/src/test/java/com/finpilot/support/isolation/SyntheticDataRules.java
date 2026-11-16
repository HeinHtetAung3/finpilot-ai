package com.finpilot.support.isolation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks that seeded text only contains e-mail addresses on reserved example domains (RFC 2606/6761), so synthetic
 * demo data can never point at a real mailbox (BR-15, WF-04).
 */
public final class SyntheticDataRules {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");

    private SyntheticDataRules() {
    }

    /** Every e-mail address in {@code text} whose domain is not a reserved example domain. */
    public static List<String> nonExampleEmails(String text) {
        List<String> offenders = new ArrayList<>();
        Matcher matcher = EMAIL.matcher(text);
        while (matcher.find()) {
            if (!isReservedDomain(matcher.group(1))) {
                offenders.add(matcher.group());
            }
        }
        return offenders;
    }

    static boolean isReservedDomain(String domain) {
        String d = domain.toLowerCase(Locale.ROOT);
        return d.equals("example.com") || d.equals("example.org") || d.equals("example.net")
                || d.endsWith(".example.com") || d.endsWith(".test") || d.endsWith(".example");
    }
}
