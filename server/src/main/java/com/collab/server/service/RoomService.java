package com.collab.server.service;

import com.collab.common.dto.chat.RoomDto;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.RoomNotFoundException;
import com.collab.common.validation.InputValidator;
import com.collab.server.model.RoomEntity;
import com.collab.server.repository.RoomRepository;

import java.util.List;
import java.util.Objects;
import java.util.function.LongToIntFunction;

/**
 * Business logic for room creation, membership, and multicast endpoint assignment.
 */
public final class RoomService {

    private final RoomRepository roomRepository;

    public RoomService(RoomRepository roomRepository) {
        this.roomRepository = Objects.requireNonNull(roomRepository, "roomRepository");
    }

    public RoomDto createRoom(String rawName, String rawDescription, long creatorId, int initialOnlineCount) {
        String name = InputValidator.validateRoomName(rawName);
        String desc = rawDescription == null ? "" : rawDescription.trim();
        if (desc.length() > 255) {
            desc = desc.substring(0, 255);
        }
        if (roomRepository.findByName(name).isPresent()) {
            throw new CollabException(ErrorCode.CONFLICT, "Room name already exists");
        }
        RoomEntity entity = roomRepository.create(name, desc, creatorId);
        roomRepository.addMember(entity.id(), creatorId);
        return toDto(entity, initialOnlineCount);
    }

    public RoomDto joinRoom(long roomId, long userId, int onlineCount) {
        RoomEntity entity = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException(roomId));
        roomRepository.addMember(roomId, userId);
        return toDto(entity, onlineCount);
    }

    public void leaveRoom(long roomId, long userId) {
        if (roomRepository.findById(roomId).isEmpty()) {
            throw new RoomNotFoundException(roomId);
        }
        roomRepository.removeMember(roomId, userId);
    }

    public List<RoomDto> listRooms(LongToIntFunction onlineCountProvider) {
        return roomRepository.findAll().stream()
                .map(r -> toDto(r, onlineCountProvider.applyAsInt(r.id())))
                .toList();
    }

    public RoomEntity requireRoom(long roomId) {
        return roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException(roomId));
    }

    private static RoomDto toDto(RoomEntity entity, int onlineCount) {
        return new RoomDto(
                entity.id(),
                entity.name(),
                entity.description(),
                entity.multicastIp(),
                entity.multicastPort(),
                Math.max(0, onlineCount)
        );
    }
}
