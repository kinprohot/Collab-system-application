package com.collab.server.net;

import com.collab.server.service.PeerDirectoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded TCP server managing accept loop, bounded worker pools, per-IP caps, and graceful shutdown.
 */
public final class TcpServer implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TcpServer.class);
    private static final int MAX_CONNECTIONS = 256;
    private static final int MAX_CONNECTIONS_PER_IP = 32;

    private final String bindHost;
    private final int requestedPort;
    private final TcpDispatcher dispatcher;
    private final SessionRegistry sessionRegistry;
    private final PeerDirectoryService peerDirectoryService;
    private final ExecutorService linkPreviewExecutor;

    private final ExecutorService readerPool;
    private final ExecutorService writerPool;
    private final ExecutorService acceptExecutor;
    private final ScheduledExecutorService maintenanceScheduler;
    private final Set<ClientConnectionHandler> activeHandlers = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, AtomicInteger> connectionsPerIp = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile ServerSocket serverSocket;

    public TcpServer(
            String bindHost,
            int requestedPort,
            TcpDispatcher dispatcher,
            SessionRegistry sessionRegistry,
            PeerDirectoryService peerDirectoryService,
            ExecutorService linkPreviewExecutor
    ) {
        this.bindHost = bindHost == null || bindHost.isBlank() ? "0.0.0.0" : bindHost;
        this.requestedPort = requestedPort;
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry, "sessionRegistry");
        this.peerDirectoryService = Objects.requireNonNull(peerDirectoryService, "peerDirectoryService");
        this.linkPreviewExecutor = Objects.requireNonNull(linkPreviewExecutor, "linkPreviewExecutor");

        this.readerPool = new ThreadPoolExecutor(
                4, MAX_CONNECTIONS, 60L, TimeUnit.SECONDS,
                new SynchronousQueue<>(), r -> daemonThread("tcp-reader-", r), new ThreadPoolExecutor.AbortPolicy());
        this.writerPool = new ThreadPoolExecutor(
                4, MAX_CONNECTIONS, 60L, TimeUnit.SECONDS,
                new SynchronousQueue<>(), r -> daemonThread("tcp-writer-", r), new ThreadPoolExecutor.AbortPolicy());
        this.acceptExecutor = Executors.newSingleThreadExecutor(r -> daemonThread("tcp-acceptor", r));
        this.maintenanceScheduler = Executors.newSingleThreadScheduledExecutor(r -> daemonThread("tcp-maint", r));
    }

    public int start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return getPort();
        }
        serverSocket = new ServerSocket(requestedPort, 128, InetAddress.getByName(bindHost));
        int boundPort = serverSocket.getLocalPort();
        log.info("TCP server listening on {}:{}", bindHost, boundPort);

        maintenanceScheduler.scheduleAtFixedRate(
                peerDirectoryService::purgeExpiredTransfers, 60, 60, TimeUnit.SECONDS);

        acceptExecutor.submit(this::acceptLoop);
        return boundPort;
    }

    public int getPort() {
        ServerSocket ss = serverSocket;
        return ss == null ? -1 : ss.getLocalPort();
    }

    private void acceptLoop() {
        while (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                String ip = client.getInetAddress() != null ? client.getInetAddress().getHostAddress() : "unknown";
                if (!tryAcquireConnectionSlot(ip)) {
                    log.warn("Rejecting TCP connection from {} (connection limit exceeded)", ip);
                    closeQuietly(client);
                    continue;
                }
                ClientConnectionHandler handler = new ClientConnectionHandler(
                        client, dispatcher, sessionRegistry, peerDirectoryService);
                activeHandlers.add(handler);
                try {
                    handler.startWriter(writerPool);
                    readerPool.submit(() -> {
                        try {
                            handler.run();
                        } finally {
                            activeHandlers.remove(handler);
                            releaseConnectionSlot(ip);
                        }
                    });
                } catch (RejectedExecutionException ex) {
                    activeHandlers.remove(handler);
                    releaseConnectionSlot(ip);
                    handler.close();
                }
            } catch (IOException ex) {
                if (running.get()) {
                    log.warn("Accept error on TCP server: {}", ex.getMessage());
                }
            }
        }
    }

    private boolean tryAcquireConnectionSlot(String ip) {
        if (activeHandlers.size() >= MAX_CONNECTIONS) {
            return false;
        }
        AtomicInteger counter = connectionsPerIp.computeIfAbsent(ip, k -> new AtomicInteger(0));
        int next = counter.incrementAndGet();
        if (next > MAX_CONNECTIONS_PER_IP) {
            counter.decrementAndGet();
            return false;
        }
        return true;
    }

    private void releaseConnectionSlot(String ip) {
        connectionsPerIp.computeIfPresent(ip, (k, counter) -> counter.decrementAndGet() <= 0 ? null : counter);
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
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        for (ClientConnectionHandler handler : activeHandlers) {
            handler.close();
        }
        activeHandlers.clear();
        connectionsPerIp.clear();
        shutdownPool(acceptExecutor);
        shutdownPool(maintenanceScheduler);
        shutdownPool(readerPool);
        shutdownPool(writerPool);
        shutdownPool(linkPreviewExecutor);
        log.info("TCP server stopped cleanly");
    }

    private static void shutdownPool(ExecutorService pool) {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(3, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException ex) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static Thread daemonThread(String prefix, Runnable r) {
        Thread t = new Thread(r, prefix + System.nanoTime());
        t.setDaemon(true);
        return t;
    }
}
