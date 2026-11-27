package com.collab.server.service;

import com.collab.common.crypto.TransferTokenUtil;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.p2p.PeerEndpointDto;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.RoomNotFoundException;
import com.collab.common.exception.ValidationException;
import com.collab.common.validation.InputValidator;
import com.collab.server.model.FileTransferEntity;
import com.collab.server.model.RoomEntity;
import com.collab.server.repository.FileTransferRepository;
import com.collab.server.repository.RoomRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates hybrid P2P peer discovery, transfer tokens, and room multicast presenter exclusivity.
 */
public final class PeerDirectoryService {

    private static final long MAX_FILE_SIZE_BYTES = 512L * 1024L * 1024L; // 512 MiB safety cap
    private static final Duration TOKEN_TTL = Duration.ofMinutes(5);

    private final RoomRepository roomRepository;
    private final FileTransferRepository fileTransferRepository;
    private final Clock clock;

    private final ConcurrentHashMap<Long, PeerEndpointDto> peerEndpoints = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ActiveTransfer> activeTransfers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, MulticastInfoDto> activePresenters = new ConcurrentHashMap<>();

    public PeerDirectoryService(RoomRepository roomRepository, FileTransferRepository fileTransferRepository) {
        this(roomRepository, fileTransferRepository, Clock.systemUTC());
    }

