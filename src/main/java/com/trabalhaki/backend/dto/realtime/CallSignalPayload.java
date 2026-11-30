package com.trabalhaki.backend.dto.realtime;

import com.trabalhaki.backend.domain.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CallSignalPayload {
    private String type;
    private String callType;
    private String callId;
    private Long matchId;
    private Long senderId;
    private String senderName;
    private Role senderRole;
    private String sdp;
    private String sdpType;
    private String candidate;
    private String sdpMid;
    private Integer sdpMLineIndex;
    private Boolean audioEnabled;
    private Boolean videoEnabled;
    private Integer durationSeconds;
    private LocalDateTime timestamp;
}
