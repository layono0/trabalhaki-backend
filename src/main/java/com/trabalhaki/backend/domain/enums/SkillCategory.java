package com.trabalhaki.backend.domain.enums;

import java.util.Locale;

public enum SkillCategory {
    TECH,
    DATA,
    DESIGN,
    ADMIN,
    MANAGEMENT,
    SALES,
    SERVICE,
    CUSTOMER_SERVICE,
    SOFT_SKILLS,
    GENERAL;

    public static SkillCategory fromStringOrDefault(String value) {
        if (value == null || value.isBlank()) {
            return GENERAL;
        }
        try {
            return SkillCategory.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return GENERAL;
        }
    }
}
