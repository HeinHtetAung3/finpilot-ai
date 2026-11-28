package com.finpilot.dashboard.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

import org.springframework.http.HttpStatus;

import com.finpilot.common.web.ApiException;

/**
 * A period of invoice dates, {@code from}..{@code to} inclusive, as the dashboard and the reports take it
 * (ui-design §12.6 D2/D3): without dates, the last {@value #DEFAULT_WEEKS} Monday-to-Sunday weeks up to today (UTC);
 * at most {@value #MAX_DAYS} days.
 */
public record InvoicePeriod(LocalDate from, LocalDate to) {

    public static final int DEFAULT_WEEKS = 8;
    public static final int MAX_DAYS = 366;

    /** Resolves the optional dates, or refuses them with {@code 400 INVALID_PERIOD}. */
    public static InvoicePeriod resolve(LocalDate from, LocalDate to, Clock clock) {
        LocalDate end = to != null ? to : LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate start = from != null ? from
                : end.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(DEFAULT_WEEKS - 1);
        if (start.isAfter(end)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "from must not be after to.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD",
                    "The period may be at most " + MAX_DAYS + " days.");
        }
        return new InvoicePeriod(start, end);
    }
}
