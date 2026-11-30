package com.trabalhaki.backend.service;

import com.trabalhaki.backend.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class DefaultSkillTextValidator implements SkillTextValidator {

    private static final int MAX_LENGTH = 100;

    private final ContentModerationService contentModerationService;

    @Override
    public void validate(String rawInput) {
        if (rawInput == null || rawInput.trim().isEmpty()) {
            throw new BusinessRuleException("O nome da competência não pode ser vazio.");
        }
        if (rawInput.trim().length() > MAX_LENGTH) {
            throw new BusinessRuleException("O nome da competência deve ter no máximo " + MAX_LENGTH + " caracteres.");
        }
        contentModerationService.assertClean(rawInput, "competência");
    }
}
