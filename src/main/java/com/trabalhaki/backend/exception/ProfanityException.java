package com.trabalhaki.backend.exception;

import lombok.Getter;

@Getter
public class ProfanityException extends RuntimeException {

    private final String code = "PROFANITY_DETECTED";
    private final String fieldName;

    public ProfanityException(String fieldName) {
        super(buildMessage(fieldName));
        this.fieldName = (fieldName == null || fieldName.isBlank()) ? "texto" : fieldName;
    }

    public static String buildMessage(String fieldName) {
        if (fieldName == null || fieldName.isBlank()) {
            return "Conteúdo inadequado detectado. Por favor, utilize linguagem profissional.";
        }
        return String.format(
                "Conteúdo inadequado detectado no campo %s. Por favor, utilize linguagem profissional.",
                fieldName
        );
    }
}
