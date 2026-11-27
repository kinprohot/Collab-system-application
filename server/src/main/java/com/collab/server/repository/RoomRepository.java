package com.collab.server.repository;

import com.collab.server.model.RoomEntity;

import java.util.List;
import java.util.Optional;

public interface RoomRepository {
    RoomEntity create(String name, String description, long createdBy);

    Optional<RoomEntity> findById(long roomId);

    Optional<RoomEntity> findByName(String name);

    List<RoomEntity> findAll();

    void addMember(long roomId, long userId);

    void removeMember(long roomId, long userId);

    boolean isMember(long roomId, long userId);
}