    public PeerDirectoryService(
            RoomRepository roomRepository,
            FileTransferRepository fileTransferRepository,
            Clock clock
    ) {
        this.roomRepository = Objects.requireNonNull(roomRepository, "roomRepository");
        this.fileTransferRepository = Objects.requireNonNull(fileTransferRepository, "fileTransferRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public PeerEndpointDto registerPeer(long userId, String username, String remoteHost, PeerRegisterRequest req) {
        validatePort(req.p2pTcpPort(), "p2pTcpPort");
        validatePort(req.udpVoicePort(), "udpVoicePort");
        validatePort(req.udpScreenPort(), "udpScreenPort");
        PeerEndpointDto dto = new PeerEndpointDto(
                userId, username, remoteHost, req.p2pTcpPort(), req.udpVoicePort(), req.udpScreenPort());
        peerEndpoints.put(userId, dto);
        return dto;
    }

    public void unregisterPeer(long userId) {
        peerEndpoints.remove(userId);
        activePresenters.entrySet().removeIf(e -> e.getValue().presenterId() == userId);
    }

    public Optional<PeerEndpointDto> findPeer(long userId) {
        return Optional.ofNullable(peerEndpoints.get(userId));
    }

    public FileOfferEvent createFileOffer(long senderId, String senderUsername, FileOfferRequest req) {
        String safeFileName = InputValidator.sanitizeFileName(req.fileName());
        if (req.fileSize() <= 0 || req.fileSize() > MAX_FILE_SIZE_BYTES) {
            throw new ValidationException("File size must be between 1 byte and 512 MiB");
        }
        if (req.sha256() == null || !req.sha256().matches("^[a-fA-F0-9]{64}$")) {
            throw new ValidationException("Valid 64-char SHA-256 hex digest is required");
        }
        ensureRoomMember(req.roomId(), senderId);
        if (req.targetUserId() != null) {
            ensureRoomMember(req.roomId(), req.targetUserId());
        }
        PeerEndpointDto senderEndpoint = peerEndpoints.get(senderId);
        if (senderEndpoint == null) {
            throw new CollabException(ErrorCode.CONFLICT, "Sender has not registered P2P ports");
        }

        String transferId = UUID.randomUUID().toString();
        String token = TransferTokenUtil.generateToken();
        Instant expiresAt = clock.instant().plus(TOKEN_TTL);
        activeTransfers.put(transferId,
                new ActiveTransfer(transferId, req.roomId(), senderId, req.targetUserId(), token, expiresAt));

        fileTransferRepository.create(new FileTransferEntity(
                transferId, req.roomId(), senderId, req.targetUserId(),
                safeFileName, req.fileSize(), req.sha256().toLowerCase(),
                "PENDING", 0L, clock.instant()
        ));

        return new FileOfferEvent(
                transferId,
                req.roomId(),
                senderId,
                senderUsername,
                req.targetUserId(),
                safeFileName,
                req.fileSize(),
                req.sha256().toLowerCase(),
                senderEndpoint.host(),
                senderEndpoint.p2pTcpPort(),
                token
        );
    }

    public long cancelTransfer(String transferId, long requesterId) {
        ActiveTransfer active = activeTransfers.get(transferId);
        if (active == null) {
            throw new CollabException(ErrorCode.NOT_FOUND, "Active transfer not found");
        }
        ensureRoomMember(active.roomId(), requesterId);
        if (active.senderId() != requesterId
                && (active.targetUserId() == null || active.targetUserId() != requesterId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Not authorized to cancel this transfer");
        }
        activeTransfers.remove(transferId);
        fileTransferRepository.updateStatus(transferId, "CANCELLED", 0L, null);
        return active.roomId();
    }

    public void validateFileRelay(String transferId, long roomId, long senderId, Long targetUserId) {
        ActiveTransfer active = activeTransfers.get(transferId);
        if (active == null || active.roomId() != roomId || active.senderId() != senderId
                || (active.targetUserId() != null && !Objects.equals(active.targetUserId(), targetUserId))
                || !validateRelayMembership(roomId, senderId, targetUserId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Not authorized to relay file chunks in room");
        }
    }

    public boolean validateRelayMembership(long roomId, long senderId, Long targetUserId) {
        if (!roomRepository.isMember(roomId, senderId)) {
            return false;
        }
        return targetUserId == null || roomRepository.isMember(roomId, targetUserId);
    }

    public MulticastInfoDto startMulticast(long roomId, long presenterId, String presenterUsername, String title) {
        RoomEntity room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException(roomId));
        if (!roomRepository.isMember(roomId, presenterId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Join room before starting presentation");
        }
        String cleanTitle = (title == null || title.isBlank()) ? "Live Presentation" : title.trim();
        MulticastInfoDto proposed = new MulticastInfoDto(
                roomId, presenterId, presenterUsername, cleanTitle,
                room.multicastIp(), room.multicastPort(), true);
        return activePresenters.compute(roomId, (id, existing) -> {
            if (existing != null && existing.presenterId() != presenterId) {
                throw new CollabException(ErrorCode.CONFLICT,
                        "Another presenter (" + existing.presenterUsername() + ") is already broadcasting");
            }
            return proposed;
        });
    }

    public MulticastInfoDto stopMulticast(long roomId, long requesterId) {
        RoomEntity room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException(roomId));
        MulticastInfoDto existing = activePresenters.get(roomId);
        if (existing != null && existing.presenterId() != requesterId) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Only the active presenter can stop broadcast");
        }
        activePresenters.remove(roomId);
        return new MulticastInfoDto(roomId, requesterId, "", "", room.multicastIp(), room.multicastPort(), false);
    }

    public void purgeExpiredTransfers() {
        Instant now = clock.instant();
        activeTransfers.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
    }

    private void ensureRoomMember(long roomId, long userId) {
        if (roomRepository.findById(roomId).isEmpty()) {
            throw new RoomNotFoundException(roomId);
        }
        if (!roomRepository.isMember(roomId, userId)) {
            throw new CollabException(ErrorCode.FORBIDDEN, "User is not a member of room " + roomId);
        }
    }

    private static void validatePort(int port, String name) {
        if (port <= 0 || port > 65535) {
            throw new ValidationException("Invalid port for " + name + ": " + port);
        }
    }

    private record ActiveTransfer(
            String transferId, long roomId, long senderId, Long targetUserId, String token, Instant expiresAt) {
    }
}
