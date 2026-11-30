package com.trabalhaki.backend.dto.process;

import com.trabalhaki.backend.domain.enums.ProcessStatus;
import com.trabalhaki.backend.validation.NoProfanity;
import jakarta.validation.constraints.NotNull;

public record AdvanceProcessRequest(
        @NotNull ProcessStatus newStatus,
        @NoProfanity(field = "observação") String note
) {}
