package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/**
 * Serializes {@link BigDecimal} as a JSON string using {@link BigDecimal#toPlainString()},
 * avoiding scientific notation for very small or negative-scale values.
 */
public class PlainBigDecimalSerializer extends ValueSerializer<BigDecimal> {

    @Override
    public void serialize(BigDecimal value, JsonGenerator gen, SerializationContext context) {
        gen.writeString(value.toPlainString());
    }
}
