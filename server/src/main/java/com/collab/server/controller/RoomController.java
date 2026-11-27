package com.collab.server.controller;

import com.collab.common.dto.chat.CreateRoomRequest;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.RoomListResponse;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.server.net.ClientSession;
import com.collab.server.net.SessionRegistry;
import com.collab.server.service.RoomService;

import java.util.List;
import java.util.Objects;

public final class RoomController {

    private final RoomService roomService;
    private final SessionRegistry sessionRegistry;

    public RoomController(RoomService roomService, SessionRegistry sessionRegistry) {
        this.roomService = Objects.requireNonNull(roomService, "roomService");
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry, "sessionRegistry");
    }

    public void handleCreateRoom(ClientSession session, PacketEnvelope req) {
        CreateRoomRequest body = req.payloadAs(CreateRoomRequest.class);
        RoomDto created = roomService.createRoom(body.name(), body.description(), session.getUser().userId(), 1);
        sessionRegistry.joinRoom(created.id(), session);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.ROOM_CREATE_RES, created));
    }

    public void handleListRooms(ClientSession session, PacketEnvelope req) {
        List<RoomDto> rooms = roomService.listRooms(sessionRegistry::onlineCountInRoom);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.ROOM_LIST_RES, new RoomListResponse(rooms)));
    }

    public void handleJoinRoom(ClientSession session, PacketEnvelope req) {
        RoomActionRequest body = req.payloadAs(RoomActionRequest.class);
        int count = sessionRegistry.onlineCountInRoom(body.roomId()) + 1;
        RoomDto joined = roomService.joinRoom(body.roomId(), session.getUser().userId(), count);
        sessionRegistry.joinRoom(joined.id(), session);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.ROOM_JOIN_RES, joined));
    }

    public void handleLeaveRoom(ClientSession session, PacketEnvelope req) {
        RoomActionRequest body = req.payloadAs(RoomActionRequest.class);
        roomService.leaveRoom(body.roomId(), session.getUser().userId());
        sessionRegistry.leaveRoom(body.roomId(), session);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.ROOM_LEAVE_RES, body));
    }
}
