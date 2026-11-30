package com.trabalhaki.backend;

import com.trabalhaki.backend.config.StompJwtChannelInterceptor;
import com.trabalhaki.backend.controller.RealtimeChatController;
import com.trabalhaki.backend.domain.model.Job;
import com.trabalhaki.backend.domain.model.User;
import com.trabalhaki.backend.dto.auth.RegisterCompanyRequest;
import com.trabalhaki.backend.dto.chat.SendMessageRequest;
import com.trabalhaki.backend.dto.realtime.CallSignalPayload;
import com.trabalhaki.backend.exception.BusinessRuleException;
import com.trabalhaki.backend.exception.ProfanityException;
import com.trabalhaki.backend.exception.UnauthorizedException;
import com.trabalhaki.backend.repository.CandidateProfileRepository;
import com.trabalhaki.backend.repository.JobRepository;
import com.trabalhaki.backend.repository.UserRepository;
import com.trabalhaki.backend.security.JwtTokenProvider;
import com.trabalhaki.backend.service.AuthService;
import com.trabalhaki.backend.service.ChatService;
import com.trabalhaki.backend.service.LikeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RealtimeChatAndCallSignalingTest {

    @Autowired
    private StompJwtChannelInterceptor stompJwtChannelInterceptor;

    @Autowired
    private RealtimeChatController realtimeChatController;

    @Autowired
    private ChatService chatService;

    @Autowired
    private LikeService likeService;

    @Autowired
    private AuthService authService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CandidateProfileRepository candidateProfileRepository;

    private final MessageChannel dummyChannel = (message, timeout) -> true;

    private Long createMatchForDemo() {
        Job job = jobRepository.findAll().get(0);
        Long candidateId = candidateProfileRepository.findAll().stream()
                .filter(c -> c.getUser().getEmail().equals("candidato@trabalhaki.com"))
                .findFirst()
                .orElseThrow()
                .getId();

        likeService.candidateLikeJob("candidato@trabalhaki.com", job.getId());
        var likeRes = likeService.companyLikeCandidate("empresa@trabalhaki.com", job.getId(), candidateId);
        assertTrue(likeRes.isMatch());
        assertNotNull(likeRes.matchId());
        return likeRes.matchId();
    }

    @Test
    void shouldAuthenticateStompConnectWithJwtAndEnforceMatchMembershipOnSubscribe() {
        Long matchId = createMatchForDemo();
        User companyUser = userRepository.findByEmail("empresa@trabalhaki.com").orElseThrow();
        String validToken = jwtTokenProvider.generateAccessToken(companyUser);

        // 1. CONNECT sem token deve falhar
        StompHeaderAccessor noTokenHeaders = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> noTokenMsg = MessageBuilder.createMessage(new byte[0], noTokenHeaders.getMessageHeaders());
        assertThrows(UnauthorizedException.class,
                () -> stompJwtChannelInterceptor.preSend(noTokenMsg, dummyChannel));

        // 2. CONNECT com Bearer JWT válido autentica o usuário
        StompHeaderAccessor validHeaders = StompHeaderAccessor.create(StompCommand.CONNECT);
        validHeaders.addNativeHeader("Authorization", "Bearer " + validToken);
        validHeaders.setLeaveMutable(true);
        Message<byte[]> validMsg = MessageBuilder.createMessage(new byte[0], validHeaders.getMessageHeaders());
        Message<?> result = stompJwtChannelInterceptor.preSend(validMsg, dummyChannel);
        assertNotNull(result);
        StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(result);
        assertNotNull(resultAccessor.getUser());
        assertEquals("empresa@trabalhaki.com", resultAccessor.getUser().getName());

        // 3. SUBSCRIBE autorizado para participante do match
        StompHeaderAccessor subAllowed = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subAllowed.setDestination("/topic/matches/" + matchId + "/call");
        subAllowed.setUser(resultAccessor.getUser());
        assertDoesNotThrow(() -> stompJwtChannelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], subAllowed.getMessageHeaders()), dummyChannel));

        // 4. SUBSCRIBE bloqueado para terceiro não participante do match
        authService.registerCompany(new RegisterCompanyRequest(
                "intruso@empresa.com",
                "123456",
                "Intruso LTDA",
                "00000000000191"
        ));
        StompHeaderAccessor subDenied = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subDenied.setDestination("/topic/matches/" + matchId + "/call");
        subDenied.setUser(new UsernamePasswordAuthenticationToken("intruso@empresa.com", null));
        assertThrows(UnauthorizedException.class, () -> stompJwtChannelInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], subDenied.getMessageHeaders()), dummyChannel));
    }

    @Test
    void shouldEnforceCompanyFirstMessageBeforeCallsAndPersistCallAuditMessages() {
        Long matchId = createMatchForDemo();
        var companyPrincipal = new UsernamePasswordAuthenticationToken("empresa@trabalhaki.com", null);
        var candidatePrincipal = new UsernamePasswordAuthenticationToken("candidato@trabalhaki.com", null);

        // 1. Chamada antes da primeira mensagem da empresa deve ser bloqueada
        CallSignalPayload prematureInvite = CallSignalPayload.builder()
                .type("CALL_INVITE")
                .callType("VIDEO")
                .callId("call-1")
                .build();
        assertThrows(BusinessRuleException.class,
                () -> realtimeChatController.handleCallSignal(matchId, prematureInvite, companyPrincipal));

        // 2. Empresa envia a primeira mensagem via STOMP (com moderação aplicada)
        assertThrows(ProfanityException.class,
                () -> realtimeChatController.handleChatMessage(matchId, new SendMessageRequest("Vai se foder"), companyPrincipal));

        realtimeChatController.handleChatMessage(matchId, new SendMessageRequest("Olá! Vamos conversar por vídeo?"), companyPrincipal);

        // 3. Indicador de digitação funciona sem erro
        assertDoesNotThrow(() -> realtimeChatController.handleTyping(matchId, Map.of("typing", true), candidatePrincipal));

        // 4. Fluxo completo de sinalização WebRTC (INVITE -> ACCEPT -> OFFER -> ANSWER -> ICE -> TOGGLE_MEDIA -> END)
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("CALL_INVITE").callType("VIDEO").callId("call-1").build(), companyPrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("CALL_ACCEPT").callType("VIDEO").callId("call-1").build(), candidatePrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("WEBRTC_OFFER").callType("VIDEO").callId("call-1").sdp("v=0...").sdpType("offer").build(), companyPrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("WEBRTC_ANSWER").callType("VIDEO").callId("call-1").sdp("v=0...").sdpType("answer").build(), candidatePrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("ICE_CANDIDATE").callType("VIDEO").callId("call-1").candidate("candidate:1").sdpMid("0").sdpMLineIndex(0).build(), companyPrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("TOGGLE_MEDIA").callType("VIDEO").callId("call-1").audioEnabled(false).videoEnabled(true).build(), candidatePrincipal);
        realtimeChatController.handleCallSignal(matchId, CallSignalPayload.builder()
                .type("CALL_END").callType("VIDEO").callId("call-1").durationSeconds(252).build(), companyPrincipal);

        // 5. Histórico do chat registra a mensagem da empresa + eventos de auditoria da chamada
        var conv = chatService.getConversation("empresa@trabalhaki.com", matchId);
        assertEquals(3, conv.messages().size());
        assertEquals("Olá! Vamos conversar por vídeo?", conv.messages().get(0).content());
        assertTrue(conv.messages().get(1).content().contains("Chamada de vídeo iniciada"));
        assertTrue(conv.messages().get(2).content().contains("04:12"));
    }
}
