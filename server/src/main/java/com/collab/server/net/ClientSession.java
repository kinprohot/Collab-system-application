package com.collab.server.net;

import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.protocol.tcp.PacketEnvelope;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Represents an authenticated or pending TCP client connection.
 */
public final class ClientSession {

    private final String remoteIp;
    private final Consumer<PacketEnvelope> sender;
    private final Set<Long> joinedRoomIds = ConcurrentHashMap.newKeySet();
    private volatile UserSummaryDto user;
    private volatile String sessionToken;
    private volatile long expiresAtEpochMs = -1L;

    public ClientSession(String remoteIp, Consumer<PacketEnvelope> sender) {
        this.remoteIp = remoteIp;
        this.sender = sender;
    }

    public String getRemoteIp() {
        return remoteIp;
    }

    public UserSummaryDto getUser() {
        return user;
    }

    public void authenticate(UserSummaryDto user, String sessionToken) {
        authenticate(user, sessionToken, -1L);
    }

    public void authenticate(UserSummaryDto user, String sessionToken, long expiresAtEpochMs) {
        this.user = user;
        this.sessionToken = sessionToken;
        this.expiresAtEpochMs = expiresAtEpochMs;
    }

    public void clearAuth() {
        this.user = null;
        this.sessionToken = null;
        this.expiresAtEpochMs = -1L;
        this.joinedRoomIds.clear();
    }

    public boolean isAuthenticated() {
        return user != null;
    }

    public boolean isExpired() {
        return expiresAtEpochMs > 0L && System.currentTimeMillis() > expiresAtEpochMs;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public Set<Long> getJoinedRoomIds() {
        return Set.copyOf(joinedRoomIds);
    }

    void addRoom(long roomId) {
        joinedRoomIds.add(roomId);
    }

    void removeRoom(long roomId) {
        joinedRoomIds.remove(roomId);
    }

    public boolean send(PacketEnvelope envelope) {
        sender.accept(envelope);
        return true;
    }
}
