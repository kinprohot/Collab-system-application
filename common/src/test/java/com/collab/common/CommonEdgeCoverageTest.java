package com.collab.common;

import com.collab.common.config.AppConfig;
import com.collab.common.config.AppConfigLoader;
import com.collab.common.crypto.TransferTokenUtil;
import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.dto.auth.LoginRequest;
import com.collab.common.dto.auth.RegisterRequest;
import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.ChatHistoryRequest;
import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.CreateRoomRequest;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.LinkPreviewRequest;
import com.collab.common.dto.chat.PresenceEventDto;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.RoomListResponse;
import com.collab.common.dto.chat.SendChatRequest;
import com.collab.common.dto.p2p.FileCancelRequest;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.MediaEndRequest;
import com.collab.common.dto.p2p.MediaInviteEvent;
import com.collab.common.dto.p2p.MediaInviteRequest;
import com.collab.common.dto.p2p.MediaRelayPacketDto;
import com.collab.common.dto.p2p.MediaResponseEvent;
import com.collab.common.dto.p2p.MediaResponseRequest;
import com.collab.common.dto.p2p.MulticastActionRequest;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.p2p.PeerEndpointDto;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.exception.AuthException;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.FileTransferException;
import com.collab.common.exception.ProtocolException;
import com.collab.common.exception.RoomNotFoundException;
import com.collab.common.exception.SsrfBlockedException;
import com.collab.common.http.DnsResolver;
import com.collab.common.http.SafeHttpFetcher;
import com.collab.common.http.SsrfGuard;
import com.collab.common.protocol.tcp.JsonCodec;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.protocol.udp.MulticastPacketCodec;
import com.collab.common.protocol.udp.ScreenChunkCodec;
import com.collab.common.protocol.udp.VoicePacketCodec;
import com.collab.common.validation.InputValidator;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonEdgeCoverageTest {

    @Test
    void configDtosExceptionsAndTokens_coverEdgeCases() {
        AppConfig cfg = new AppConfig(Map.of("L", "42", "B", "true", "BAD", "xyz"));
        assertThat(cfg.getLong("L", 0L)).isEqualTo(42L);
        assertThat(cfg.getLong("MISS", 7L)).isEqualTo(7L);
        assertThat(cfg.getBoolean("B", false)).isTrue();
        assertThat(cfg.getBoolean("MISS", false)).isFalse();
        assertThatThrownBy(() -> cfg.getInt("BAD", 0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cfg.getLong("BAD", 0L)).isInstanceOf(IllegalStateException.class);
        assertThat(AppConfigLoader.loadDefault("nonexistent.properties")).isNotNull();

        assertThat(TransferTokenUtil.generateToken()).hasSizeGreaterThanOrEqualTo(32);

        CollabException ce = new CollabException(ErrorCode.CONFLICT, "conflict", new RuntimeException());
        assertThat(ce.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(new AuthException("a", new RuntimeException()).getErrorCode()).isEqualTo(ErrorCode.AUTH_FAILED);
        assertThat(new FileTransferException("f", new RuntimeException()).getErrorCode())
                .isEqualTo(ErrorCode.TRANSFER_ERROR);
        assertThat(new ProtocolException("p", new RuntimeException()).getErrorCode())
                .isEqualTo(ErrorCode.PROTOCOL_ERROR);
        assertThat(new RoomNotFoundException("r").getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(new SsrfBlockedException("s", new RuntimeException()).getErrorCode())
                .isEqualTo(ErrorCode.SSRF_BLOCKED);

        assertThat(InputValidator.validateDisplayName("Alice")).isEqualTo("Alice");
        assertThat(InputValidator.validateRoomName("Room 1")).isEqualTo("Room 1");
        assertThat(InputValidator.validateChatContent("  hi  ")).isEqualTo("hi");
        assertThatThrownBy(() -> InputValidator.validateChatContent(" "))
                .isInstanceOf(com.collab.common.exception.ValidationException.class);

        PacketEnvelope env = PacketEnvelope.of(MessageType.LOGIN_REQ, null, new LoginRequest("alice", "pass1234"));
        assertThat(env.payloadAs(LoginRequest.class).username()).isEqualTo("alice");
        assertThat(JsonCodec.toJson(new RegisterRequest("a", "A", "p"))).contains("username");
        assertThat(new ErrorResponse(ErrorCode.AUTH_FAILED, "x").message()).isEqualTo("x");

        UserSummaryDto u = new UserSummaryDto(1L, "a", "A", "MEMBER");
        assertThat(new AuthResponse(u, "t", 10L).user()).isEqualTo(u);
        assertThat(new RoomDto(1L, "r", "d", "230.0.0.1", 5501, 1).name()).isEqualTo("r");
        assertThat(new CreateRoomRequest("r", "d").name()).isEqualTo("r");
        assertThat(new RoomActionRequest(1L).roomId()).isEqualTo(1L);
        assertThat(new RoomListResponse(null).rooms()).isEmpty();
        assertThat(new ChatMessageDto(1L, 1L, 1L, "a", "A", "TEXT", "hi", 1L).content()).isEqualTo("hi");
        assertThat(new SendChatRequest(1L, "hi").roomId()).isEqualTo(1L);
        assertThat(new ChatHistoryRequest(1L, null, 20).limit()).isEqualTo(20);
        assertThat(new ChatHistoryResponse(1L, null, false).messages()).isEmpty();
        assertThat(new PresenceEventDto(1L, null).onlineUsers()).isEmpty();
        assertThat(new LinkPreviewRequest(1L, 1L, "https://example.com").url()).contains("example");
        assertThat(new LinkPreviewDto(1L, 1L, "u", "t", "d", "i", "").title()).isEqualTo("t");

        assertThat(new PeerRegisterRequest(1, 2, 3).p2pTcpPort()).isEqualTo(1);
        assertThat(new PeerEndpointDto(1L, "a", "h", 1, 2, 3).host()).isEqualTo("h");
        assertThat(new FileOfferRequest(1L, null, "f", 10L, "h").fileSize()).isEqualTo(10L);
        assertThat(new FileOfferEvent("id", 1L, 1L, "a", null, "f", 10L, "h", "ip", 1, "t").transferId())
                .isEqualTo("id");
        assertThat(new FileCancelRequest("id", 1L, "cancel").reason()).isEqualTo("cancel");
        assertThat(new FileRelayChunkDto("id", 1L, 2L, (byte) 2, 0L, "AA==").opCode()).isEqualTo((byte) 2);
        assertThat(new MediaInviteRequest(1L, null, true, false).voice()).isTrue();
        assertThat(new MediaInviteEvent("c", 1L, 1L, "a", null, true, false, "ip", 2, 3).callId()).isEqualTo("c");
        assertThat(new MediaResponseRequest("c", 1L, 1L, true).accepted()).isTrue();
        assertThat(new MediaResponseEvent("c", 1L, 2L, "b", true, "ip", 2, 3).accepted()).isTrue();
        assertThat(new MediaEndRequest("c", 1L).callId()).isEqualTo("c");
        assertThat(new MediaRelayPacketDto(1L, null, "VOICE", "AA==").kind()).isEqualTo("VOICE");
        assertThat(new MulticastActionRequest(1L, "Slide").title()).isEqualTo("Slide");
        assertThat(new MulticastInfoDto(1L, 1L, "a", "t", "230.0.0.1", 5501, true).active()).isTrue();
        assertThat(new CreateQuizRequest(1L, "T", "D", 60, List.of(
                new CreateQuestionRequest("Q", List.of("A", "B"), 0, 10))).questions()).hasSize(1);
    }

    @Test
    void udpCodecsAndFetcherRedirectFallback_coverBranches() throws Exception {
        byte[] voiceOversize = VoicePacketCodec.encode(
                new VoicePacketCodec.VoicePacket(0, 1, 1, 1L, 1L, new byte[]{1, 2}));
        voiceOversize[0] = 0; // corrupt magic
        assertThatThrownBy(() -> VoicePacketCodec.decode(voiceOversize, voiceOversize.length))
                .isInstanceOf(ProtocolException.class);

        byte[] scr = ScreenChunkCodec.encode(
                new ScreenChunkCodec.ScreenChunkPacket(0, 1, 1L, 0, 1, 1L, new byte[]{1}));
        scr[0] = 0;
        assertThatThrownBy(() -> ScreenChunkCodec.decode(scr, scr.length))
                .isInstanceOf(ProtocolException.class);

        byte[] mc = MulticastPacketCodec.encode(new MulticastPacketCodec.MulticastPacket(
                MulticastPacketCodec.MulticastType.HEARTBEAT, 1, 1, 1, 0, 1, new byte[0]));
        assertThat(MulticastPacketCodec.decode(mc, mc.length).type())
                .isEqualTo(MulticastPacketCodec.MulticastType.HEARTBEAT);

        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        int port = server.getAddress().getPort();
        try {
            server.createContext("/start", ex -> {
                ex.getResponseHeaders().add("Location", "/final");
                ex.sendResponseHeaders(301, -1);
                ex.close();
            });
            server.createContext("/final", ex -> {
                if ("HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
                    ex.sendResponseHeaders(405, -1); // test HEAD 405 -> GET fallback
                    ex.close();
                    return;
                }
                byte[] html = "<html><head><title>Final Page</title></head></html>"
                        .getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "text/html");
                ex.sendResponseHeaders(200, html.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(html);
                }
            });
            server.start();

            DnsResolver dns = host -> new InetAddress[]{
                    InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})};
            SafeHttpFetcher fetcher = new SafeHttpFetcher(
                    new SsrfGuard(dns),
                    (target, pathAndQuery, method, timeoutMs) -> {
                        URI uri = URI.create("http://127.0.0.1:" + port + pathAndQuery);
                        HttpURLConnection c = (HttpURLConnection) uri.toURL().openConnection();
                        c.setRequestMethod(method);
                        return c;
                    },
                    65_536, 65_536, 2000, 2000);
            var res = fetcher.fetchPreview("http://preview.example.org/start");
            assertThat(res.title()).isEqualTo("Final Page");
        } finally {
            server.stop(0);
        }
    }
}
