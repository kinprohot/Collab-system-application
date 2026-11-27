package com.collab.server.net;

import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.protocol.tcp.TcpFrameCodec;
import com.collab.server.service.PeerDirectoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles one TCP client socket using a dedicated reader loop and bounded single-writer queue
 * so slow consumers cannot block room broadcasts.
 */
public final class ClientConnectionHandler implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(ClientConnectionHandler.class);
    private static final int OUTBOUND_QUEUE_CAPACITY = 256;
    private static final int PRE_AUTH_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 90_000;
    private static final PacketEnvelope POISON =
            new PacketEnvelope(1, MessageType.HEARTBEAT_PONG, "__POISON__", 0L, "", "{}");

    private final Socket socket;
    private final TcpDispatcher dispatcher;
    private final SessionRegistry sessionRegistry;
    private final PeerDirectoryService peerDirectoryService;
    private final BlockingQueue<PacketEnvelope> outboundQueue = new ArrayBlockingQueue<>(OUTBOUND_QUEUE_CAPACITY);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ClientSession session;

    public ClientConnectionHandler(
            Socket socket,
            TcpDispatcher dispatcher,
            SessionRegistry sessionRegistry,
            PeerDirectoryService peerDirectoryService
    ) {
        this.socket = socket;
        this.dispatcher = dispatcher;
        this.sessionRegistry = sessionRegistry;
        this.peerDirectoryService = peerDirectoryService;
        String remoteIp = socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "127.0.0.1";
        this.session = new ClientSession(remoteIp, this::enqueue);
    }

    public void startWriter(ExecutorService writerExecutor) {
        writerExecutor.submit(this::writerLoop);
    }

    @Override
    public void run() {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(PRE_AUTH_TIMEOUT_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            boolean upgradedTimeout = false;
            while (!closed.get() && !socket.isClosed()) {
                PacketEnvelope request = TcpFrameCodec.readFrame(in);
                dispatcher.dispatch(session, request);
                if (!upgradedTimeout && session.isAuthenticated()) {
                    socket.setSoTimeout(READ_TIMEOUT_MS);
                    upgradedTimeout = true;
                }
            }
        } catch (EOFException | SocketTimeoutException ex) {
            log.debug("Client connection ended ({}): {}", session.getRemoteIp(), ex.getClass().getSimpleName());
        } catch (IOException ex) {
            if (!closed.get()) {
                log.debug("Client I/O error ({}): {}", session.getRemoteIp(), ex.getMessage());
            }
        } catch (RuntimeException ex) {
            log.warn("Protocol/dispatch error closing client {}: {}", session.getRemoteIp(), ex.getMessage());
        } finally {
            close();
        }
    }

    public void enqueue(PacketEnvelope envelope) {
        if (closed.get() || envelope == null) {
            return;
        }
        boolean offered = outboundQueue.offer(envelope);
        if (!offered) {
            log.warn("Dropping stalled client {} because outbound queue is full", session.getRemoteIp());
            close();
        }
    }

    private void writerLoop() {
        try {
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            while (true) {
                PacketEnvelope msg = outboundQueue.take();
                if (msg == POISON) {
                    break;
                }
                TcpFrameCodec.writeFrame(out, msg);
                while (outboundQueue.peek() != null && outboundQueue.peek() != POISON) {
                    PacketEnvelope next = outboundQueue.poll();
                    if (next == null) {
                        break;
                    }
                    TcpFrameCodec.writeFrame(out, next);
                }
                out.flush();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            if (!closed.get()) {
                log.debug("Writer loop terminated for {}: {}", session.getRemoteIp(), ex.getMessage());
            }
        } finally {
            close();
        }
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        boolean unregisterPeer = session.isAuthenticated()
                && sessionRegistry.isCurrentUserSession(session.getUser().userId(), session);
        long userId = session.isAuthenticated() ? session.getUser().userId() : -1L;
        sessionRegistry.unregisterSession(session);
        if (unregisterPeer && userId > 0) {
            peerDirectoryService.unregisterPeer(userId);
        }
        outboundQueue.clear();
        try {
            outboundQueue.offer(POISON, 100, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
