package com.collab.server.integration;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.dto.auth.RegisterRequest;
import com.collab.common.dto.chat.CreateRoomRequest;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.SendChatRequest;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.http.SafeHttpFetcher;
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
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MultiClientSoakIT {

    @Test
    void concurrentClients_chatRelayAndAbruptDisconnectCleanSessions() throws Exception {
        var userRepo = new InMemoryTestRepos.MemUserRepo();
        var roomRepo = new InMemoryTestRepos.MemRoomRepo();
        var msgRepo = new InMemoryTestRepos.MemMessageRepo(userRepo);
        var previewRepo = new InMemoryTestRepos.MemLinkPreviewRepo();
        var fileRepo = new InMemoryTestRepos.MemFileTransferRepo();

        SafeHttpFetcher fetcher = new SafeHttpFetcher();

        AuthService authService = new AuthService(
                userRepo, new PasswordService(4),
                new HmacTokenService("0123456789abcdef0123456789abcdef"),
                new LoginRateLimiter(20, Duration.ofMinutes(1)));
        RoomService roomService = new RoomService(roomRepo);
        ChatService chatService = new ChatService(roomRepo, msgRepo);
        LinkPreviewService linkService = new LinkPreviewService(previewRepo, roomRepo, fetcher);
        PeerDirectoryService peerService = new PeerDirectoryService(roomRepo, fileRepo);
        SessionRegistry registry = new SessionRegistry();
        var bgExec = Executors.newFixedThreadPool(2);

        TcpDispatcher dispatcher = new TcpDispatcher(
                new AuthController(authService, registry),
                new RoomController(roomService, registry),
                new ChatController(chatService, linkService, registry, bgExec),
                new PeerSignalingController(peerService, registry)
        );

        try (TcpServer server = new TcpServer("127.0.0.1", 0, dispatcher, registry, peerService, bgExec)) {
            int port = server.start();

            // Client 0 creates room & registers for P2P relay check
            Socket hostSock = new Socket("127.0.0.1", port);
            hostSock.setSoTimeout(5000);
            DataOutputStream hostOut = new DataOutputStream(new BufferedOutputStream(hostSock.getOutputStream()));
            DataInputStream hostIn = new DataInputStream(new BufferedInputStream(hostSock.getInputStream()));

            TcpFrameCodec.writeFrame(hostOut, PacketEnvelope.of(MessageType.REGISTER_REQ, "",
                    new RegisterRequest("leader", "Leader", "DemoPass123!")));
            hostOut.flush();
            var leaderReg = TcpFrameCodec.readFrame(hostIn);
            assertThat(leaderReg.type()).isEqualTo(MessageType.REGISTER_RES);

            TcpFrameCodec.writeFrame(hostOut, PacketEnvelope.of(MessageType.PEER_REGISTER_REQ, "",
                    new PeerRegisterRequest(41000, 41001, 41002)));
            hostOut.flush();
            awaitType(hostIn, MessageType.PEER_REGISTER_RES);

            TcpFrameCodec.writeFrame(hostOut, PacketEnvelope.of(MessageType.ROOM_CREATE_REQ, "",
                    new CreateRoomRequest("SoakRoom", "Concurrency test")));
            hostOut.flush();
            RoomDto room = awaitType(hostIn, MessageType.ROOM_CREATE_RES).payloadAs(RoomDto.class);

            // Spawn 7 concurrent workers joining, sending 3 messages each, and dropping abruptly
            int workers = 7;
            var workerExec = Executors.newFixedThreadPool(workers);
            CountDownLatch ready = new CountDownLatch(workers);
            List<Future<?>> futures = new ArrayList<>();
            long firstTargetUserId = -1L;

            for (int i = 0; i < workers; i++) {
                final int idx = i;
                futures.add(workerExec.submit(() -> {
                    try (Socket s = new Socket("127.0.0.1", port)) {
                        s.setSoTimeout(5000);
                        var out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                        var in = new DataInputStream(new BufferedInputStream(s.getInputStream()));

                        TcpFrameCodec.writeFrame(out, PacketEnvelope.of(MessageType.REGISTER_REQ, "",
                                new RegisterRequest("user_" + idx, "User " + idx, "DemoPass123!")));
                        out.flush();
                        awaitType(in, MessageType.REGISTER_RES);

                        TcpFrameCodec.writeFrame(out, PacketEnvelope.of(MessageType.ROOM_JOIN_REQ, "",
                                new RoomActionRequest(room.id())));
                        out.flush();
                        awaitType(in, MessageType.ROOM_JOIN_RES);

                        ready.countDown();
                        ready.await(5, TimeUnit.SECONDS);

                        for (int m = 0; m < 3; m++) {
                            TcpFrameCodec.writeFrame(out, PacketEnvelope.of(MessageType.CHAT_SEND_REQ, "",
                                    new SendChatRequest(room.id(), "msg-" + idx + "-" + m)));
                            out.flush();
                        }
                        TcpFrameCodec.writeFrame(out, PacketEnvelope.of(MessageType.LOGOUT_REQ, "", null));
                        out.flush();
                        awaitType(in, MessageType.LOGOUT_RES);
                        return null;
                    }
                }));
            }

            for (Future<?> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
            workerExec.shutdownNow();

            // Verify File Relay forwarding path end-to-end when target exists
            TcpFrameCodec.writeFrame(hostOut, PacketEnvelope.of(MessageType.FILE_OFFER_REQ, "",
                    new FileOfferRequest(room.id(), null, "relay.txt", 5L,
                            com.collab.common.crypto.Sha256Util.sha256Hex("hello"))));
            hostOut.flush();
            FileOfferEvent offer = awaitType(hostIn, MessageType.FILE_OFFER_EVENT).payloadAs(FileOfferEvent.class);
            firstTargetUserId = offer.senderId();
            TcpFrameCodec.writeFrame(hostOut, PacketEnvelope.of(MessageType.FILE_RELAY_CHUNK, "",
                    new FileRelayChunkDto(offer.transferId(), room.id(), firstTargetUserId, (byte) 2, 0L,
                            Base64.getEncoder().encodeToString("hello".getBytes(StandardCharsets.UTF_8)))));
            hostOut.flush();
            var relayed = awaitType(hostIn, MessageType.FILE_RELAY_CHUNK).payloadAs(FileRelayChunkDto.class);
            assertThat(relayed.transferId()).isEqualTo(offer.transferId());

            // Drain chat history to verify persisted concurrent messages (21 total)
            assertThat(msgRepo.findBefore(room.id(), null, 50)).hasSize(21);

            hostSock.close();
            // Poll briefly for server threads to finish cleanup after abrupt closes
            long deadline = System.currentTimeMillis() + 3_000L;
            while (registry.onlineCountInRoom(room.id()) > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertThat(registry.onlineCountInRoom(room.id())).isZero();
        }
    }

    private static PacketEnvelope awaitType(DataInputStream in, MessageType target) throws IOException {
        for (int i = 0; i < 200; i++) {
            PacketEnvelope env = TcpFrameCodec.readFrame(in);
            if (env.type() == target) {
                return env;
            }
            if (env.type() == MessageType.ERROR && target != MessageType.ERROR) {
                throw new AssertionError("Server returned ERROR while waiting for " + target + ": "
                        + env.payloadAs(ErrorResponse.class));
            }
        }
        throw new AssertionError("Did not receive packet type " + target);
    }
}
