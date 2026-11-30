package com.trabalhaki.backend.config;

import com.trabalhaki.backend.exception.UnauthorizedException;
import com.trabalhaki.backend.security.CustomUserDetailsService;
import com.trabalhaki.backend.security.JwtTokenProvider;
import com.trabalhaki.backend.service.ChatService;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class StompJwtChannelInterceptor implements ChannelInterceptor {

    private static final Pattern MATCH_DESTINATION_PATTERN = Pattern.compile("^/(?:topic|app)/matches/(\\d+)(?:/.*)?$");

    private final JwtTokenProvider jwtTokenProvider;
    private final CustomUserDetailsService customUserDetailsService;
    private final ChatService chatService;

    public StompJwtChannelInterceptor(
            JwtTokenProvider jwtTokenProvider,
            CustomUserDetailsService customUserDetailsService,
            @Lazy ChatService chatService
    ) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.customUserDetailsService = customUserDetailsService;
        this.chatService = chatService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            String token = extractToken(accessor);
            if (token == null || !jwtTokenProvider.validateToken(token)) {
                throw new UnauthorizedException("Token JWT ausente ou inválido na conexão WebSocket.");
            }
            String email = jwtTokenProvider.getEmailFromToken(token);
            UserDetails userDetails = customUserDetailsService.loadUserByUsername(email);
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
            accessor.setUser(authentication);
            return message;
        }

        if (StompCommand.SUBSCRIBE.equals(accessor.getCommand()) || StompCommand.SEND.equals(accessor.getCommand())) {
            Principal user = accessor.getUser();
            if (user == null || user.getName() == null) {
                throw new UnauthorizedException("Conexão WebSocket não autenticada.");
            }
            String destination = accessor.getDestination();
            if (destination != null) {
                Matcher matcher = MATCH_DESTINATION_PATTERN.matcher(destination);
                if (matcher.matches()) {
                    Long matchId = Long.parseLong(matcher.group(1));
                    chatService.assertUserInMatch(user.getName(), matchId);
                }
            }
        }

        return message;
    }

    private String extractToken(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader == null) {
            authHeader = accessor.getFirstNativeHeader("authorization");
        }
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7).trim();
        }
        String rawToken = accessor.getFirstNativeHeader("token");
        return (rawToken != null && !rawToken.isBlank()) ? rawToken.trim() : null;
    }
}
