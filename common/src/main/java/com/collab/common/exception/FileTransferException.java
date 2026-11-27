package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when P2P or relay file transfer verification, resumption, or streaming fails.
 */
public class FileTransferException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public FileTransferException(String message) {
        super(ErrorCode.TRANSFER_ERROR, message);
    }

    public FileTransferException(String message, Throwable cause) {
        super(ErrorCode.TRANSFER_ERROR, message, cause);
    }
}
