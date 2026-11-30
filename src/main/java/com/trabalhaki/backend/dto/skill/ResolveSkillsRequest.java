package com.trabalhaki.backend.dto.skill;

import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record ResolveSkillsRequest(
        @NotEmpty(message = "Informe ao menos uma competência")
        List<@NotBlank(message = "Competência não pode ser vazia") @NoProfanity(field = "competências") String> skills
) {}
