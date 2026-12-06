package com.analyzertensor.tis.normalization;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.normalization.DateNormalizationService.DateInterpretation;
import com.analyzertensor.tis.normalization.DateNormalizationService.DurationInterpretation;
import com.analyzertensor.tis.normalization.MonetaryNormalizationService.MonetaryInterpretation;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MonetaryAndDateNormalizationTest {

    private final MonetaryNormalizationService monetaryService = new MonetaryNormalizationService();
    private final DateNormalizationService dateService = new DateNormalizationService();

    @Test
    void parsesMonetaryAmountsAndPreservesNullCurrencyWhenUnstated() {
        MonetaryInterpretation inrCrore = monetaryService.parseMonetary("Minimum turnover at least Rs. 12.5 Crore");
        assertThat(inrCrore.currencyCode()).isEqualTo("INR");
        assertThat(inrCrore.normalizedAmount()).isEqualByComparingTo(new BigDecimal("125000000.00"));
        assertThat(inrCrore.comparisonOperator()).isEqualTo(ComparisonOperator.GTE);

        MonetaryInterpretation usdMillion = monetaryService.parseMonetary("Average turnover exceeding USD 2.5 Million");
        assertThat(usdMillion.currencyCode()).isEqualTo("USD");
        assertThat(usdMillion.normalizedAmount()).isEqualByComparingTo(new BigDecimal("2500000.00"));
        assertThat(usdMillion.comparisonOperator()).isEqualTo(ComparisonOperator.GT);

        // Must NOT invent INR when currency token is omitted
        MonetaryInterpretation unstatedCurrency = monetaryService.parseMonetary("Minimum solvency of 50 Lakh");
        assertThat(unstatedCurrency.currencyCode()).isNull();
        assertThat(unstatedCurrency.normalizedAmount()).isEqualByComparingTo(new BigDecimal("5000000.00"));
    }

    @Test
    void parsesHeterogeneousDatesWithExplicitTimezoneWithoutFabricatingUnstatedTimezone() {
        DateInterpretation withIst = dateService.parseDate("Bid submission deadline: 20-12-2026 15:00 hrs IST");
        assertThat(withIst.parsed()).isTrue();
        assertThat(withIst.normalizedIsoText()).isEqualTo("2026-12-20T15:00+05:30");
        assertThat(withIst.explicitTimezone()).isEqualTo("+05:30");

        DateInterpretation withIso = dateService.parseDate("Opening on 2026-12-21T11:30:00Z");
        assertThat(withIso.parsed()).isTrue();
        assertThat(withIso.explicitTimezone()).isEqualTo("Z");

        DateInterpretation noTz = dateService.parseDate("Pre-bid meeting on 05 Mar 2026 at 11:00 AM");
        assertThat(noTz.parsed()).isTrue();
        assertThat(noTz.normalizedIsoText()).isEqualTo("2026-03-05T11:00");
        assertThat(noTz.explicitTimezone()).isNull();

        DurationInterpretation validity = dateService.parseDuration("Offer shall remain valid for 180 calendar days");
        assertThat(validity.parsed()).isTrue();
        assertThat(validity.durationValue()).isEqualTo(180);
        assertThat(validity.durationUnit()).isEqualTo("DAYS");
    }
}
