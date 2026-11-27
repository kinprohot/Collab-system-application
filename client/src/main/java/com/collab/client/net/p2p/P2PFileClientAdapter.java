package com.collab.client.net.p2p;

import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.exception.FileTransferException;
import com.collab.common.protocol.tcp.P2PFileFrameCodec;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileFrame;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileOp;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Direct P2P TCP file downloader supporting bounded chunk writes, cancel, resume,
 * channel release before move, and SHA-256 verification.
 */
public final class P2PFileClientAdapter {

    private static final int CONNECT_TIMEOUT_MS = 2_500;
    private static final int SO_TIMEOUT_MS = 15_000;

    private final ResumableFileStorage storage;

    public P2PFileClientAdapter(Path downloadDir) {
        this.storage = new ResumableFileStorage(Objects.requireNonNull(downloadDir, "downloadDir"));
    }

    public Path downloadDirect(
            FileOfferEvent offer,
            AtomicBoolean cancelled,
            ProgressListener progressListener
    ) throws IOException {
        Path finalPath = storage.resolveFinalPath(offer.fileName());
        long resumeOffset = storage.prepareResumeOffset(
                finalPath, offer.transferId(), offer.sha256(), offer.fileSize());
        Path partPath = storage.resolvePartPath(finalPath);

        if (progressListener != null && resumeOffset > 0) {
            progressListener.onProgress(resumeOffset, offer.fileSize());
        }

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(offer.senderIp(), offer.senderP2pTcpPort()), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(SO_TIMEOUT_MS);

            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));

            byte[] pullAuth = (offer.transferId() + "|" + offer.transferToken()).getBytes(StandardCharsets.UTF_8);
            P2PFileFrameCodec.writeFrame(out, new P2PFileFrame(P2PFileOp.PULL_REQ, resumeOffset, pullAuth));
            out.flush();

            long writtenBytes = resumeOffset;
            long totalChunksBytes = resumeOffset;
            boolean eofReached = false;
            try (FileChannel channel = storage.openPartForAppend(partPath, resumeOffset)) {
                while (!eofReached) {
                    if (cancelled != null && cancelled.get()) {
                        P2PFileFrameCodec.writeFrame(out, new P2PFileFrame(P2PFileOp.CANCEL, writtenBytes, new byte[0]));
                        out.flush();
                        throw new FileTransferException("Transfer cancelled by user (saved at offset " + writtenBytes + ")");
                    }
                    P2PFileFrame frame = P2PFileFrameCodec.readFrame(in);
                    switch (frame.op()) {
                        case DATA -> {
                            ResumableFileStorage.validateChunkBounds(
                                    offer.fileSize(), frame.offset(), frame.payload().length);
                            totalChunksBytes += frame.payload().length;
                            if (totalChunksBytes > offer.fileSize()) {
                                throw new FileTransferException("Peer exceeded total declared file bytes");
                            }
                            storage.writeAt(channel, frame.offset(), frame.payload());
                            writtenBytes = Math.max(writtenBytes, frame.offset() + frame.payload().length);
                            if (progressListener != null) {
                                progressListener.onProgress(writtenBytes, offer.fileSize());
                            }
                        }
                        case EOF -> {
                            channel.force(true);
                            eofReached = true;
                        }
                        case CANCEL -> throw new FileTransferException("Sender cancelled file transfer");
                        case ERROR -> throw new FileTransferException(
                                "Peer transfer error: " + new String(frame.payload(), StandardCharsets.UTF_8));
                        default -> throw new FileTransferException("Unexpected P2P frame op: " + frame.op());
                    }
                }
            }
            return storage.verifyAndFinalize(finalPath, offer.sha256(), offer.fileSize());
        }
    }

    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(long bytesTransferred, long totalBytes);
    }
}
