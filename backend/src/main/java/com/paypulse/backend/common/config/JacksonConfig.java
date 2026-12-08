package com.paypulse.backend.common.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.paypulse.backend.common.money.Money;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * Jackson customisation: Java time support, no timestamp dates, non-null
 * inclusion and a compact representation for {@link Money}.
 */
@Configuration
public class JacksonConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer payPulseJacksonCustomizer() {
        SimpleModule payPulseModule = new SimpleModule("payPulseModule");
        payPulseModule.addSerializer(Money.class, new MoneySerializer());

        return builder -> {
            builder.modulesToInstall(new JavaTimeModule(), payPulseModule);
            builder.featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            builder.serializationInclusion(JsonInclude.Include.NON_NULL);
        };
    }

    /** Serialises {@link Money} as {@code {"amount": <decimal>, "currency": "<ISO>"}}. */
    static final class MoneySerializer extends JsonSerializer<Money> {

        @Override
        public void serialize(Money value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            gen.writeStartObject();
            gen.writeNumberField("amount", value.amount());
            gen.writeStringField("currency", value.currency().isoCode());
            gen.writeEndObject();
        }
    }
}
