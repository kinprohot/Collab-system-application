package com.collab.server.service;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.exception.AuthException;
import com.collab.server.model.MessageEntity;
import com.collab.server.model.RoomEntity;
import com.collab.server.model.UserEntity;
import com.collab.server.repository.MessageRepository;
import com.collab.server.repository.RoomRepository;
import com.collab.server.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthRoomChatServicesTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private MessageRepository messageRepository;

    private PasswordService passwordService;
    private AuthService authService;
    private RoomService roomService;
    private ChatService chatService;

    @BeforeEach
    void setUp() {
        passwordService = new PasswordService(4);
        HmacTokenService tokenService = new HmacTokenService("0123456789abcdef0123456789abcdef");
        LoginRateLimiter rateLimiter = new LoginRateLimiter(5, Duration.ofSeconds(60));
        authService = new AuthService(userRepository, passwordService, tokenService, rateLimiter);
        roomService = new RoomService(roomRepository);
        chatService = new ChatService(roomRepository, messageRepository);
    }

    @Test
    void registerAndLogin_issuesValidSessionToken() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        String hash = passwordService.hash("DemoPass123!");
        when(userRepository.create(eq("alice"), anyString(), eq("Alice"), eq("MEMBER")))
                .thenReturn(new UserEntity(1L, "alice", hash, "Alice", "MEMBER", Instant.now()));

        var auth = authService.register("alice", "Alice", "DemoPass123!");
        assertThat(auth.user().username()).isEqualTo("alice");
        assertThat(authService.verifyToken(auth.sessionToken()).userId()).isEqualTo(1L);

        when(userRepository.findByUsername("alice"))
                .thenReturn(Optional.of(new UserEntity(1L, "alice", hash, "Alice", "MEMBER", Instant.now())));
        assertThatThrownBy(() -> authService.login("alice", "WrongPass123!", "127.0.0.1"))
                .isInstanceOf(AuthException.class);
    }

    @Test
    void createAndJoinRoom_andSendMessage_validatesMembership() {
        RoomEntity room = new RoomEntity(10L, "Network Lab", "TCP/UDP", "230.0.0.10", 5510, 1L, Instant.now());
        when(roomRepository.findByName("Network Lab")).thenReturn(Optional.empty());
        when(roomRepository.create("Network Lab", "TCP/UDP", 1L)).thenReturn(room);

        RoomDto created = roomService.createRoom("Network Lab", "TCP/UDP", 1L, 1);
        assertThat(created.multicastIp()).isEqualTo("230.0.0.10");
        verify(roomRepository).addMember(10L, 1L);

        when(roomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(roomRepository.isMember(10L, 1L)).thenReturn(true);
        when(messageRepository.save(10L, 1L, "TEXT", "Check https://example.com"))
                .thenReturn(new MessageEntity(55L, 10L, 1L, "alice", "Alice", "TEXT",
                        "Check https://example.com", Instant.now()));

        ChatMessageDto sent = chatService.sendMessage(10L, 1L, "Check https://example.com");
        assertThat(sent.id()).isEqualTo(55L);
        assertThat(sent.senderUsername()).isEqualTo("alice");

        when(messageRepository.findBefore(10L, null, 51)).thenReturn(List.of(
                new MessageEntity(55L, 10L, 1L, "alice", "Alice", "TEXT", "Check https://example.com", Instant.now())
        ));
        var history = chatService.getHistory(10L, 1L, null, 50);
        assertThat(history.messages()).hasSize(1);
    }
}
