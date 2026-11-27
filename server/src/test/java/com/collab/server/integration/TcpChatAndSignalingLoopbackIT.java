package com.collab.server.integration;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.LoginRequest;
import com.collab.common.dto.auth.RegisterRequest;
import com.collab.common.dto.chat.ChatHistoryRequest;
import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.CreateRoomRequest;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.SendChatRequest;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.MulticastActionRequest;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.http.DnsResolver;
import com.collab.common.http.SafeHttpFetcher;
import com.collab.common.http.SsrfGuard;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.protocol.tcp.TcpFrameCodec;
import com.collab.server.controller.AuthController;
import com.collab.server.controller.ChatController;
import com.collab.server.controller.PeerSignalingController;
import com.collab.server.controller.RoomController;
import com.collab.server.net.SessionRegistry;
import com.collab.server.net.TcpDispatcher;
import com.collab.server.net.TcpServer;
import com.collab.server.service.AuthService;
import com.collab.server.service.ChatService;
import com.collab.server.service.LinkPreviewService;
import com.collab.server.service.LoginRateLimiter;
import com.collab.server.service.PasswordService;
import com.collab.server.service.PeerDirectoryService;
import com.collab.server.service.RoomService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class TcpChatAndSignalingLoopbackIT {

    private HttpServer mockHttp;
    private TcpServer tcpServer;
    private int tcpPort;

    @BeforeEach
    void setUp() throws Exception {
        mockHttp = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        int httpPort = mockHttp.getAddress().getPort();
        mockHttp.createContext("/doc", exchange -> {
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().add("Content-Type", "text/html");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            byte[] html = "<html><head><title>Lab Spec</title></head></html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, html.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(html);
            }
        });
        mockHttp.start();

        var userRepo = new InMemoryTestRepos.MemUserRepo();
        var roomRepo = new InMemoryTestRepos.MemRoomRepo();
        var msgRepo = new InMemoryTestRepos.MemMessageRepo(userRepo);
        var previewRepo = new InMemoryTestRepos.MemLinkPreviewRepo();
        var fileRepo = new InMemoryTestRepos.MemFileTransferRepo();

        DnsResolver testDns = host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})};
        SafeHttpFetcher fetcher = new SafeHttpFetcher(
                new SsrfGuard(testDns),
                (target, pathAndQuery, method, timeoutMs) -> {
                    URI local = URI.create("http://127.0.0.1:" + httpPort + pathAndQuery);
                    HttpURLConnection conn = (HttpURLConnection) local.toURL().openConnection();
                    conn.setRequestMethod(method);
                    return conn;
                },
                65_536, 65_536, 2000, 2000);

        AuthService authService = new AuthService(
                userRepo,
                new PasswordService(4),
                new HmacTokenService("0123456789abcdef0123456789abcdef"),
                new LoginRateLimiter(5, Duration.ofMinutes(1))
        );
        RoomService roomService = new RoomService(roomRepo);
        ChatService chatService = new ChatService(roomRepo, msgRepo);
        LinkPreviewService linkPreviewService = new LinkPreviewService(previewRepo, roomRepo, fetcher);
        PeerDirectoryService peerService = new PeerDirectoryService(roomRepo, fileRepo);
        SessionRegistry registry = new SessionRegistry();
        var previewExecutor = Executors.newFixedThreadPool(2);

        TcpDispatcher dispatcher = new TcpDispatcher(
                new AuthController(authService, registry),
                new RoomController(roomService, registry),
                new ChatController(chatService, linkPreviewService, registry, previewExecutor),
                new PeerSignalingController(peerService, registry)
        );
        tcpServer = new TcpServer("127.0.0.1", 0, dispatcher, registry, peerService, previewExecutor);
        tcpPort = tcpServer.start();
    }

    @AfterEach
    void tearDown() {
        if (tcpServer != null) {
            tcpServer.close();
        }
        if (mockHttp != null) {
            mockHttp.stop(0);
        }
    }

    @Test
    void multiClientEndToEnd_chatRoomHistoryPreviewAndSignaling() throws Exception {
        try (TestTcpClient alice = new TestTcpClient("127.0.0.1", tcpPort);
             TestTcpClient bob = new TestTcpClient("127.0.0.1", tcpPort)) {

            alice.send(PacketEnvelope.of(MessageType.REGISTER_REQ, "",
                    new RegisterRequest("alice", "Alice", "DemoPass123!")));
            PacketEnvelope aliceReg = alice.awaitType(MessageType.REGISTER_RES);
            AuthResponse aliceAuth = aliceReg.payloadAs(AuthResponse.class);
            assertThat(aliceAuth.sessionToken()).isNotBlank();

            bob.send(PacketEnvelope.of(MessageType.REGISTER_REQ, "",
                    new RegisterRequest("bob", "Bob", "DemoPass123!")));
            bob.awaitType(MessageType.REGISTER_RES);

            alice.send(PacketEnvelope.of(MessageType.ROOM_CREATE_REQ, "",
                    new CreateRoomRequest("Socket Lab", "Multi-protocol room")));
            RoomDto room = alice.awaitType(MessageType.ROOM_CREATE_RES).payloadAs(RoomDto.class);

            bob.send(PacketEnvelope.of(MessageType.ROOM_JOIN_REQ, "", new RoomActionRequest(room.id())));
            bob.awaitType(MessageType.ROOM_JOIN_RES);

            // Chat message with URL triggers async LinkPreview broadcast
            alice.send(PacketEnvelope.of(MessageType.CHAT_SEND_REQ, "",
                    new SendChatRequest(room.id(), "Read http://preview.example.org/doc")));
            ChatMessageDto bobMsg = bob.awaitType(MessageType.CHAT_MESSAGE_EVENT).payloadAs(ChatMessageDto.class);
            assertThat(bobMsg.content()).contains("preview.example.org/doc");

            LinkPreviewDto preview = bob.awaitType(MessageType.LINK_PREVIEW_EVENT).payloadAs(LinkPreviewDto.class);
            assertThat(preview.title()).isEqualTo("Lab Spec");

            // History query
            bob.send(PacketEnvelope.of(MessageType.CHAT_HISTORY_REQ, "", new ChatHistoryRequest(room.id(), null, 20)));
            ChatHistoryResponse history = bob.awaitType(MessageType.CHAT_HISTORY_RES).payloadAs(ChatHistoryResponse.class);
            assertThat(history.messages()).hasSize(1);

            // P2P peer registration + File Offer signaling
            alice.send(PacketEnvelope.of(MessageType.PEER_REGISTER_REQ, "", new PeerRegisterRequest(40001, 40002, 40003)));
            alice.awaitType(MessageType.PEER_REGISTER_RES);
            alice.send(PacketEnvelope.of(MessageType.FILE_OFFER_REQ, "",
                    new FileOfferRequest(room.id(), null, "notes.txt", 1024L, Sha256Util.sha256Hex("abc"))));
            FileOfferEvent offer = bob.awaitType(MessageType.FILE_OFFER_EVENT).payloadAs(FileOfferEvent.class);
            assertThat(offer.senderP2pTcpPort()).isEqualTo(40001);

            // Multicast start broadcast
            alice.send(PacketEnvelope.of(MessageType.MULTICAST_START_REQ, "",
                    new MulticastActionRequest(room.id(), "Week 12 Deck")));
            MulticastInfoDto mc = bob.awaitType(MessageType.MULTICAST_START_EVENT).payloadAs(MulticastInfoDto.class);
            assertThat(mc.multicastIp()).isEqualTo(room.multicastIp());
        }

        // Verify Alice can re-login with persisted credentials
        try (TestTcpClient alice2 = new TestTcpClient("127.0.0.1", tcpPort)) {
            alice2.send(PacketEnvelope.of(MessageType.LOGIN_REQ, "", new LoginRequest("alice", "DemoPass123!")));
            AuthResponse loginRes = alice2.awaitType(MessageType.LOGIN_RES).payloadAs(AuthResponse.class);
            assertThat(loginRes.user().username()).isEqualTo("alice");
        }
    }

    private static final class TestTcpClient implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream in;
        private final DataOutputStream out;

        TestTcpClient(String host, int port) throws IOException {
            this.socket = new Socket(host, port);
            this.socket.setSoTimeout(5000);
            this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        }

        void send(PacketEnvelope envelope) throws IOException {
            TcpFrameCodec.writeFrame(out, envelope);
            out.flush();
        }

        PacketEnvelope awaitType(MessageType target) throws IOException {
            for (int i = 0; i < 15; i++) {
                PacketEnvelope env = TcpFrameCodec.readFrame(in);
                if (env.type() == target) {
                    return env;
                }
            }
            throw new AssertionError("Did not receive message type: " + target);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
