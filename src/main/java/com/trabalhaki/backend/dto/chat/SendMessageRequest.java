package com.trabalhaki.backend.dto.chat;

import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.NotBlank;

public record SendMessageRequest(
        @NotBlank @NoProfanity(field = "mensagem") String content
) {}
