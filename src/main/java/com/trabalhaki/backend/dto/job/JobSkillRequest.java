package com.trabalhaki.backend.dto.job;

import com.trabalhaki.backend.domain.enums.SkillType;
import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record JobSkillRequest(
        @NotBlank @NoProfanity(field = "competência") String skillName,
        @NotNull SkillType skillType
) {}
