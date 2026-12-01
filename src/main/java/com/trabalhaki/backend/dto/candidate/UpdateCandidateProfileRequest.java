package com.trabalhaki.backend.dto.candidate;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.trabalhaki.backend.domain.enums.WorkModality;
import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateCandidateProfileRequest(

        @Size(max = 150)
        @NoProfanity(field = "nome")
        String name,

        @Size(max = 500)
        String photoUrl,

        @Size(max = 100)
        @NoProfanity(field = "cargo desejado")
        String desiredRole,

        @Size(max = 100)
        @NoProfanity(field = "área")
        String area,

        @Min(0) @Max(50)
        Integer experienceYears,

        @Size(max = 150)
        @NoProfanity(field = "formação")
        String education,

        @Size(max = 100)
        @NoProfanity(field = "cidade")
        String city,

        @Size(max = 50)
        String state,

        @Size(max = 50)
        String country,

        @DecimalMin("0.0")
        BigDecimal minimumSalaryExpectation,

        WorkModality preferredModality,

        @Size(max = 50)
        @NoProfanity(field = "tipo de contratação")
        String preferredContractType,

        // List of skill names to attach (existing skills or new)
        List<@NoProfanity(field = "competências") String> skillNames
) {}
