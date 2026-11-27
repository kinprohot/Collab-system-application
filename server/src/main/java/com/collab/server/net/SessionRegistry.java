package com.collab.server.net;

import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.PresenceEventDto;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry mapping active users and rooms to {@link ClientSession} instances.
 */
public final class SessionRegistry {

    private final ConcurrentHashMap<Long, ClientSession> userSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Set<ClientSession>> roomSessions = new ConcurrentHashMap<>();

    public void bindUser(ClientSession session) {
        if (session.isAuthenticated()) {
            userSessions.put(session.getUser().userId(), session);
        }
    }

    public boolean isCurrentUserSession(long userId, ClientSession session) {
        return userSessions.get(userId) == session;
    }

    public synchronized void joinRoom(long roomId, ClientSession session) {
        session.addRoom(roomId);
        roomSessions.computeIfAbsent(roomId, id -> ConcurrentHashMap.newKeySet()).add(session);
        broadcastPresence(roomId);
    }

    public synchronized void leaveRoom(long roomId, ClientSession session) {
        session.removeRoom(roomId);
        Set<ClientSession> members = roomSessions.get(roomId);
        if (members != null) {
            members.remove(session);
            if (members.isEmpty()) {
                roomSessions.remove(roomId, members);
            }
        }
        broadcastPresence(roomId);
    }

    public synchronized List<Long> unregisterSession(ClientSession session) {
        List<Long> leftRooms = new ArrayList<>(session.getJoinedRoomIds());
        if (session.isAuthenticated()) {
            userSessions.remove(session.getUser().userId(), session);
        }
        for (Long roomId : leftRooms) {
            session.removeRoom(roomId);
            Set<ClientSession> members = roomSessions.get(roomId);
            if (members != null) {
                members.remove(session);
                if (members.isEmpty()) {
                    roomSessions.remove(roomId, members);
                }
            }
            broadcastPresence(roomId);
        }
        return leftRooms;
    }

    public int onlineCountInRoom(long roomId) {
        Set<ClientSession> members = roomSessions.get(roomId);
        return members == null ? 0 : members.size();
    }

    public List<UserSummaryDto> onlineUsersInRoom(long roomId) {
        Set<ClientSession> members = roomSessions.get(roomId);
        if (members == null) {
            return List.of();
        }
        List<UserSummaryDto> list = new ArrayList<>();
        for (ClientSession s : members) {
            if (s.isAuthenticated()) {
                list.add(s.getUser());
            }
        }
        return list;
    }

    public void broadcastToRoom(long roomId, PacketEnvelope envelope) {
        Set<ClientSession> members = roomSessions.get(roomId);
        if (members == null || members.isEmpty()) {
            return;
        }
        List<ClientSession> snapshot = List.copyOf(members);
        for (ClientSession member : snapshot) {
            member.send(envelope);
        }
    }

    public boolean sendToUser(long userId, PacketEnvelope envelope) {
        ClientSession target = userSessions.get(userId);
        if (target == null) {
            return false;
        }
        target.send(envelope);
        return true;
    }

    private void broadcastPresence(long roomId) {
        PresenceEventDto event = new PresenceEventDto(roomId, onlineUsersInRoom(roomId));
        broadcastToRoom(roomId, PacketEnvelope.of(MessageType.PRESENCE_EVENT, "", event));
    }
}
