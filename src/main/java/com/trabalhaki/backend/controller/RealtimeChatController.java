package com.trabalhaki.backend.controller;

import com.trabalhaki.backend.domain.model.User;
import com.trabalhaki.backend.dto.chat.SendMessageRequest;
import com.trabalhaki.backend.dto.realtime.CallSignalPayload;
import com.trabalhaki.backend.dto.realtime.TypingEventPayload;
import com.trabalhaki.backend.exception.BusinessRuleException;
import com.trabalhaki.backend.exception.UnauthorizedException;
import com.trabalhaki.backend.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

@Controller
@RequiredArgsConstructor
public class RealtimeChatController {

    private static final Set<String> ALLOWED_CALL_SIGNAL_TYPES = Set.of(
            "CALL_INVITE",
            "CALL_ACCEPT",
            "CALL_REJECT",
            "CALL_END",
            "WEBRTC_OFFER",
            "WEBRTC_ANSWER",
            "ICE_CANDIDATE",
            "TOGGLE_MEDIA"
    );

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/matches/{matchId}/chat")
    public void handleChatMessage(
            @DestinationVariable Long matchId,
            @Payload SendMessageRequest request,
            Principal principal
    ) {
        String userEmail = requirePrincipalEmail(principal);
        chatService.sendMessage(userEmail, matchId, request);
    }

    @MessageMapping("/matches/{matchId}/typing")
    public void handleTyping(
            @DestinationVariable Long matchId,
            @Payload Map<String, Object> payload,
            Principal principal
    ) {
        String userEmail = requirePrincipalEmail(principal);
        User user = chatService.assertUserInMatch(userEmail, matchId);
        boolean typing = payload != null && Boolean.TRUE.equals(payload.get("typing"));

        TypingEventPayload event = new TypingEventPayload(
                matchId,
                user.getId(),
                chatService.resolveSenderDisplayName(user, matchId),
                user.getRole(),
                typing
        );
        messagingTemplate.convertAndSend("/topic/matches/" + matchId + "/typing", event);
    }

    @MessageMapping("/matches/{matchId}/call")
    public void handleCallSignal(
            @DestinationVariable Long matchId,
            @Payload CallSignalPayload signal,
            Principal principal
    ) {
        String userEmail = requirePrincipalEmail(principal);
        User user = chatService.assertUserInMatch(userEmail, matchId);

        if (signal == null || signal.getType() == null || !ALLOWED_CALL_SIGNAL_TYPES.contains(signal.getType())) {
            throw new BusinessRuleException("Tipo de sinalização de chamada inválido.");
        }

        if ("CALL_INVITE".equals(signal.getType())) {
            chatService.assertCallsAllowed(userEmail, matchId);
        }

        signal.setMatchId(matchId);
        signal.setSenderId(user.getId());
        signal.setSenderRole(user.getRole());
        signal.setSenderName(chatService.resolveSenderDisplayName(user, matchId));
        if (signal.getTimestamp() == null) {
            signal.setTimestamp(LocalDateTime.now());
        }

        recordCallAuditIfNeeded(userEmail, matchId, signal);
        messagingTemplate.convertAndSend("/topic/matches/" + matchId + "/call", signal);
    }

    private void recordCallAuditIfNeeded(String userEmail, Long matchId, CallSignalPayload signal) {
        switch (signal.getType()) {
            case "CALL_INVITE" -> {
                String label = "VIDEO".equalsIgnoreCase(signal.getCallType()) ? "vídeo" : "voz";
                chatService.saveCallSystemEvent(userEmail, matchId, "📞 Chamada de " + label + " iniciada");
            }
            case "CALL_REJECT" -> chatService.saveCallSystemEvent(userEmail, matchId, "📞 Chamada recusada");
            case "CALL_END" -> {
                Integer secs = signal.getDurationSeconds();
                String text = (secs != null && secs > 0)
                        ? "📞 Chamada encerrada — " + formatDuration(secs)
                        : "📞 Chamada encerrada";
                chatService.saveCallSystemEvent(userEmail, matchId, text);
            }
            default -> {
                // WEBRTC_OFFER, WEBRTC_ANSWER, ICE_CANDIDATE, CALL_ACCEPT, TOGGLE_MEDIA não geram mensagens no histórico
            }
        }
    }

    private static String formatDuration(int totalSeconds) {
        int mins = totalSeconds / 60;
        int secs = totalSeconds % 60;
        return String.format("%02d:%02d", mins, secs);
    }

    private static String requirePrincipalEmail(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new UnauthorizedException("Usuário não autenticado na sessão WebSocket.");
        }
        return principal.getName();
    }
}
