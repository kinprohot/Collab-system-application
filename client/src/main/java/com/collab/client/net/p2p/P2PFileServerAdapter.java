package com.collab.client.net.p2p;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.protocol.tcp.P2PFileFrameCodec;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileFrame;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileOp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Direct P2P TCP listener serving bounded chunked file slices with TTL token eviction and cancel detection.
 */
public final class P2PFileServerAdapter implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(P2PFileServerAdapter.class);
    private static final int CHUNK_SIZE = 32 * 1024;
    private static final long HOST_TTL_SECONDS = 1800L;

    private final Map<String, HostedFile> hostedFiles = new ConcurrentHashMap<>();
    private final ExecutorService acceptPool = Executors.newSingleThreadExecutor(r -> daemon("p2p-file-accept", r));
    private final ExecutorService workerPool = new ThreadPoolExecutor(
            2, 32, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32),
            r -> daemon("p2p-file-send-", r), new ThreadPoolExecutor.AbortPolicy());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile ServerSocket serverSocket;

    public int start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return getPort();
        }
        serverSocket = new ServerSocket(0, 32, InetAddress.getByName("0.0.0.0"));
        acceptPool.submit(this::acceptLoop);
        return serverSocket.getLocalPort();
    }

    public int getPort() {
        return serverSocket == null ? -1 : serverSocket.getLocalPort();
    }

    public void hostFile(String transferId, String transferToken, Path filePath) throws IOException {
        Instant now = Instant.now();
        hostedFiles.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
        long size = Files.size(filePath);
        hostedFiles.put(transferId, new HostedFile(filePath, transferToken, size, now.plusSeconds(HOST_TTL_SECONDS)));
    }

    public void unhostFile(String transferId) {
        hostedFiles.remove(transferId);
    }

    private void acceptLoop() {
        while (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket peer = serverSocket.accept();
                try {
                    workerPool.submit(() -> handlePeer(peer));
                } catch (RejectedExecutionException ex) {
                    closeQuietly(peer);
                }
            } catch (IOException ex) {
                if (running.get()) {
                    log.debug("P2P accept ended: {}", ex.getMessage());
                }
            }
        }
    }

    private void handlePeer(Socket peer) {
        try (Socket sock = peer) {
            sock.setSoTimeout(15_000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream()));

            P2PFileFrame req = P2PFileFrameCodec.readFrame(in);
            if (req.op() != P2PFileOp.PULL_REQ) {
                writeError(out, "Expected PULL_REQ");
                return;
            }
            String authSpec = new String(req.payload(), StandardCharsets.UTF_8);
            int sep = authSpec.indexOf('|');
            if (sep <= 0) {
                writeError(out, "Malformed PULL_REQ");
                return;
            }
            String transferId = authSpec.substring(0, sep);
            String token = authSpec.substring(sep + 1);
            HostedFile hosted = hostedFiles.get(transferId);
            if (hosted == null || Instant.now().isAfter(hosted.expiresAt())
                    || !Sha256Util.constantTimeEquals(hosted.token(), token)) {
                hostedFiles.remove(transferId);
                writeError(out, "Unauthorized transfer token");
                return;
            }
            long offset = req.offset();
            if (offset < 0 || offset > hosted.fileSize()) {
                writeError(out, "Invalid resume offset");
                return;
            }

            try (FileChannel channel = FileChannel.open(hosted.path(), StandardOpenOption.READ)) {
                channel.position(offset);
                ByteBuffer buf = ByteBuffer.allocate(CHUNK_SIZE);
                long cursor = offset;
                while (running.get() && cursor < hosted.fileSize()) {
                    if (in.available() > 0) {
                        P2PFileFrame ctrl = P2PFileFrameCodec.readFrame(in);
                        if (ctrl.op() == P2PFileOp.CANCEL) {
                            return;
                        }
                    }
                    buf.clear();
                    int read = channel.read(buf);
                    if (read <= 0) {
                        break;
                    }
                    byte[] slice = new byte[read];
                    buf.flip();
                    buf.get(slice);
                    P2PFileFrameCodec.writeFrame(out, new P2PFileFrame(P2PFileOp.DATA, cursor, slice));
                    cursor += read;
                }
                P2PFileFrameCodec.writeFrame(out, new P2PFileFrame(P2PFileOp.EOF, cursor, new byte[0]));
                out.flush();
            }
        } catch (Exception ex) {
            log.debug("P2P file peer session closed: {}", ex.getMessage());
        }
    }

    private static void writeError(DataOutputStream out, String message) throws IOException {
        P2PFileFrameCodec.writeFrame(out, new P2PFileFrame(
                P2PFileOp.ERROR, 0L, message.getBytes(StandardCharsets.UTF_8)));
        out.flush();
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        hostedFiles.clear();
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        acceptPool.shutdownNow();
        workerPool.shutdown();
        try {
            workerPool.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        workerPool.shutdownNow();
    }

    private static Thread daemon(String prefix, Runnable r) {
        Thread t = new Thread(r, prefix + System.nanoTime());
        t.setDaemon(true);
        return t;
    }

    private record HostedFile(Path path, String token, long fileSize, Instant expiresAt) {
    }
}
