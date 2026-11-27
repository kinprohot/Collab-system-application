package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when a requested room or entity cannot be found.
 */
public class RoomNotFoundException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public RoomNotFoundException(long roomId) {
        super(ErrorCode.NOT_FOUND, "Room not found: " + roomId);
    }

    public RoomNotFoundException(String message) {
        super(ErrorCode.NOT_FOUND, message);
    }
}
