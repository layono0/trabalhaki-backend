package com.trabalhaki.backend.service;

import com.trabalhaki.backend.domain.enums.JobStatus;
import com.trabalhaki.backend.domain.enums.ProcessStatus;
import com.trabalhaki.backend.domain.enums.Role;
import com.trabalhaki.backend.domain.model.ChatMessage;
import com.trabalhaki.backend.domain.model.Conversation;
import com.trabalhaki.backend.domain.model.JobMatch;
import com.trabalhaki.backend.domain.model.SelectionProcess;
import com.trabalhaki.backend.domain.model.User;
import com.trabalhaki.backend.dto.chat.ConversationResponse;
import com.trabalhaki.backend.dto.chat.SendMessageRequest;
import com.trabalhaki.backend.exception.BusinessRuleException;
import com.trabalhaki.backend.exception.ResourceNotFoundException;
import com.trabalhaki.backend.exception.UnauthorizedException;
import com.trabalhaki.backend.repository.ChatMessageRepository;
import com.trabalhaki.backend.repository.ConversationRepository;
import com.trabalhaki.backend.repository.JobMatchRepository;
import com.trabalhaki.backend.repository.SelectionProcessRepository;
import com.trabalhaki.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final JobMatchRepository jobMatchRepository;
    private final SelectionProcessRepository selectionProcessRepository;
    private final UserRepository userRepository;
    private final ContentModerationService contentModerationService;
    private final Optional<SimpMessagingTemplate> messagingTemplate;

    @Transactional(readOnly = true)
    public ConversationResponse getConversation(String userEmail, Long matchId) {
        User user = getUserByEmail(userEmail);
        JobMatch match = getMatch(matchId);
        validateParticipant(user, match);

        Conversation conversation = getOrCreateConversation(match);
        List<ChatMessage> messages = chatMessageRepository.findByConversationOrderByCreatedAtAsc(conversation);

        List<ConversationResponse.ChatMessageResponse> messageResponses = messages.stream()
                .map(this::mapToMessageResponse)
                .toList();

        return new ConversationResponse(conversation.getId(), match.getId(), messageResponses);
    }

    @Transactional
    public ConversationResponse.ChatMessageResponse sendMessage(String userEmail, Long matchId, SendMessageRequest request) {
        User user = getUserByEmail(userEmail);
        JobMatch match = getMatch(matchId);
        validateParticipant(user, match);
        assertConversationAcceptsInteraction(match, "Esta conversa foi encerrada e não aceita novas mensagens.");

        Conversation conversation = getOrCreateConversation(match);
        List<ChatMessage> existingMessages = chatMessageRepository.findByConversationOrderByCreatedAtAsc(conversation);

        // Rule 37: The company/recruiter must initiate the conversation
        if (existingMessages.isEmpty() && user.getRole() == Role.CANDIDATE) {
            throw new BusinessRuleException("A empresa responsável deve iniciar a conversa após o Match antes do candidato responder.");
        }

        contentModerationService.assertClean(request.content(), "mensagem");

        ChatMessage message = ChatMessage.builder()
                .conversation(conversation)
                .sender(user)
                .senderRole(user.getRole())
                .text(request.content().trim())
                .build();

        ChatMessage savedMessage = chatMessageRepository.save(message);
        ConversationResponse.ChatMessageResponse response = mapToMessageResponse(savedMessage);
        broadcastMessage(matchId, response);
        return response;
    }

    @Transactional(readOnly = true)
    public User assertUserInMatch(String userEmail, Long matchId) {
        User user = getUserByEmail(userEmail);
        JobMatch match = getMatch(matchId);
        validateParticipant(user, match);
        return user;
    }

    @Transactional(readOnly = true)
    public void assertCallsAllowed(String userEmail, Long matchId) {
        assertUserInMatch(userEmail, matchId);
        JobMatch match = getMatch(matchId);
        assertConversationAcceptsInteraction(match, "Esta conversa foi encerrada e não permite novas chamadas.");
        Conversation conversation = conversationRepository.findByMatch(match).orElse(null);
        boolean hasAnyMessage = conversation != null
                && !chatMessageRepository.findByConversationOrderByCreatedAtAsc(conversation).isEmpty();
        if (!hasAnyMessage) {
            throw new BusinessRuleException(
                    "Chamadas de áudio e vídeo só podem ser iniciadas após a primeira mensagem da empresa."
            );
        }
    }

    private void assertConversationAcceptsInteraction(JobMatch match, String errorMessage) {
        if (match.getJob() != null && match.getJob().getStatus() == JobStatus.CLOSED) {
            throw new BusinessRuleException(errorMessage);
        }
        ProcessStatus status = selectionProcessRepository.findByMatch(match)
                .map(SelectionProcess::getStatus)
                .orElse(ProcessStatus.MATCHED);
        if (status == ProcessStatus.REJECTED || status == ProcessStatus.WITHDRAWN) {
            throw new BusinessRuleException(errorMessage);
        }
    }

    @Transactional
    public ConversationResponse.ChatMessageResponse saveCallSystemEvent(
            String userEmail,
            Long matchId,
            String eventText
    ) {
        User user = assertUserInMatch(userEmail, matchId);
        JobMatch match = getMatch(matchId);
        Conversation conversation = getOrCreateConversation(match);

        ChatMessage message = ChatMessage.builder()
                .conversation(conversation)
                .sender(user)
                .senderRole(user.getRole())
                .text(eventText)
                .build();

        ChatMessage savedMessage = chatMessageRepository.save(message);
        ConversationResponse.ChatMessageResponse response = mapToMessageResponse(savedMessage);
        broadcastMessage(matchId, response);
        return response;
    }

    @Transactional(readOnly = true)
    public String resolveSenderDisplayName(User user, Long matchId) {
        JobMatch match = getMatch(matchId);
        return user.getRole() == Role.COMPANY
                ? match.getCompany().getName()
                : match.getCandidate().getName();
    }

    private void broadcastMessage(Long matchId, ConversationResponse.ChatMessageResponse payload) {
        messagingTemplate.ifPresent(template ->
                template.convertAndSend("/topic/matches/" + matchId + "/messages", payload)
        );
    }

    private User getUserByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado"));
    }

    private JobMatch getMatch(Long matchId) {
        return jobMatchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match não encontrado com ID: " + matchId));
    }

    private Conversation getOrCreateConversation(JobMatch match) {
        return conversationRepository.findByMatch(match)
                .orElseGet(() -> conversationRepository.save(Conversation.builder().match(match).build()));
    }

    private void validateParticipant(User user, JobMatch match) {
        if (user.getRole() == Role.CANDIDATE) {
            if (!match.getCandidate().getUser().getId().equals(user.getId())) {
                throw new UnauthorizedException("Acesso negado: você não participa deste match");
            }
        } else if (user.getRole() == Role.COMPANY) {
            if (!match.getCompany().getId().equals(user.getCompanyId())) {
                throw new UnauthorizedException("Acesso negado: sua empresa não participa deste match");
            }
        }
    }

    private ConversationResponse.ChatMessageResponse mapToMessageResponse(ChatMessage message) {
        String senderName = message.getSenderRole() == Role.COMPANY ?
                message.getConversation().getMatch().getCompany().getName() :
                message.getConversation().getMatch().getCandidate().getName();

        return new ConversationResponse.ChatMessageResponse(
                message.getId(),
                message.getSender().getId(),
                senderName,
                message.getText(),
                message.getCreatedAt(),
                message.getSenderRole()
        );
    }
}
