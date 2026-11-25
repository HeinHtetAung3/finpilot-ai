package com.finpilot.ai.provider;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.finpilot.config.AiProperties;

/** Chooses the extraction provider from configuration. Without one, extraction is off and manual entry is used. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    @Bean
    @ConditionalOnProperty(prefix = "finpilot.ai", name = "extraction-provider", havingValue = "demo",
            matchIfMissing = true)
    ExtractionProvider demoExtractionProvider(SampleDocuments samples) {
        return new DemoExtractionProvider(samples);
    }
}
