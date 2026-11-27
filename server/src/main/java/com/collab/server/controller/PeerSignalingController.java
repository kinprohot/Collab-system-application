package com.collab.server.controller;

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
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.ValidationException;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.server.net.ClientSession;
import com.collab.server.net.SessionRegistry;
import com.collab.server.service.PeerDirectoryService;

import java.util.Objects;
import java.util.UUID;

/**
 * TCP signaling controller for P2P endpoint registration, file offer/relay/cancel,
 * UDP voice/screen call setup/teardown, and multicast presentation control.
 */
public final class PeerSignalingController {

    private static final int MAX_RELAY_BASE64_LEN = 16_384;

    private final PeerDirectoryService peerDirectoryService;
    private final SessionRegistry sessionRegistry;

    public PeerSignalingController(PeerDirectoryService peerDirectoryService, SessionRegistry sessionRegistry) {
        this.peerDirectoryService = Objects.requireNonNull(peerDirectoryService, "peerDirectoryService");
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry, "sessionRegistry");
    }

    public void handleSessionLogout(ClientSession session) {
        if (session.isAuthenticated()) {
            long userId = session.getUser().userId();
            if (sessionRegistry.isCurrentUserSession(userId, session)) {
                peerDirectoryService.unregisterPeer(userId);
            }
        }
        sessionRegistry.unregisterSession(session);
        session.clearAuth();
    }

    public void handlePeerRegister(ClientSession session, PacketEnvelope req) {
        PeerRegisterRequest body = req.payloadAs(PeerRegisterRequest.class);
        PeerEndpointDto endpoint = peerDirectoryService.registerPeer(
                session.getUser().userId(), session.getUser().username(), session.getRemoteIp(), body);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.PEER_REGISTER_RES, endpoint));
    }

    public void handleFileOffer(ClientSession session, PacketEnvelope req) {
        FileOfferRequest body = req.payloadAs(FileOfferRequest.class);
        FileOfferEvent event = peerDirectoryService.createFileOffer(
                session.getUser().userId(), session.getUser().username(), body);
        PacketEnvelope out = PacketEnvelope.of(MessageType.FILE_OFFER_EVENT, "", event);
        if (body.targetUserId() != null) {
            sessionRegistry.sendToUser(body.targetUserId(), out);
        } else {
            sessionRegistry.broadcastToRoom(body.roomId(), out);
        }
    }

    public void handleFileCancel(ClientSession session, PacketEnvelope req) {
        FileCancelRequest body = req.payloadAs(FileCancelRequest.class);
        long verifiedRoomId = peerDirectoryService.cancelTransfer(body.transferId(), session.getUser().userId());
        FileCancelRequest canonical = new FileCancelRequest(body.transferId(), verifiedRoomId, body.reason());
        sessionRegistry.broadcastToRoom(verifiedRoomId,
                PacketEnvelope.of(MessageType.FILE_CANCEL_EVENT, "", canonical));
    }

    public void handleFileRelayChunk(ClientSession session, PacketEnvelope req) {
        FileRelayChunkDto body = req.payloadAs(FileRelayChunkDto.class);
        peerDirectoryService.validateFileRelay(
                body.transferId(), body.roomId(), session.getUser().userId(), body.targetUserId());
        sessionRegistry.sendToUser(body.targetUserId(),
                PacketEnvelope.of(MessageType.FILE_RELAY_CHUNK, "", body));
    }

    public void handleMediaInvite(ClientSession session, PacketEnvelope req) {
        MediaInviteRequest body = req.payloadAs(MediaInviteRequest.class);
        long callerId = session.getUser().userId();
        if (!peerDirectoryService.validateRelayMembership(body.roomId(), callerId, body.targetUserId())) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Peers must share the room");
        }
        PeerEndpointDto callerEp = peerDirectoryService.findPeer(callerId)
                .orElseThrow(() -> new CollabException(ErrorCode.CONFLICT, "Caller P2P ports not registered"));

        MediaInviteEvent event = new MediaInviteEvent(
                UUID.randomUUID().toString(),
                body.roomId(),
                callerId,
                session.getUser().username(),
                body.targetUserId(),
                body.voice(),
                body.screenShare(),
                callerEp.host(),
                callerEp.udpVoicePort(),
                callerEp.udpScreenPort()
        );
        PacketEnvelope out = PacketEnvelope.of(MessageType.MEDIA_INVITE_EVENT, "", event);
        if (body.targetUserId() != null) {
            sessionRegistry.sendToUser(body.targetUserId(), out);
        } else {
            sessionRegistry.broadcastToRoom(body.roomId(), out);
        }
    }

    public void handleMediaResponse(ClientSession session, PacketEnvelope req) {
        MediaResponseRequest body = req.payloadAs(MediaResponseRequest.class);
        long responderId = session.getUser().userId();
        if (!peerDirectoryService.validateRelayMembership(body.roomId(), responderId, body.callerId())) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Peers must share the room");
        }
        PeerEndpointDto ep = peerDirectoryService.findPeer(responderId)
                .orElse(new PeerEndpointDto(responderId, session.getUser().username(),
                        session.getRemoteIp(), 0, 0, 0));
        MediaResponseEvent event = new MediaResponseEvent(
                body.callId(),
                body.roomId(),
                responderId,
                session.getUser().username(),
                body.accepted(),
                ep.host(),
                ep.udpVoicePort(),
                ep.udpScreenPort()
        );
        sessionRegistry.sendToUser(body.callerId(),
                PacketEnvelope.of(MessageType.MEDIA_RESPONSE_EVENT, "", event));
    }

    public void handleMediaEnd(ClientSession session, PacketEnvelope req) {
        MediaEndRequest body = req.payloadAs(MediaEndRequest.class);
        if (!peerDirectoryService.validateRelayMembership(body.roomId(), session.getUser().userId(), null)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Cannot end call in unjoined room");
        }
        sessionRegistry.broadcastToRoom(body.roomId(),
                PacketEnvelope.of(MessageType.MEDIA_END_EVENT, "", body));
    }

    public void handleMediaRelayPacket(ClientSession session, PacketEnvelope req) {
        MediaRelayPacketDto body = req.payloadAs(MediaRelayPacketDto.class);
        if ((!"VOICE".equals(body.kind()) && !"SCREEN".equals(body.kind()))
                || body.payloadBase64() == null
                || body.payloadBase64().length() > MAX_RELAY_BASE64_LEN) {
            throw new ValidationException("Invalid media relay packet kind or size");
        }
        if (!peerDirectoryService.validateRelayMembership(
                body.roomId(), session.getUser().userId(), body.targetUserId())) {
            return;
        }
        PacketEnvelope out = PacketEnvelope.of(MessageType.MEDIA_RELAY_PACKET, "", body);
        if (body.targetUserId() != null) {
            sessionRegistry.sendToUser(body.targetUserId(), out);
        } else {
            sessionRegistry.broadcastToRoom(body.roomId(), out);
        }
    }

    public void handleMulticastStart(ClientSession session, PacketEnvelope req) {
        MulticastActionRequest body = req.payloadAs(MulticastActionRequest.class);
        MulticastInfoDto info = peerDirectoryService.startMulticast(
                body.roomId(), session.getUser().userId(), session.getUser().username(), body.title());
        sessionRegistry.broadcastToRoom(body.roomId(),
                PacketEnvelope.of(MessageType.MULTICAST_START_EVENT, "", info));
    }

    public void handleMulticastStop(ClientSession session, PacketEnvelope req) {
        MulticastActionRequest body = req.payloadAs(MulticastActionRequest.class);
        MulticastInfoDto info = peerDirectoryService.stopMulticast(body.roomId(), session.getUser().userId());
        sessionRegistry.broadcastToRoom(body.roomId(),
                PacketEnvelope.of(MessageType.MULTICAST_STOP_EVENT, "", info));
    }
}
