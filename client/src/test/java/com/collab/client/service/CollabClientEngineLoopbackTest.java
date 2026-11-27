package com.collab.client.service;

import com.collab.common.config.AppConfig;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.RoomListResponse;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.MediaInviteEvent;
import com.collab.common.dto.p2p.MediaResponseEvent;
import com.collab.common.dto.p2p.PeerEndpointDto;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuestionDto;
import com.collab.common.dto.quiz.QuizAnswerDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileOp;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.protocol.tcp.TcpFrameCodec;
import com.collab.common.rmi.QuizRemoteService;
import com.collab.common.rmi.RmiFilterFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CollabClientEngineLoopbackTest {

    @TempDir
    Path tempDir;

    private ServerSocket mockTcpServer;
    private Registry rmiRegistry;
    private QuizRemoteService rmiImpl;

    @AfterEach
    void tearDown() throws Exception {
        if (mockTcpServer != null && !mockTcpServer.isClosed()) {
            mockTcpServer.close();
        }
        if (rmiImpl != null) {
            UnicastRemoteObject.unexportObject(rmiImpl, true);
        }
        if (rmiRegistry != null) {
            UnicastRemoteObject.unexportObject(rmiRegistry, true);
        }
    }

    @Test
    void engine_endToEndTcpRmiP2pRelayMulticastAndDisconnect() throws Exception {
        RmiFilterFactory.installJvmGlobalQuizFilters();
        System.setProperty("java.rmi.server.hostname", "127.0.0.1");

        int rmiPort;
        try (ServerSocket ss = new ServerSocket(0)) {
            rmiPort = ss.getLocalPort();
        }
        rmiImpl = new MockQuizService();
        QuizRemoteService stub = (QuizRemoteService) UnicastRemoteObject.exportObject(
                rmiImpl, 0, null, null, RmiFilterFactory.createStrictQuizFilter());
        rmiRegistry = LocateRegistry.createRegistry(rmiPort);
        rmiRegistry.rebind(QuizRemoteService.BINDING_NAME, stub);

        BlockingQueue<MessageType> observedOneWays = new LinkedBlockingQueue<>();
        AtomicReference<Socket> serverAcceptedSocket = new AtomicReference<>();

        mockTcpServer = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        int tcpPort = mockTcpServer.getLocalPort();

        Thread acceptLoop = new Thread(() -> {
            while (!mockTcpServer.isClosed()) {
                try {
                    Socket client = mockTcpServer.accept();
                    serverAcceptedSocket.set(client);
                    handleMockConnection(client, observedOneWays);
                } catch (Exception ignored) {
                }
            }
        }, "mock-tcp-accept");
        acceptLoop.setDaemon(true);
        acceptLoop.start();

        Path downloadDir = tempDir.resolve("downloads");
        AppConfig cfg = new AppConfig(Map.of(
                "DOWNLOAD_DIR", downloadDir.toString(),
                "MULTICAST_INTERFACE", "loopback"
        ));

        CountDownLatch eventLatch = new CountDownLatch(1);
        CountDownLatch disconnectLatch = new CountDownLatch(1);

        try (CollabClientEngine engine = new CollabClientEngine(cfg)) {
            engine.addTcpEventListener(env -> {
                if (env.type() == MessageType.CHAT_MESSAGE_EVENT) {
                    eventLatch.countDown();
                    throw new RuntimeException("simulated UI listener exception");
                }
            });
            engine.addDisconnectListener(reason -> disconnectLatch.countDown());

            assertThatThrownBy(() -> engine.sendMulticastAnnouncement(1, "not active"))
                    .isInstanceOf(IOException.class);
            assertThatThrownBy(() -> engine.sendMulticastSlide(1, new byte[]{1}))
                    .isInstanceOf(IOException.class);

            AuthResponse auth = engine.connectAndAuthenticate(
                    "127.0.0.1", tcpPort, "127.0.0.1", rmiPort,
                    "alice", "Alice", "StrongPass1!", true).get(5, TimeUnit.SECONDS);
            assertThat(auth.user().username()).isEqualTo("alice");

            List<RoomDto> rooms = engine.listRooms().get(5, TimeUnit.SECONDS);
            assertThat(rooms).hasSize(1);
            RoomDto created = engine.createRoom("Lab", "Desc").get(5, TimeUnit.SECONDS);
            assertThat(created.name()).isEqualTo("Lab");
            RoomDto joined = engine.joinRoom(1L).get(5, TimeUnit.SECONDS);
            assertThat(joined.id()).isEqualTo(1L);

            // Failure response -> CollabException
            assertThatThrownBy(() -> engine.joinRoom(999L).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("Room missing");

            engine.sendChatMessage(1L, "Hello world");
            assertThat(eventLatch.await(5, TimeUnit.SECONDS)).isTrue();
            ChatHistoryResponse hist = engine.loadHistory(1L, null, 20).get(5, TimeUnit.SECONDS);
            assertThat(hist.messages()).hasSize(1);

            // P2P File Offer, direct download, cancel, and relay fallback
            Path sourceFile = tempDir.resolve("upload.txt");
            byte[] fileBytes = "P2P Direct Transfer Content".getBytes(StandardCharsets.UTF_8);
            Files.write(sourceFile, fileBytes);
            FileOfferEvent localOffer = engine.offerFile(1L, null, sourceFile).get(5, TimeUnit.SECONDS);
            FileOfferEvent remoteStyleOffer = new FileOfferEvent(
                    "tx-p2p", 1L, 1L, "alice", null, "upload.txt", fileBytes.length,
                    localOffer.sha256(), "127.0.0.1", localOffer.senderP2pTcpPort(), "tok-1");
            engine.registerHostedOffer(remoteStyleOffer, sourceFile);
            Path downloaded = engine.downloadOffer(remoteStyleOffer, new AtomicBoolean(false), null)
                    .get(5, TimeUnit.SECONDS);
            assertThat(Files.readAllBytes(downloaded)).isEqualTo(fileBytes);

            // Relay fallback verification
            String relayTxt = "Relayed file payload";
            FileOfferEvent relayOffer = new FileOfferEvent(
                    "tx-relay", 1L, 2L, "bob", 1L, "relayed.txt", relayTxt.length(),
                    Sha256Util.sha256Hex(relayTxt), "127.0.0.1", 1, "tok-2");
            engine.rememberOffer(relayOffer);
            AtomicReference<String> relayDoneMsg = new AtomicReference<>();
            engine.handleRelayedFileChunk(new FileRelayChunkDto(
                    "tx-relay", 1L, 1L, P2PFileOp.DATA.code(), 0L,
                    Base64.getEncoder().encodeToString(relayTxt.getBytes(StandardCharsets.UTF_8))), null);
            engine.handleRelayedFileChunk(new FileRelayChunkDto(
                    "tx-relay", 1L, 1L, P2PFileOp.EOF.code(), relayTxt.length(), ""), relayDoneMsg::set);
            assertThat(relayDoneMsg.get()).contains("Relay download verified");
            assertThat(Files.readString(downloadDir.resolve("relayed.txt"))).isEqualTo(relayTxt);

            engine.cancelFileTransfer("tx-relay", 1L, "Done");

            // Media signaling & transport lifecycle (audio/screen disabled in headless/mic-free CI)
            engine.sendMediaInvite(1L, 2L, false, false);
            engine.respondToMediaInvite(new MediaInviteEvent(
                    "call-0", 1L, 2L, "bob", 1L, false, false, "127.0.0.1", 50001, 50002), false, null);
            engine.respondToMediaInvite(new MediaInviteEvent(
                    "call-1", 1L, 2L, "bob", 1L, false, false, "127.0.0.1", 50001, 50002), true, b -> {});
            engine.handleMediaResponse(new MediaResponseEvent(
                    "call-1", 1L, 2L, "bob", false, "127.0.0.1", 0, 0), false, false, null);
            engine.handleMediaResponse(new MediaResponseEvent(
                    "call-1", 1L, 2L, "bob", true, "127.0.0.1", 0, 0), false, false, b -> {});
            engine.setVoiceMuted(true);
            engine.setScreenSharing(false);
            engine.endMediaCall(1L, "call-1");

            // Multicast listening & broadcast
            CountDownLatch mcLatch = new CountDownLatch(1);
            engine.startMulticastListening(joined, new com.collab.client.net.multicast.MulticastRoomSession.MulticastListener() {
                @Override public void onAnnouncement(int presenterId, String message) { mcLatch.countDown(); }
                @Override public void onSlideReceived(int presenterId, byte[] imageBytes) {}
            });
            engine.startMulticastBroadcast(1L, "Demo Deck");
            engine.sendMulticastAnnouncement(1, "Welcome everyone");
            assertThat(mcLatch.await(3, TimeUnit.SECONDS)).isTrue();
            engine.sendMulticastSlide(1, new byte[]{1, 2, 3, 4});
            engine.stopMulticastBroadcast(1L);
            engine.leaveRoom(1L).get(5, TimeUnit.SECONDS);

            // Edge/error paths: unknown relay offer ignored, missing file/unreachable peer rejected, login mode
            engine.handleRelayedFileChunk(new FileRelayChunkDto("unknown", 1L, 1L, P2PFileOp.DATA.code(), 0L, ""), null);
            assertThatThrownBy(() -> engine.offerFile(1L, null, tempDir.resolve("missing.bin")).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("missing.bin");
            FileOfferEvent deadPeer = new FileOfferEvent("tx-dead", 1L, 2L, "bob", 1L, "x.txt", 10L,
                    "0".repeat(64), "127.0.0.1", 1, "tok");
            assertThatThrownBy(() -> engine.downloadOffer(deadPeer, new AtomicBoolean(false), null).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("Direct P2P");
            AuthResponse loginAuth = engine.connectAndAuthenticate(
                    "127.0.0.1", tcpPort, "127.0.0.1", rmiPort,
                    "alice", "", "StrongPass1!", false).get(5, TimeUnit.SECONDS);
            assertThat(loginAuth.sessionToken()).isEqualTo("tok-alice");

            // Java RMI quiz flow + error path
            QuizSummaryDto qSummary = engine.createQuiz(new CreateQuizRequest(1L, "Net", "Desc", 60,
                    List.of(new CreateQuestionRequest("Q1?", List.of("A", "B"), 0, 10)))).get(5, TimeUnit.SECONDS);
            assertThat(engine.listQuizzes(1L).get(5, TimeUnit.SECONDS)).hasSize(1);
            QuizDetailDto detail = engine.startQuiz(qSummary.id()).get(5, TimeUnit.SECONDS);
            assertThat(detail.questions()).hasSize(1);
            QuizResultDto result = engine.submitQuiz(new QuizSubmissionDto(
                    qSummary.id(), 1000L, List.of(new QuizAnswerDto(10L, 0)))).get(5, TimeUnit.SECONDS);
            assertThat(result.score()).isEqualTo(10);
            assertThat(engine.getLeaderboard(qSummary.id()).get(5, TimeUnit.SECONDS)).hasSize(1);
            assertThatThrownBy(() -> engine.startQuiz(404L).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("Unknown quiz");
            assertThatThrownBy(() -> engine.listQuizzes(404L).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("Remote list error");
            assertThatThrownBy(() -> engine.createQuiz(new CreateQuizRequest(1L, "FAIL", "D", 60, List.of()))
                    .get(5, TimeUnit.SECONDS)).hasMessageContaining("Remote create error");
            assertThatThrownBy(() -> engine.submitQuiz(new QuizSubmissionDto(404L, 10L, List.of()))
                    .get(5, TimeUnit.SECONDS)).hasMessageContaining("Remote submit error");
            assertThatThrownBy(() -> engine.getLeaderboard(404L).get(5, TimeUnit.SECONDS))
                    .hasMessageContaining("Remote board error");

            // Force server drop to test disconnect listener and post-disconnect guarded error paths
            serverAcceptedSocket.get().close();
            assertThat(disconnectLatch.await(5, TimeUnit.SECONDS)).isTrue();
            engine.sendChatMessage(1L, "offline");
            engine.cancelFileTransfer("tx-x", 1L, "offline");
            engine.startMulticastBroadcast(1L, "offline");
            engine.stopMulticastBroadcast(1L);
            engine.sendMediaInvite(1L, 2L, false, false);
        }
    }

    @Test
    void engine_logoutQuietlyAndRelayErrorHandling() throws Exception {
        BlockingQueue<MessageType> observedOneWays = new LinkedBlockingQueue<>();
        mockTcpServer = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        int tcpPort = mockTcpServer.getLocalPort();
        Thread acceptLoop = new Thread(() -> {
            while (!mockTcpServer.isClosed()) {
                try {
                    handleMockConnection(mockTcpServer.accept(), observedOneWays);
                } catch (Exception ignored) {
                }
            }
        }, "mock-tcp-logout-accept");
        acceptLoop.setDaemon(true);
        acceptLoop.start();

        Path downloadDir = tempDir.resolve("downloads-logout");
        AppConfig cfg = new AppConfig(Map.of(
                "DOWNLOAD_DIR", downloadDir.toString(),
                "MULTICAST_INTERFACE", "loopback"
        ));

        try (CollabClientEngine engine = new CollabClientEngine(cfg)) {
            engine.connectAndAuthenticate(
                    "127.0.0.1", tcpPort, "127.0.0.1", 1,
                    "alice", "Alice", "StrongPass1!", false).get(5, TimeUnit.SECONDS);

            // Out-of-bounds relay chunk must abort safely and surface FileTransferException message
            FileOfferEvent badRelayOffer = new FileOfferEvent(
                    "tx-bad-relay", 1L, 2L, "bob", 1L, "bad.bin", 10L,
                    "a".repeat(64), "127.0.0.1", 1, "tok");
            engine.rememberOffer(badRelayOffer);
            AtomicReference<String> errStatus = new AtomicReference<>();
            engine.handleRelayedFileChunk(new FileRelayChunkDto(
                    "tx-bad-relay", 1L, 1L, P2PFileOp.DATA.code(), 500L,
                    Base64.getEncoder().encodeToString("too-far".getBytes(StandardCharsets.UTF_8))), errStatus::set);
            assertThat(errStatus.get()).contains("Relay error:");

            // Corrupt EOF checksum triggers relay SHA mismatch cleanup cleanly
            FileOfferEvent badShaOffer = new FileOfferEvent(
                    "tx-bad-sha", 1L, 2L, "bob", 1L, "corrupt.bin", 3L,
                    "b".repeat(64), "127.0.0.1", 1, "tok");
            engine.rememberOffer(badShaOffer);
            AtomicReference<String> shaErr = new AtomicReference<>();
            engine.handleRelayedFileChunk(new FileRelayChunkDto(
                    "tx-bad-sha", 1L, 1L, P2PFileOp.DATA.code(), 0L,
                    Base64.getEncoder().encodeToString("abc".getBytes(StandardCharsets.UTF_8))), null);
            engine.handleRelayedFileChunk(new FileRelayChunkDto(
                    "tx-bad-sha", 1L, 1L, P2PFileOp.EOF.code(), 3L, ""), shaErr::set);
            assertThat(shaErr.get()).contains("Relay error:");

            // Start & stop media streaming lifecycle and logout cleanly
            engine.startMediaStreaming("127.0.0.1", 0, 0, 1, false, false, null);
            engine.startMediaStreaming("127.0.0.1", 0, 0, 1, false, false, null); // second call is idempotent
            engine.endMediaCall(1L, "call-cleanup");

            engine.logoutQuietly();
            MessageType firstOneWay = observedOneWays.poll(3, TimeUnit.SECONDS);
            assertThat(firstOneWay).isEqualTo(MessageType.LOGOUT_REQ);
        }

        // Connection refusal wraps underlying error cleanly
        try (CollabClientEngine offline = new CollabClientEngine(cfg)) {
            assertThatThrownBy(() -> offline.connectAndAuthenticate(
                    "127.0.0.1", 1, "127.0.0.1", 1, "alice", "Alice", "StrongPass1!", false)
                    .get(5, TimeUnit.SECONDS))
                    .isInstanceOf(Exception.class);
            offline.logoutQuietly();
        }
    }

    private static void handleMockConnection(Socket socket, BlockingQueue<MessageType> observedOneWays) {
        Thread t = new Thread(() -> {
            try (Socket s = socket) {
                var in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                var out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                RoomDto room1 = new RoomDto(1L, "Lab", "Desc", "230.0.0.1", 5501, 1);
                while (!s.isClosed()) {
                    PacketEnvelope req = TcpFrameCodec.readFrame(in);
                    switch (req.type()) {
                        case REGISTER_REQ, LOGIN_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), req.type() == MessageType.REGISTER_REQ
                                        ? MessageType.REGISTER_RES : MessageType.LOGIN_RES,
                                new AuthResponse(new UserSummaryDto(1L, "alice", "Alice", "MEMBER"), "tok-alice", 9999999999L)));
                        case PEER_REGISTER_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), MessageType.PEER_REGISTER_RES,
                                new PeerEndpointDto(1L, "alice", "127.0.0.1", 40000, 40001, 40002)));
                        case ROOM_LIST_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), MessageType.ROOM_LIST_RES, new RoomListResponse(List.of(room1))));
                        case ROOM_CREATE_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), MessageType.ROOM_CREATE_RES, room1));
                        case ROOM_JOIN_REQ -> {
                            long rid = req.payloadAs(com.collab.common.dto.chat.RoomActionRequest.class).roomId();
                            if (rid == 999L) {
                                send(out, PacketEnvelope.replyTo(req.requestId(), MessageType.ERROR,
                                        new ErrorResponse(ErrorCode.NOT_FOUND, "Room missing")));
                            } else {
                                send(out, PacketEnvelope.replyTo(req.requestId(), MessageType.ROOM_JOIN_RES, room1));
                            }
                        }
                        case ROOM_LEAVE_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), MessageType.ROOM_LEAVE_RES, req.payloadAs(com.collab.common.dto.chat.RoomActionRequest.class)));
                        case CHAT_SEND_REQ -> send(out, PacketEnvelope.of(
                                MessageType.CHAT_MESSAGE_EVENT, "",
                                new ChatMessageDto(101L, 1L, 1L, "alice", "Alice", "TEXT", "Hello world", 100L)));
                        case CHAT_HISTORY_REQ -> send(out, PacketEnvelope.replyTo(
                                req.requestId(), MessageType.CHAT_HISTORY_RES,
                                new ChatHistoryResponse(1L, List.of(
                                        new ChatMessageDto(101L, 1L, 1L, "alice", "Alice", "TEXT", "Hello world", 100L)), false)));
                        default -> observedOneWays.offer(req.type());
                    }
                }
            } catch (Exception ignored) {
            }
        }, "mock-tcp-worker");
        t.setDaemon(true);
        t.start();
    }

    private static synchronized void send(DataOutputStream out, PacketEnvelope env) throws Exception {
        TcpFrameCodec.writeFrame(out, env);
        out.flush();
    }

    private static final class MockQuizService implements QuizRemoteService {
        private final QuizSummaryDto summary = new QuizSummaryDto(1L, 1L, "Net", "Desc", 60, 1);

        @Override
        public List<QuizSummaryDto> listActiveQuizzes(String sessionToken, Long roomId) throws RemoteException {
            if (Long.valueOf(404L).equals(roomId)) {
                throw new RemoteException("Remote list error");
            }
            return List.of(summary);
        }

        @Override
        public QuizSummaryDto createQuiz(String sessionToken, CreateQuizRequest request) throws RemoteException {
            if ("FAIL".equals(request.title())) {
                throw new RemoteException("Remote create error");
            }
            return summary;
        }

        @Override
        public QuizDetailDto startQuizAttempt(String sessionToken, long quizId) throws RemoteException {
            if (quizId == 404L) {
                throw new RemoteException("Unknown quiz");
            }
            return new QuizDetailDto(summary, List.of(new QuestionDto(10L, 1, "Q1?", List.of("A", "B"), 10)));
        }

        @Override
        public QuizResultDto submitAnswers(String sessionToken, QuizSubmissionDto submission) throws RemoteException {
            if (submission.quizId() == 404L) {
                throw new RemoteException("Remote submit error");
            }
            return new QuizResultDto(1L, 99L, 10, 10, 1, 1, submission.durationMs());
        }

        @Override
        public List<LeaderboardEntryDto> getLeaderboard(String sessionToken, long quizId, int limit)
                throws RemoteException {
            if (quizId == 404L) {
                throw new RemoteException("Remote board error");
            }
            return List.of(new LeaderboardEntryDto(1, 1L, "alice", "Alice", 10, 10, 1000L, 1700000L));
        }
    }
}
