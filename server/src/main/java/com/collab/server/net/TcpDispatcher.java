package com.collab.server.net;

import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.exception.AuthException;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.server.controller.AuthController;
import com.collab.server.controller.ChatController;
import com.collab.server.controller.PeerSignalingController;
import com.collab.server.controller.RoomController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * Centralized protocol dispatcher enforcing authentication and mapping exceptions to safe responses.
 */
public final class TcpDispatcher {

    private static final Logger log = LoggerFactory.getLogger(TcpDispatcher.class);

    private final AuthController authController;
    private final RoomController roomController;
    private final ChatController chatController;
    private final PeerSignalingController signalingController;

    public TcpDispatcher(
            AuthController authController,
            RoomController roomController,
            ChatController chatController,
            PeerSignalingController signalingController
    ) {
        this.authController = Objects.requireNonNull(authController, "authController");
        this.roomController = Objects.requireNonNull(roomController, "roomController");
        this.chatController = Objects.requireNonNull(chatController, "chatController");
        this.signalingController = Objects.requireNonNull(signalingController, "signalingController");
    }

    public void dispatch(ClientSession session, PacketEnvelope req) {
        try {
            MessageType type = req.type();
            switch (type) {
                case HEARTBEAT_PING -> session.send(PacketEnvelope.replyTo(
                        req.requestId(), MessageType.HEARTBEAT_PONG, null));
                case REGISTER_REQ -> authController.handleRegister(session, req);
                case LOGIN_REQ -> authController.handleLogin(session, req);
                case LOGOUT_REQ -> {
                    requireAuth(session);
                    session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.LOGOUT_RES, null));
                    signalingController.handleSessionLogout(session);
                }
                case ROOM_CREATE_REQ -> {
                    requireAuth(session);
                    roomController.handleCreateRoom(session, req);
                }
                case ROOM_LIST_REQ -> {
                    requireAuth(session);
                    roomController.handleListRooms(session, req);
                }
                case ROOM_JOIN_REQ -> {
                    requireAuth(session);
                    roomController.handleJoinRoom(session, req);
                }
                case ROOM_LEAVE_REQ -> {
                    requireAuth(session);
                    roomController.handleLeaveRoom(session, req);
                }
                case CHAT_SEND_REQ -> {
                    requireAuth(session);
                    chatController.handleSendChat(session, req);
                }
                case CHAT_HISTORY_REQ -> {
                    requireAuth(session);
                    chatController.handleHistory(session, req);
                }
                case LINK_PREVIEW_REQ -> {
                    requireAuth(session);
                    chatController.handleLinkPreviewRequest(session, req);
                }
                case PEER_REGISTER_REQ -> {
                    requireAuth(session);
                    signalingController.handlePeerRegister(session, req);
                }
                case FILE_OFFER_REQ -> {
                    requireAuth(session);
                    signalingController.handleFileOffer(session, req);
                }
                case FILE_CANCEL_REQ -> {
                    requireAuth(session);
                    signalingController.handleFileCancel(session, req);
                }
                case FILE_RELAY_CHUNK -> {
                    requireAuth(session);
                    signalingController.handleFileRelayChunk(session, req);
                }
                case MEDIA_INVITE_REQ -> {
                    requireAuth(session);
                    signalingController.handleMediaInvite(session, req);
                }
                case MEDIA_RESPONSE_REQ -> {
                    requireAuth(session);
                    signalingController.handleMediaResponse(session, req);
                }
                case MEDIA_END_REQ -> {
                    requireAuth(session);
                    signalingController.handleMediaEnd(session, req);
                }
                case MEDIA_RELAY_PACKET -> {
                    requireAuth(session);
                    signalingController.handleMediaRelayPacket(session, req);
                }
                case MULTICAST_START_REQ -> {
                    requireAuth(session);
                    signalingController.handleMulticastStart(session, req);
                }
                case MULTICAST_STOP_REQ -> {
                    requireAuth(session);
                    signalingController.handleMulticastStop(session, req);
                }
                default -> sendError(session, req.requestId(), ErrorCode.PROTOCOL_ERROR,
                        "Unsupported message type: " + type);
            }
        } catch (CollabException ex) {
            log.debug("Request {} rejected ({}): {}", req.requestId(), ex.getErrorCode(), ex.getMessage());
            sendError(session, req.requestId(), ex.getErrorCode(), ex.getMessage());
        } catch (Exception ex) {
            log.error("Unexpected error handling request {} ({})", req.requestId(), req.type(), ex);
            sendError(session, req.requestId(), ErrorCode.INTERNAL_ERROR, "Internal server error");
        }
    }

    private static void requireAuth(ClientSession session) {
        if (!session.isAuthenticated()) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        if (session.isExpired()) {
            session.clearAuth();
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Session token expired");
        }
    }

    private static void sendError(ClientSession session, String requestId, ErrorCode code, String msg) {
        session.send(PacketEnvelope.replyTo(requestId, MessageType.ERROR, new ErrorResponse(code, msg)));
    }
}
