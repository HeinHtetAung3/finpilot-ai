package com.finpilot.common.validation;

import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Validator for {@link ExampleDomainEmail}. {@code null} is valid (use {@code @NotBlank} to require a value). */
public class ExampleDomainEmailValidator implements ConstraintValidator<ExampleDomainEmail, String> {

    private static final Pattern ADDRESS = Pattern.compile("^[A-Za-z0-9._%+-]+@([A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+)$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        var matcher = ADDRESS.matcher(value);
        return matcher.matches() && isReservedDomain(matcher.group(1));
    }

    static boolean isReservedDomain(String domain) {
        String d = domain.toLowerCase(Locale.ROOT);
        return d.equals("example.com") || d.equals("example.org") || d.equals("example.net")
                || d.endsWith(".example.com") || d.endsWith(".example.org") || d.endsWith(".example.net")
                || d.endsWith(".test");
    }
}
