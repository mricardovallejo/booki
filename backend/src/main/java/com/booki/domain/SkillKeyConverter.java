package com.booki.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Stores a {@link SkillKey} as its wire value. Rows written while skills were
 * an enum hold the upper-case name ("SUMMARY"), so reads are case-insensitive;
 * an unreadable value reads as no skill rather than failing the whole row.
 */
@Converter
public class SkillKeyConverter implements AttributeConverter<SkillKey, String> {

    @Override
    public String convertToDatabaseColumn(SkillKey key) {
        return key == null ? null : key.wire();
    }

    @Override
    public SkillKey convertToEntityAttribute(String value) {
        return SkillKey.fromWire(value).orElse(null);
    }
}
