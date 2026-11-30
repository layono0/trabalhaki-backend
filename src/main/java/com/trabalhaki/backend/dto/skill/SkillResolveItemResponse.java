package com.trabalhaki.backend.dto.skill;

import com.trabalhaki.backend.domain.enums.SkillCategory;

public record SkillResolveItemResponse(
        String input,
        Long id,
        String canonicalName,
        SkillCategory category,
        String matchedAlias,
        boolean createdNew,
        String resolutionType
) {}
