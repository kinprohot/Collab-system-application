package com.collab.client.net.tcp;

import com.collab.common.dto.auth.ErrorResponse;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.protocol.tcp.TcpFrameCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Thread-safe asynchronous TCP client managing request/response futures, event listeners,
 * read timeouts, clean disconnects, and heartbeats.
 */
public final class TcpClientAdapter implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TcpClientAdapter.class);
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int SO_TIMEOUT_MS = 95_000;
    private static final long REQUEST_TIMEOUT_MS = 10_000;

    private final Map<String, CompletableFuture<PacketEnvelope>> pendingRequests = new ConcurrentHashMap<>();
    private final List<Consumer<PacketEnvelope>> eventListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> disconnectListeners = new CopyOnWriteArrayList<>();
    private final Object writeLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean(false);

    private volatile Socket socket;
    private volatile DataOutputStream out;
    private volatile Thread readerThread;
    private volatile ScheduledExecutorService heartbeatScheduler;
    private volatile String sessionToken = "";

    public synchronized void connect(String host, int port) throws IOException {
        if (isConnected()) {
            return;
        }
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            s.setSoTimeout(SO_TIMEOUT_MS);
            this.out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            this.socket = s;
            connected.set(true);

            readerThread = new Thread(() -> readLoop(in, s), "client-tcp-reader");
            readerThread.setDaemon(true);
            readerThread.start();

            heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "client-tcp-heartbeat");
                t.setDaemon(true);
                return t;
            });
            heartbeatScheduler.scheduleAtFixedRate(this::sendHeartbeat, 25, 25, TimeUnit.SECONDS);
        } catch (IOException ex) {
            closeQuietly(s);
            connected.set(false);
            throw ex;
        }
    }

    public boolean isConnected() {
        return connected.get() && socket != null && !socket.isClosed();
    }

    public void setSessionToken(String token) {
        this.sessionToken = token == null ? "" : token;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public void addEventListener(Consumer<PacketEnvelope> listener) {
        eventListeners.add(listener);
    }

    public void addDisconnectListener(Consumer<String> listener) {
        disconnectListeners.add(listener);
    }

    public CompletableFuture<PacketEnvelope> sendRequest(MessageType type, Object payload) {
        PacketEnvelope req = PacketEnvelope.of(type, sessionToken, payload);
        CompletableFuture<PacketEnvelope> future = new CompletableFuture<>();
        pendingRequests.put(req.requestId(), future);
        try {
            sendRaw(req);
        } catch (IOException ex) {
            pendingRequests.remove(req.requestId());
            future.completeExceptionally(ex);
            return future;
        }
        return future.orTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .whenComplete((res, err) -> pendingRequests.remove(req.requestId()));
    }

    public void sendOneWay(MessageType type, Object payload) throws IOException {
        sendRaw(PacketEnvelope.of(type, sessionToken, payload));
    }

    private void sendRaw(PacketEnvelope envelope) throws IOException {
        synchronized (writeLock) {
            if (!isConnected()) {
                throw new IOException("Not connected to server");
            }
            TcpFrameCodec.writeFrame(out, envelope);
            out.flush();
        }
    }

    private void sendHeartbeat() {
        if (!isConnected()) {
            return;
        }
        try {
            sendOneWay(MessageType.HEARTBEAT_PING, null);
        } catch (IOException ex) {
            log.debug("Heartbeat failed: {}", ex.getMessage());
        }
    }

    private void readLoop(DataInputStream in, Socket activeSocket) {
        String reason = "Disconnected from server";
        try {
            while (connected.get()) {
                PacketEnvelope msg = TcpFrameCodec.readFrame(in);
                CompletableFuture<PacketEnvelope> pending = pendingRequests.remove(msg.requestId());
                if (pending != null) {
                    if (msg.type() == MessageType.ERROR) {
                        ErrorResponse err = msg.payloadAs(ErrorResponse.class);
                        pending.completeExceptionally(new CollabException(
                                err.code() == null ? ErrorCode.INTERNAL_ERROR : err.code(),
                                err.message()));
                    } else {
                        pending.complete(msg);
                    }
                    continue;
                }
                if (msg.type() == MessageType.HEARTBEAT_PONG) {
                    continue;
                }
                for (Consumer<PacketEnvelope> listener : eventListeners) {
                    try {
                        listener.accept(msg);
                    } catch (RuntimeException ex) {
                        log.warn("Listener error processing {}", msg.type(), ex);
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            if (connected.get()) {
                reason = (ex.getMessage() == null || ex.getMessage().isBlank())
                        ? ex.getClass().getSimpleName()
                        : ex.getMessage();
            }
        } finally {
            boolean wasConnected = connected.getAndSet(false);
            closeResources(activeSocket);
            failAllPending(reason);
            if (wasConnected) {
                for (Consumer<String> dl : disconnectListeners) {
                    try {
                        dl.accept(reason);
                    } catch (RuntimeException ex) {
                        log.warn("Disconnect listener threw exception", ex);
                    }
                }
            }
        }
    }

    private void failAllPending(String reason) {
        pendingRequests.forEach((id, future) -> future.completeExceptionally(new IOException(reason)));
        pendingRequests.clear();
    }

    private void closeResources(Socket activeSocket) {
        ScheduledExecutorService hb = heartbeatScheduler;
        if (hb != null) {
            hb.shutdownNow();
        }
        closeQuietly(activeSocket);
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public void close() {
        connected.set(false);
        closeResources(socket);
        failAllPending("Client closed");
    }
}
