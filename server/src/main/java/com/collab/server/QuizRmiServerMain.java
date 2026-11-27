package com.collab.server;

import com.collab.common.config.AppConfig;
import com.collab.common.config.AppConfigLoader;
import com.collab.common.crypto.HmacTokenService;
import com.collab.common.rmi.QuizRemoteService;
import com.collab.common.rmi.RmiFilterFactory;
import com.collab.server.config.DataSourceFactory;
import com.collab.server.config.SchemaBootstrapper;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.RoomRepository;
import com.collab.server.repository.TransactionManager;
import com.collab.server.repository.jdbc.JdbcQuizRepository;
import com.collab.server.repository.jdbc.JdbcRoomRepository;
import com.collab.server.rmi.QuizRemoteServiceImpl;
import com.collab.server.service.QuizService;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.CountDownLatch;

/**
 * Decoupled JVM bootstrap for the Java RMI Quick Quiz service, isolated from the TCP Chat Server.
 */
public final class QuizRmiServerMain {

    private static final Logger log = LoggerFactory.getLogger(QuizRmiServerMain.class);
    private static volatile Registry strongRegistryRef;

    private QuizRmiServerMain() {
    }

    public static void main(String[] args) throws Exception {
        RmiFilterFactory.installJvmGlobalQuizFilters();
        AppConfig config = AppConfigLoader.loadDefault("server.properties");

        String rmiHost = config.getString("RMI_HOST", "127.0.0.1");
        System.setProperty("java.rmi.server.hostname", rmiHost);

        int registryPort = config.getInt("RMI_REGISTRY_PORT", 1099);
        int objectPort = config.getInt("RMI_OBJECT_PORT", 1100);
        String hmacSecret = config.getRequired("TOKEN_HMAC_SECRET");

        HikariDataSource dataSource = DataSourceFactory.create(config);
        new SchemaBootstrapper(dataSource).migrate();

        TransactionManager txManager = new TransactionManager(dataSource);
        QuizRepository quizRepository = new JdbcQuizRepository(dataSource, txManager);
        RoomRepository roomRepository = new JdbcRoomRepository(dataSource, txManager);
        QuizService quizService = new QuizService(quizRepository, roomRepository, new HmacTokenService(hmacSecret));

        QuizRemoteServiceImpl impl = new QuizRemoteServiceImpl(quizService);
        QuizRemoteService stub = QuizRemoteServiceImpl.export(impl, objectPort);
        strongRegistryRef = LocateRegistry.createRegistry(registryPort);
        strongRegistryRef.rebind(QuizRemoteService.BINDING_NAME, stub);

        log.info("Quiz RMI Server bound '{}' on {}:{} (objectPort={})",
                QuizRemoteService.BINDING_NAME, rmiHost, registryPort, objectPort);

        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                if (strongRegistryRef != null) {
                    strongRegistryRef.unbind(QuizRemoteService.BINDING_NAME);
                }
            } catch (Exception ignored) {
            }
            try {
                UnicastRemoteObject.unexportObject(impl, true);
                if (strongRegistryRef != null) {
                    UnicastRemoteObject.unexportObject(strongRegistryRef, true);
                }
            } catch (RemoteException ignored) {
            }
            dataSource.close();
            latch.countDown();
            log.info("Quiz RMI Server stopped");
        }, "rmi-shutdown"));

        latch.await();
    }
}
