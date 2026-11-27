package com.collab.client.net.p2p;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.exception.FileTransferException;
import com.collab.common.validation.InputValidator;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

/**
 * Manages safe download paths, {@code .part}/{@code .meta} resume offsets, strict chunk bounds,
 * and SHA-256 verification.
 */
public final class ResumableFileStorage {

    public static final long MAX_FILE_SIZE_BYTES = 512L * 1024L * 1024L;

    private final Path downloadDir;

    public ResumableFileStorage(Path downloadDir) {
        this.downloadDir = downloadDir.toAbsolutePath().normalize();
    }

    public static void validateChunkBounds(long fileSize, long offset, int chunkLength) {
        if (fileSize <= 0 || fileSize > MAX_FILE_SIZE_BYTES) {
            throw new FileTransferException("Invalid declared file size: " + fileSize);
        }
        if (offset < 0 || chunkLength < 0 || offset > fileSize - chunkLength) {
            throw new FileTransferException(
                    "File chunk offset/length exceeds declared fileSize (" + offset + "+" + chunkLength + " > " + fileSize + ")");
        }
    }

    public Path resolveFinalPath(String fileName) {
        return InputValidator.resolveSafeChildPath(downloadDir, fileName);
    }

    public Path resolvePartPath(Path finalPath) {
        return finalPath.resolveSibling(finalPath.getFileName() + ".part");
    }

    public Path resolveMetaPath(Path finalPath) {
        return finalPath.resolveSibling(finalPath.getFileName() + ".meta");
    }

    public long prepareResumeOffset(Path finalPath, String transferId, String expectedSha256, long expectedSize)
            throws IOException {
        if (expectedSize <= 0 || expectedSize > MAX_FILE_SIZE_BYTES) {
            throw new FileTransferException("Invalid offer file size: " + expectedSize);
        }
        if (expectedSha256 == null || !expectedSha256.matches("^[a-fA-F0-9]{64}$")) {
            throw new FileTransferException("Invalid expected SHA-256 digest");
        }
        Files.createDirectories(downloadDir);
        Path partPath = resolvePartPath(finalPath);
        Path metaPath = resolveMetaPath(finalPath);

        if (Files.isRegularFile(partPath) && Files.isRegularFile(metaPath)) {
            Properties props = new Properties();
            try (var reader = Files.newBufferedReader(metaPath)) {
                props.load(reader);
            }
            boolean sameTransfer = transferId != null && transferId.equals(props.getProperty("transferId"));
            boolean sameHash = expectedSha256.equalsIgnoreCase(props.getProperty("sha256", ""));
            long recordedSize = parseLongSafe(props.getProperty("fileSize", "-1"));
            if (sameTransfer && sameHash && recordedSize == expectedSize) {
                long partBytes = Files.size(partPath);
                if (partBytes >= 0 && partBytes <= expectedSize) {
                    return partBytes;
                }
            }
        }

        Files.deleteIfExists(partPath);
        Properties meta = new Properties();
        meta.setProperty("transferId", transferId == null ? "" : transferId);
        meta.setProperty("sha256", expectedSha256.toLowerCase());
        meta.setProperty("fileSize", String.valueOf(expectedSize));
        try (var writer = Files.newBufferedWriter(metaPath)) {
            meta.store(writer, "CollabSystem resumable P2P transfer metadata");
        }
        return 0L;
    }

    public FileChannel openPartForAppend(Path partPath, long offset) throws IOException {
        FileChannel channel = FileChannel.open(partPath,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        channel.position(offset);
        return channel;
    }

    public void writeAt(FileChannel channel, long offset, byte[] data) throws IOException {
        channel.position(offset);
        ByteBuffer buf = ByteBuffer.wrap(data);
        while (buf.hasRemaining()) {
            channel.write(buf);
        }
    }

    public Path verifyAndFinalize(Path finalPath, String expectedSha256) throws IOException {
        return verifyAndFinalize(finalPath, expectedSha256, -1L);
    }

    public Path verifyAndFinalize(Path finalPath, String expectedSha256, long expectedSize) throws IOException {
        Path partPath = resolvePartPath(finalPath);
        Path metaPath = resolveMetaPath(finalPath);
        if (expectedSha256 == null || expectedSha256.isBlank()) {
            Files.deleteIfExists(partPath);
            Files.deleteIfExists(metaPath);
            throw new FileTransferException("Missing SHA-256 digest");
        }
        if (expectedSize > 0 && Files.size(partPath) != expectedSize) {
            Files.deleteIfExists(partPath);
            Files.deleteIfExists(metaPath);
            throw new FileTransferException("Downloaded file size does not match declared fileSize");
        }
        String actualSha = Sha256Util.sha256File(partPath);
        if (!Sha256Util.constantTimeEquals(expectedSha256.toLowerCase(), actualSha.toLowerCase())) {
            Files.deleteIfExists(partPath);
            Files.deleteIfExists(metaPath);
            throw new FileTransferException("SHA-256 verification failed after download");
        }
        try {
            Files.move(partPath, finalPath,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(partPath, finalPath, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.deleteIfExists(metaPath);
        return finalPath;
    }

    private static long parseLongSafe(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }
}
