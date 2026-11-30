package com.trabalhaki.backend.dto.skill;

import com.trabalhaki.backend.domain.enums.SkillCategory;

public record SkillSearchItemResponse(
        Long id,
        String canonicalName,
        SkillCategory category,
        long usageCount,
        String matchedAlias,
        String matchType
) {}
