package com.collab.server.net;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.p2p.FileCancelRequest;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.MediaEndRequest;
import com.collab.common.dto.p2p.MediaInviteEvent;
import com.collab.common.dto.p2p.MediaInviteRequest;
import com.collab.common.dto.p2p.MediaRelayPacketDto;
import com.collab.common.dto.p2p.MediaResponseRequest;
import com.collab.common.dto.p2p.MulticastActionRequest;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.server.controller.AuthController;
import com.collab.server.controller.ChatController;
import com.collab.server.controller.PeerSignalingController;
import com.collab.server.controller.RoomController;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.RoomEntity;
import com.collab.server.repository.FileTransferRepository;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.RoomRepository;
import com.collab.server.rmi.QuizRemoteServiceImpl;
import com.collab.server.service.AuthService;
import com.collab.server.service.ChatService;
import com.collab.server.service.LinkPreviewService;
import com.collab.server.service.PeerDirectoryService;
import com.collab.server.service.QuizService;
import com.collab.server.service.RoomService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.rmi.RemoteException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TcpDispatchAndSignalingTest {

    @Mock private RoomRepository roomRepo;
    @Mock private FileTransferRepository fileRepo;
    @Mock private AuthService authService;
    @Mock private ChatService chatService;
    @Mock private LinkPreviewService linkPreviewService;

    @Test
    void tcpDispatcher_routesAuthHeartbeatLogoutLeaveAndErrorMapping() {
        SessionRegistry registry = new SessionRegistry();
        RoomService roomService = new RoomService(roomRepo);
        PeerDirectoryService peerService = new PeerDirectoryService(roomRepo, fileRepo);
        var exec = Executors.newSingleThreadExecutor();
        try {
            TcpDispatcher dispatcher = new TcpDispatcher(
                    new AuthController(authService, registry),
                    new RoomController(roomService, registry),
                    new ChatController(chatService, linkPreviewService, registry, exec),
                    new PeerSignalingController(peerService, registry)
            );

            List<PacketEnvelope> aliceOut = new ArrayList<>();
            ClientSession unauth = new ClientSession("127.0.0.1", aliceOut::add);

            // Unauthenticated room request returns UNAUTHORIZED
            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.ROOM_LIST_REQ, "", null));
            assertThat(aliceOut.get(0).type()).isEqualTo(MessageType.ERROR);
            assertThat(aliceOut.get(0).payloadAs(ErrorResponse.class).code()).isEqualTo(ErrorCode.UNAUTHORIZED);

            // Heartbeat allowed pre-auth
            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.HEARTBEAT_PING, "", null));
            assertThat(aliceOut.get(1).type()).isEqualTo(MessageType.HEARTBEAT_PONG);

            // Authenticate and test unsupported packet + logout + leave room
            aliceOut.clear();
            unauth.authenticate(new UserSummaryDto(1L, "alice", "Alice", "MEMBER"), "tok1");
            registry.bindUser(unauth);

            when(roomRepo.findById(5L)).thenReturn(Optional.of(
                    new RoomEntity(5L, "Room", "", "230.0.0.5", 5505, 1L, Instant.now())));
            registry.joinRoom(5L, unauth);

            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.ROOM_LEAVE_REQ, "tok1", new RoomActionRequest(5L)));
            assertThat(aliceOut).anyMatch(p -> p.type() == MessageType.ROOM_LEAVE_RES);
            assertThat(registry.onlineCountInRoom(5L)).isZero();

            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.LOGOUT_REQ, "tok1", null));
            assertThat(aliceOut).anyMatch(p -> p.type() == MessageType.LOGOUT_RES);

            // Session auth was revoked by LOGOUT_REQ -> subsequent requests fail with UNAUTHORIZED
            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.ROOM_LIST_REQ, "tok1", null));
            assertThat(aliceOut.get(aliceOut.size() - 1).payloadAs(ErrorResponse.class).code())
                    .isEqualTo(ErrorCode.UNAUTHORIZED);

            // Re-authenticate session to test unsupported message type + internal error mapping
            unauth.authenticate(new UserSummaryDto(1L, "alice", "Alice", "MEMBER"), "tok2");
            registry.bindUser(unauth);

            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.ERROR, "tok2", null));
            assertThat(aliceOut.get(aliceOut.size() - 1).payloadAs(ErrorResponse.class).code())
                    .isEqualTo(ErrorCode.PROTOCOL_ERROR);

            // Unexpected RuntimeException mapped cleanly without leaking stack trace
            when(roomRepo.findAll()).thenThrow(new IllegalStateException("boom"));
            dispatcher.dispatch(unauth, PacketEnvelope.of(MessageType.ROOM_LIST_REQ, "tok2", null));
            ErrorResponse err = aliceOut.get(aliceOut.size() - 1).payloadAs(ErrorResponse.class);
            assertThat(err.code()).isEqualTo(ErrorCode.INTERNAL_ERROR);
            assertThat(err.message()).isEqualTo("Internal server error");

            assertThat(registry.unregisterSession(unauth)).isEmpty();
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void peerSignalingController_handlesMediaRelayCancelAndMulticast() {
        SessionRegistry registry = new SessionRegistry();
        PeerDirectoryService peerService = new PeerDirectoryService(roomRepo, fileRepo);
        PeerSignalingController ctrl = new PeerSignalingController(peerService, registry);

        List<PacketEnvelope> aliceOut = new ArrayList<>();
        List<PacketEnvelope> bobOut = new ArrayList<>();
        ClientSession alice = new ClientSession("127.0.0.1", aliceOut::add);
        ClientSession bob = new ClientSession("127.0.0.2", bobOut::add);
        alice.authenticate(new UserSummaryDto(1L, "alice", "Alice", "MEMBER"), "t1");
        bob.authenticate(new UserSummaryDto(2L, "bob", "Bob", "MEMBER"), "t2");
        registry.bindUser(alice);
        registry.bindUser(bob);

        RoomEntity room = new RoomEntity(1L, "Lab", "", "230.0.0.1", 5501, 1L, Instant.now());
        when(roomRepo.findById(1L)).thenReturn(Optional.of(room));
        when(roomRepo.isMember(1L, 1L)).thenReturn(true);
        when(roomRepo.isMember(1L, 2L)).thenReturn(true);
        registry.joinRoom(1L, alice);
        registry.joinRoom(1L, bob);

        ctrl.handlePeerRegister(alice, PacketEnvelope.of(MessageType.PEER_REGISTER_REQ, "t1",
                new PeerRegisterRequest(40010, 40011, 40012)));
        ctrl.handlePeerRegister(bob, PacketEnvelope.of(MessageType.PEER_REGISTER_REQ, "t2",
                new PeerRegisterRequest(40020, 40021, 40022)));

        // Direct file offer, relay chunk, and cancel
        ctrl.handleFileOffer(alice, PacketEnvelope.of(MessageType.FILE_OFFER_REQ, "t1",
                new FileOfferRequest(1L, 2L, "notes.pdf", 100L, "0".repeat(64))));
        var offered = bobOut.stream()
                .filter(p -> p.type() == MessageType.FILE_OFFER_EVENT)
                .findFirst().orElseThrow().payloadAs(com.collab.common.dto.p2p.FileOfferEvent.class);

        ctrl.handleFileRelayChunk(alice, PacketEnvelope.of(MessageType.FILE_RELAY_CHUNK, "t1",
                new FileRelayChunkDto(offered.transferId(), 1L, 2L, (byte) 2, 0L, "YWJj")));
        assertThat(bobOut).anyMatch(p -> p.type() == MessageType.FILE_RELAY_CHUNK);

        ctrl.handleFileCancel(alice, PacketEnvelope.of(MessageType.FILE_CANCEL_REQ, "t1",
                new FileCancelRequest(offered.transferId(), 1L, "Stopped")));
        assertThat(bobOut).anyMatch(p -> p.type() == MessageType.FILE_CANCEL_EVENT);

        // Media invite -> response -> relay packet -> end
        ctrl.handleMediaInvite(alice, PacketEnvelope.of(MessageType.MEDIA_INVITE_REQ, "t1",
                new MediaInviteRequest(1L, 2L, true, true)));
        MediaInviteEvent invite = bobOut.stream()
                .filter(p -> p.type() == MessageType.MEDIA_INVITE_EVENT)
                .findFirst().orElseThrow().payloadAs(MediaInviteEvent.class);

        ctrl.handleMediaResponse(bob, PacketEnvelope.of(MessageType.MEDIA_RESPONSE_REQ, "t2",
                new MediaResponseRequest(invite.callId(), 1L, 1L, true)));
        assertThat(aliceOut).anyMatch(p -> p.type() == MessageType.MEDIA_RESPONSE_EVENT);

        ctrl.handleMediaRelayPacket(alice, PacketEnvelope.of(MessageType.MEDIA_RELAY_PACKET, "t1",
                new MediaRelayPacketDto(1L, 2L, "VOICE", "AA==")));
        assertThat(bobOut).anyMatch(p -> p.type() == MessageType.MEDIA_RELAY_PACKET);

        ctrl.handleMediaEnd(alice, PacketEnvelope.of(MessageType.MEDIA_END_REQ, "t1",
                new MediaEndRequest(invite.callId(), 1L)));
        assertThat(bobOut).anyMatch(p -> p.type() == MessageType.MEDIA_END_EVENT);

        // Multicast start / stop
        ctrl.handleMulticastStart(alice, PacketEnvelope.of(MessageType.MULTICAST_START_REQ, "t1",
                new MulticastActionRequest(1L, "Slides")));
        ctrl.handleMulticastStop(alice, PacketEnvelope.of(MessageType.MULTICAST_STOP_REQ, "t1",
                new MulticastActionRequest(1L, "")));
        assertThat(bobOut).anyMatch(p -> p.type() == MessageType.MULTICAST_STOP_EVENT);

        // Unauthorized peer outside room / cross-room cancel or media end throws FORBIDDEN
        when(roomRepo.isMember(1L, 99L)).thenReturn(false);
        assertThatThrownBy(() -> ctrl.handleMediaInvite(alice, PacketEnvelope.of(MessageType.MEDIA_INVITE_REQ, "t1",
                new MediaInviteRequest(1L, 99L, true, false))))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> ctrl.handleFileRelayChunk(alice, PacketEnvelope.of(MessageType.FILE_RELAY_CHUNK, "t1",
                new FileRelayChunkDto("tx-1", 1L, 99L, (byte) 2, 0L, "YWJj"))))
                .isInstanceOf(RuntimeException.class);

        ClientSession outsider = new ClientSession("127.0.0.99", new ArrayList<>()::add);
        outsider.authenticate(new UserSummaryDto(99L, "charlie", "Charlie", "MEMBER"), "t99");
        ctrl.handleFileOffer(alice, PacketEnvelope.of(MessageType.FILE_OFFER_REQ, "t1",
                new FileOfferRequest(1L, 2L, "room1.bin", 128L, "a".repeat(64))));
        var room1Offer = bobOut.stream()
                .filter(p -> p.type() == MessageType.FILE_OFFER_EVENT && "room1.bin".equals(
                        p.payloadAs(com.collab.common.dto.p2p.FileOfferEvent.class).fileName()))
                .findFirst().orElseThrow().payloadAs(com.collab.common.dto.p2p.FileOfferEvent.class);

        assertThatThrownBy(() -> ctrl.handleFileCancel(outsider, PacketEnvelope.of(MessageType.FILE_CANCEL_REQ, "t99",
                new FileCancelRequest(room1Offer.transferId(), 2L, "Hijack"))))
                .isInstanceOf(CollabException.class)
                .extracting(ex -> ((CollabException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        ClientSession bystander = new ClientSession("127.0.0.3", new ArrayList<>()::add);
        bystander.authenticate(new UserSummaryDto(3L, "dave", "Dave", "MEMBER"), "t3");
        when(roomRepo.isMember(1L, 3L)).thenReturn(true);
        assertThatThrownBy(() -> ctrl.handleFileCancel(bystander, PacketEnvelope.of(MessageType.FILE_CANCEL_REQ, "t3",
                new FileCancelRequest(room1Offer.transferId(), 1L, "Bystander"))))
                .isInstanceOf(CollabException.class)
                .hasMessageContaining("Not authorized");

        assertThatThrownBy(() -> ctrl.handleMediaEnd(outsider, PacketEnvelope.of(MessageType.MEDIA_END_REQ, "t99",
                new MediaEndRequest(invite.callId(), 1L))))
                .isInstanceOf(CollabException.class)
                .extracting(ex -> ((CollabException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void quizRemoteServiceImpl_wrapsCollabAndUnexpectedExceptions() {
        QuizRepository quizRepo = mock(QuizRepository.class);
        HmacTokenService tokens = new HmacTokenService("0123456789abcdef0123456789abcdef");
        String memberTok = tokens.issueToken(1L, "alice", "MEMBER", Duration.ofMinutes(10));
        String teacherTok = tokens.issueToken(2L, "prof", "TEACHER", Duration.ofMinutes(10));
        QuizRemoteServiceImpl rmi = new QuizRemoteServiceImpl(new QuizService(quizRepo, tokens));

        // CollabException (missing quiz / invalid token / RBAC / validation) -> RemoteException with error code and stripped stack trace
        assertThatThrownBy(() -> rmi.listActiveQuizzes("bad.token", 1L))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("UNAUTHORIZED")
                .satisfies(ex -> assertThat(ex.getStackTrace()).isEmpty());
        assertThatThrownBy(() -> rmi.createQuiz(memberTok, new CreateQuizRequest(1L, "Q", "D", 60,
                List.of(new CreateQuestionRequest("P?", List.of("A", "B"), 0, 10)))))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("FORBIDDEN");
        assertThatThrownBy(() -> rmi.createQuiz(teacherTok, new CreateQuizRequest(1L, "", "", 120, List.of())))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("VALIDATION_ERROR");
        assertThatThrownBy(() -> rmi.startQuizAttempt(memberTok, 404L))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("NOT_FOUND");
        assertThatThrownBy(() -> rmi.submitAnswers(memberTok, new QuizSubmissionDto(404L, 100L, List.of())))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("NOT_FOUND");

        // Unexpected RuntimeException -> generic RemoteException
        when(quizRepo.listActiveQuizzes(any())).thenThrow(new IllegalStateException("pool crashed"));
        assertThatThrownBy(() -> rmi.listActiveQuizzes(memberTok, 1L))
                .isInstanceOf(RemoteException.class)
                .hasMessageContaining("Quiz service error");
        when(quizRepo.createQuiz(any(), anyLong())).thenThrow(new IllegalStateException("db err"));
        assertThatThrownBy(() -> rmi.createQuiz(teacherTok, new CreateQuizRequest(1L, "Q", "D", 60,
                List.of(new CreateQuestionRequest("P?", List.of("A", "B"), 0, 10)))))
                .isInstanceOf(RemoteException.class);
        when(quizRepo.findQuizById(1L)).thenReturn(Optional.of(
                new QuizEntity(1L, 1L, "Q", "D", 60, 1L, true, Instant.now())));
        when(quizRepo.findQuestionsByQuizId(1L)).thenThrow(new IllegalStateException("db err"));
        assertThatThrownBy(() -> rmi.startQuizAttempt(memberTok, 1L)).isInstanceOf(RemoteException.class);
        when(quizRepo.hasUserSubmitted(1L, 1L)).thenThrow(new IllegalStateException("db err"));
        assertThatThrownBy(() -> rmi.submitAnswers(memberTok, new QuizSubmissionDto(1L, 10L, List.of())))
                .isInstanceOf(RemoteException.class);
        when(quizRepo.findLeaderboard(1L, 10)).thenThrow(new IllegalStateException("db err"));
        assertThatThrownBy(() -> rmi.getLeaderboard(memberTok, 1L, 10)).isInstanceOf(RemoteException.class);
    }
}
