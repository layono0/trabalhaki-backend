package com.trabalhaki.backend.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Constraint(validatedBy = NoProfanityValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoProfanity {

    String field() default "";

    String message() default "Conteúdo inadequado detectado. Por favor, utilize linguagem profissional.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
