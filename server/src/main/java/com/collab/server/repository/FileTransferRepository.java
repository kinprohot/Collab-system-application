package com.collab.server.repository;

import com.collab.server.model.FileTransferEntity;

import java.util.Optional;

public interface FileTransferRepository {
    void create(FileTransferEntity entity);

    void updateStatus(String transferId, String status, long bytesTransferred, Long receiverId);

    Optional<FileTransferEntity> findById(String transferId);
}
