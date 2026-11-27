package com.collab.server;

import com.collab.common.config.AppConfig;
import com.collab.common.config.AppConfigLoader;
import com.collab.common.crypto.HmacTokenService;
import com.collab.common.http.SafeHttpFetcher;
import com.collab.server.config.DataSourceFactory;
import com.collab.server.config.SchemaBootstrapper;
import com.collab.server.controller.AuthController;
import com.collab.server.controller.ChatController;
import com.collab.server.controller.PeerSignalingController;
import com.collab.server.controller.RoomController;
import com.collab.server.net.SessionRegistry;
import com.collab.server.net.TcpDispatcher;
import com.collab.server.net.TcpServer;
import com.collab.server.repository.FileTransferRepository;
import com.collab.server.repository.LinkPreviewRepository;
import com.collab.server.repository.MessageRepository;
import com.collab.server.repository.RoomRepository;
import com.collab.server.repository.TransactionManager;
import com.collab.server.repository.UserRepository;
import com.collab.server.repository.jdbc.JdbcFileTransferRepository;
import com.collab.server.repository.jdbc.JdbcLinkPreviewRepository;
import com.collab.server.repository.jdbc.JdbcMessageRepository;
import com.collab.server.repository.jdbc.JdbcRoomRepository;
import com.collab.server.repository.jdbc.JdbcUserRepository;
import com.collab.server.service.AuthService;
import com.collab.server.service.ChatService;
import com.collab.server.service.LinkPreviewService;
import com.collab.server.service.LoginRateLimiter;
import com.collab.server.service.PasswordService;
import com.collab.server.service.PeerDirectoryService;
import com.collab.server.service.RoomService;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Bootstrap entrypoint for the centralized TCP Chat, Signaling, and Link-Preview Server.
 */
public final class ServerMain {

    private static final Logger log = LoggerFactory.getLogger(ServerMain.class);

    static {
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true");
    }

    private ServerMain() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        AppConfig config = AppConfigLoader.loadDefault("server.properties");
        String bindHost = config.getString("SERVER_BIND_HOST", "0.0.0.0");
        int tcpPort = config.getInt("SERVER_TCP_PORT", 9000);
        String hmacSecret = config.getRequired("TOKEN_HMAC_SECRET");

        HikariDataSource dataSource = DataSourceFactory.create(config);
        new SchemaBootstrapper(dataSource).migrate();

        TransactionManager txManager = new TransactionManager(dataSource);
        UserRepository userRepo = new JdbcUserRepository(dataSource);
        RoomRepository roomRepo = new JdbcRoomRepository(dataSource, txManager);
        MessageRepository messageRepo = new JdbcMessageRepository(dataSource);
        LinkPreviewRepository previewRepo = new JdbcLinkPreviewRepository(dataSource);
        FileTransferRepository fileRepo = new JdbcFileTransferRepository(dataSource);

        PasswordService passwordService = new PasswordService();
        HmacTokenService tokenService = new HmacTokenService(hmacSecret);
        LoginRateLimiter rateLimiter = new LoginRateLimiter(5, Duration.ofMinutes(1));
        AuthService authService = new AuthService(userRepo, passwordService, tokenService, rateLimiter);
        RoomService roomService = new RoomService(roomRepo);
        ChatService chatService = new ChatService(roomRepo, messageRepo);
        LinkPreviewService linkPreviewService = new LinkPreviewService(previewRepo, roomRepo, new SafeHttpFetcher());
        PeerDirectoryService peerService = new PeerDirectoryService(roomRepo, fileRepo);

        SessionRegistry sessionRegistry = new SessionRegistry();
        ExecutorService linkPreviewPool = new ThreadPoolExecutor(
                2, 8, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(64),
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );

        TcpDispatcher dispatcher = new TcpDispatcher(
                new AuthController(authService, sessionRegistry),
                new RoomController(roomService, sessionRegistry),
                new ChatController(chatService, linkPreviewService, sessionRegistry, linkPreviewPool),
                new PeerSignalingController(peerService, sessionRegistry)
        );

        TcpServer server = new TcpServer(
                bindHost, tcpPort, dispatcher, sessionRegistry, peerService, linkPreviewPool);
        server.start();

        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down CollabSystem TCP Server...");
            server.close();
            dataSource.close();
            shutdownLatch.countDown();
        }, "server-shutdown"));

        shutdownLatch.await();
    }
}
