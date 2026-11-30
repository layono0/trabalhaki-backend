package com.trabalhaki.backend.validation;

import com.trabalhaki.backend.exception.ProfanityException;
import com.trabalhaki.backend.service.ContentModerationService;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.beans.factory.annotation.Autowired;

public class NoProfanityValidator implements ConstraintValidator<NoProfanity, String> {

    private ContentModerationService contentModerationService;
    private String fieldName = "";

    public NoProfanityValidator() {
    }

    @Autowired
    public void setContentModerationService(ContentModerationService contentModerationService) {
        this.contentModerationService = contentModerationService;
    }

    @Override
    public void initialize(NoProfanity constraintAnnotation) {
        this.fieldName = constraintAnnotation.field() != null ? constraintAnnotation.field().trim() : "";
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        ContentModerationService service = this.contentModerationService;
        if (service == null) {
            service = new ContentModerationService();
            this.contentModerationService = service;
        }
        if (service.containsProfanity(value)) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(ProfanityException.buildMessage(fieldName))
                    .addConstraintViolation();
            return false;
        }
        return true;
    }
}
