package com.finpilot.supplier.api;

import com.finpilot.common.money.CurrencyCode;
import com.finpilot.common.validation.ExampleDomainEmail;
import com.finpilot.supplier.domain.SupplierDetails;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Supplier request DTOs (docs/api-design.md §3.3). Field rules are declared here, so violations come back as field
 * errors. No request carries a workspace id, and {@code supplierCode} exists only on create: sending it on update is
 * an unknown property and is rejected (codes are immutable).
 */
public final class SupplierRequests {

    static final String CODE_PATTERN = "^[A-Z0-9-]{3,20}$";

    private SupplierRequests() {
    }

    public record CreateSupplierRequest(
            @NotBlank @Pattern(regexp = CODE_PATTERN,
                    message = "must be 3–20 characters: uppercase letters, digits or '-'") String supplierCode,
            @NotBlank @Size(min = 2, max = 200) String name,
            @Size(max = 120) String contactName,
            @Size(max = 254) @Email @ExampleDomainEmail String contactEmail,
            @NotBlank @Pattern(regexp = CurrencyCode.PATTERN, message = "must be one of USD, EUR, GBP") String defaultCurrency,
            @NotNull @Min(0) @Max(180) Integer paymentTermsDays) {

        SupplierDetails details() {
            return new SupplierDetails(name, contactName, contactEmail, CurrencyCode.valueOf(defaultCurrency),
                    paymentTermsDays);
        }
    }

    public record UpdateSupplierRequest(
            @NotBlank @Size(min = 2, max = 200) String name,
            @Size(max = 120) String contactName,
            @Size(max = 254) @Email @ExampleDomainEmail String contactEmail,
            @NotBlank @Pattern(regexp = CurrencyCode.PATTERN, message = "must be one of USD, EUR, GBP") String defaultCurrency,
            @NotNull @Min(0) @Max(180) Integer paymentTermsDays,
            @NotNull @Min(0) Long version) {

        SupplierDetails details() {
            return new SupplierDetails(name, contactName, contactEmail, CurrencyCode.valueOf(defaultCurrency),
                    paymentTermsDays);
        }
    }
}
