package com.trabalhaki.backend.dto.realtime;

import com.trabalhaki.backend.domain.enums.Role;

public record TypingEventPayload(
        Long matchId,
        Long senderId,
        String senderName,
        Role senderRole,
        boolean typing
) {}
