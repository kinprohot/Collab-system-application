package com.collab.server.repository;

import com.collab.server.model.UserEntity;

import java.util.Optional;

public interface UserRepository {
    Optional<UserEntity> findByUsername(String username);

    Optional<UserEntity> findById(long userId);

    UserEntity create(String username, String passwordHash, String displayName, String role);
}
