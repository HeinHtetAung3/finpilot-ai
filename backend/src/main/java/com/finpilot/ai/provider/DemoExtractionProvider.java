package com.finpilot.ai.provider;

import java.math.BigDecimal;

import com.finpilot.ai.provider.ExtractionProvider.ProviderException.Reason;

/**
 * The deterministic stand-in (BRD §7 "functional non-AI fallback"): returns fixed fields for the bundled samples and
 * nothing for any other document. No AI, no network, no cost, and it is labelled as such ({@link #simulated()}).
 */
public final class DemoExtractionProvider implements ExtractionProvider {

    private final SampleDocuments samples;

    public DemoExtractionProvider(SampleDocuments samples) {
        this.samples = samples;
    }

    @Override
    public String name() {
        return "demo";
    }

    @Override
    public String model() {
        return "fixed-samples-v1";
    }

    @Override
    public boolean simulated() {
        return true;
    }

    @Override
    public BigDecimal maxCostUsd() {
        return BigDecimal.ZERO;
    }

    @Override
    public Answer extract(byte[] content, String mediaType) throws ProviderException {
        return samples.byContent(content)
                .map(sample -> new Answer(sample.json(), Usage.NONE))
                .orElseThrow(() -> new ProviderException(Reason.NOT_A_SAMPLE, Usage.NONE, null));
    }
}
