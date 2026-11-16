package com.finpilot.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * The value, if present, must be an e-mail address on a reserved example domain (RFC 2606 / RFC 6761):
 * {@code example.com}, {@code example.org}, {@code example.net}, their subdomains, or {@code *.test}.
 * Synthetic demo data can therefore never point at a real mailbox (BR-15, WF-04).
 */
@Documented
@Constraint(validatedBy = ExampleDomainEmailValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ExampleDomainEmail {

    String message() default "must be an e-mail address on a reserved example domain (e.g. name@example.com)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
