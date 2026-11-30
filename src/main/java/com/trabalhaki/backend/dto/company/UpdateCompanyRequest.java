package com.trabalhaki.backend.dto.company;

import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.Size;

public record UpdateCompanyRequest(
        @Size(max = 150)
        @NoProfanity(field = "nome da empresa")
        String name,

        @NoProfanity(field = "descrição")
        String description,

        @Size(max = 100)
        @NoProfanity(field = "setor")
        String industry,

        @Size(max = 50)
        @NoProfanity(field = "porte")
        String companySize,

        @Size(max = 200)
        String website,

        @Size(max = 500)
        String logoUrl,

        @Size(max = 100)
        @NoProfanity(field = "cidade")
        String city,

        @Size(max = 50)
        String state,

        @Size(max = 50)
        String country,

        Double latitude,
        Double longitude
) {}
