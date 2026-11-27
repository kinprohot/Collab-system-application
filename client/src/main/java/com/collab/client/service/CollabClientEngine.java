package com.collab.client.service;

import com.collab.client.net.multicast.MulticastNetworkSelector;
import com.collab.client.net.multicast.MulticastRoomSession;
import com.collab.client.net.p2p.P2PFileClientAdapter;
import com.collab.client.net.p2p.P2PFileServerAdapter;
import com.collab.client.net.p2p.ResumableFileStorage;
import com.collab.client.net.rmi.QuizRmiClientAdapter;
import com.collab.client.net.tcp.TcpClientAdapter;
import com.collab.client.net.udp.AudioCaptureSource;
import com.collab.client.net.udp.AudioPlaybackSink;
import com.collab.client.net.udp.JavaxSoundAudioIO;
import com.collab.client.net.udp.RobotScreenCaptureSource;
import com.collab.client.net.udp.ScreenCaptureSource;
import com.collab.client.net.udp.UdpMediaTransport;
import com.collab.common.config.AppConfig;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.LoginRequest;
import com.collab.common.dto.auth.RegisterRequest;
import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.CreateRoomRequest;
import com.collab.common.dto.chat.RoomActionRequest;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.chat.RoomListResponse;
import com.collab.common.dto.chat.SendChatRequest;
import com.collab.common.dto.p2p.FileCancelRequest;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.MediaEndRequest;
import com.collab.common.dto.p2p.MediaInviteEvent;
import com.collab.common.dto.p2p.MediaInviteRequest;
import com.collab.common.dto.p2p.MediaResponseEvent;
import com.collab.common.dto.p2p.MediaResponseRequest;
import com.collab.common.dto.p2p.MulticastActionRequest;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.exception.FileTransferException;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileOp;
import com.collab.common.protocol.tcp.PacketEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.RemoteException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Facade coordinating TCP chat/signaling, P2P file transfer (with relay fallback),
 * UDP voice/screen streaming, UDP Multicast rooms, and Java RMI quiz calls off the UI thread.
 */
public final class CollabClientEngine implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(CollabClientEngine.class);

    private final AppConfig config;
    private final Path downloadDir;
    private final TcpClientAdapter tcpClient = new TcpClientAdapter();
    private final P2PFileServerAdapter p2pFileServer = new P2PFileServerAdapter();
    private final P2PFileClientAdapter p2pFileClient;
    private final ResumableFileStorage relayStorage;
    private final ExecutorService asyncExecutor = new ThreadPoolExecutor(
            4, 24, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(128),
            r -> {
                Thread t = new Thread(r, "client-worker-" + System.nanoTime());
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    private final Map<String, Path> relayPartPaths = new ConcurrentHashMap<>();
    private final Map<String, FileChannel> relayChannels = new ConcurrentHashMap<>();
    private final Map<String, FileOfferEvent> receivedOffers = new ConcurrentHashMap<>();

    private volatile QuizRmiClientAdapter rmiClient;
    private volatile UdpMediaTransport udpMedia;
    private volatile MulticastRoomSession multicastSession;
    private volatile AudioCaptureSource audioCaptureSource;
    private volatile AudioPlaybackSink audioPlaybackSink;
    private volatile ScreenCaptureSource screenCaptureSource;

    private final AtomicBoolean callRunning = new AtomicBoolean(false);
    private final AtomicBoolean voiceMuted = new AtomicBoolean(false);
    private final AtomicBoolean screenSharing = new AtomicBoolean(false);

    public CollabClientEngine(AppConfig config) {
        this.config = config;
        this.downloadDir = Path.of(config.getString("DOWNLOAD_DIR", "downloads")).toAbsolutePath().normalize();
        this.p2pFileClient = new P2PFileClientAdapter(downloadDir);
        this.relayStorage = new ResumableFileStorage(downloadDir);
    }

    public CompletableFuture<AuthResponse> connectAndAuthenticate(
            String host, int tcpPort, String rmiHost, int rmiPort,
            String username, String displayName, String password, boolean register) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!tcpClient.isConnected()) {
                    tcpClient.connect(host, tcpPort);
                }
                int filePort = p2pFileServer.start();
                if (udpMedia == null) {
                    udpMedia = new UdpMediaTransport();
                }
                rmiClient = new QuizRmiClientAdapter(rmiHost, rmiPort);

                PacketEnvelope res = register
                        ? tcpClient.sendRequest(MessageType.REGISTER_REQ,
                                new RegisterRequest(username, displayName, password)).join()
                        : tcpClient.sendRequest(MessageType.LOGIN_REQ,
                                new LoginRequest(username, password)).join();
                AuthResponse auth = res.payloadAs(AuthResponse.class);
                tcpClient.setSessionToken(auth.sessionToken());
                tcpClient.sendRequest(MessageType.PEER_REGISTER_REQ,
                        new PeerRegisterRequest(filePort, udpMedia.getVoicePort(), udpMedia.getScreenPort())).join();
                return auth;
            } catch (Exception ex) {
                throw new RuntimeException(unwrap(ex), ex);
            }
        }, asyncExecutor);
    }

    public void logoutQuietly() {
        try {
            if (tcpClient.isConnected()) {
                tcpClient.sendOneWay(MessageType.LOGOUT_REQ, null);
            }
        } catch (IOException ignored) {
        } finally {
            close();
        }
    }

    public void addTcpEventListener(Consumer<PacketEnvelope> listener) {
        tcpClient.addEventListener(listener);
    }

    public void addDisconnectListener(Consumer<String> listener) {
        tcpClient.addDisconnectListener(listener);
    }

    public CompletableFuture<List<RoomDto>> listRooms() {
        return tcpClient.sendRequest(MessageType.ROOM_LIST_REQ, null)
                .thenApply(env -> env.payloadAs(RoomListResponse.class).rooms());
    }

    public CompletableFuture<RoomDto> createRoom(String name, String description) {
        return tcpClient.sendRequest(MessageType.ROOM_CREATE_REQ, new CreateRoomRequest(name, description))
                .thenApply(env -> env.payloadAs(RoomDto.class));
    }

    public CompletableFuture<RoomDto> joinRoom(long roomId) {
        return tcpClient.sendRequest(MessageType.ROOM_JOIN_REQ, new RoomActionRequest(roomId))
                .thenApply(env -> env.payloadAs(RoomDto.class));
    }

    public CompletableFuture<Void> leaveRoom(long roomId) {
        stopMulticastListening();
        return tcpClient.sendRequest(MessageType.ROOM_LEAVE_REQ, new RoomActionRequest(roomId))
                .thenApply(env -> null);
    }

    public void sendChatMessage(long roomId, String content) {
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.CHAT_SEND_REQ, new SendChatRequest(roomId, content));
            } catch (IOException ex) {
                log.warn("Failed to send chat message", ex);
            }
        });
    }

    public CompletableFuture<ChatHistoryResponse> loadHistory(long roomId, Long beforeId, int limit) {
        return tcpClient.sendRequest(MessageType.CHAT_HISTORY_REQ,
                        new com.collab.common.dto.chat.ChatHistoryRequest(roomId, beforeId, limit))
                .thenApply(env -> env.payloadAs(ChatHistoryResponse.class));
    }

    public CompletableFuture<FileOfferEvent> offerFile(long roomId, Long targetUserId, Path filePath) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String sha = Sha256Util.sha256File(filePath);
                long size = Files.size(filePath);
                Path fileNamePath = filePath.getFileName();
                String fileName = fileNamePath == null ? "file" : fileNamePath.toString();
                FileOfferRequest req = new FileOfferRequest(
                        roomId, targetUserId, fileName, size, sha);
                tcpClient.sendOneWay(MessageType.FILE_OFFER_REQ, req);
                return new FileOfferEvent(
                        "", roomId, 0L, "", targetUserId, req.fileName(), size, sha,
                        "local", p2pFileServer.getPort(), "");
            } catch (Exception ex) {
                throw new RuntimeException(unwrap(ex), ex);
            }
        }, asyncExecutor);
    }

    public void registerHostedOffer(FileOfferEvent offer, Path localFile) throws IOException {
        p2pFileServer.hostFile(offer.transferId(), offer.transferToken(), localFile);
    }

    public void rememberOffer(FileOfferEvent offer) {
        receivedOffers.put(offer.transferId(), offer);
    }

    public CompletableFuture<Path> downloadOffer(
            FileOfferEvent offer,
            AtomicBoolean cancelFlag,
            P2PFileClientAdapter.ProgressListener progressListener
    ) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return p2pFileClient.downloadDirect(offer, cancelFlag, progressListener);
            } catch (IOException directErr) {
                log.warn("Direct P2P file transfer failed ({}), relay fallback unavailable on pull", directErr.getMessage());
                throw new RuntimeException("Direct P2P connection failed: " + directErr.getMessage(), directErr);
            }
        }, asyncExecutor);
    }

    public void cancelFileTransfer(String transferId, long roomId, String reason) {
        closeRelayChannel(transferId);
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.FILE_CANCEL_REQ, new FileCancelRequest(transferId, roomId, reason));
            } catch (IOException ex) {
                log.debug("Cancel signal error: {}", ex.getMessage());
            }
        });
    }

    public void handleRelayedFileChunk(FileRelayChunkDto chunk, Consumer<String> onStatus) {
        FileOfferEvent offer = receivedOffers.get(chunk.transferId());
        if (offer == null) {
            return;
        }
        try {
            Path finalPath = relayStorage.resolveFinalPath(offer.fileName());
            Path partPath = relayStorage.resolvePartPath(finalPath);
            if (chunk.opCode() == P2PFileOp.DATA.code()) {
                byte[] bytes = Base64.getDecoder().decode(chunk.dataBase64());
                ResumableFileStorage.validateChunkBounds(offer.fileSize(), chunk.offset(), bytes.length);
                FileChannel ch = relayChannels.computeIfAbsent(chunk.transferId(), id -> {
                    try {
                        relayStorage.prepareResumeOffset(finalPath, id, offer.sha256(), offer.fileSize());
                        relayPartPaths.put(id, partPath);
                        return relayStorage.openPartForAppend(partPath, chunk.offset());
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
                relayStorage.writeAt(ch, chunk.offset(), bytes);
            } else if (chunk.opCode() == P2PFileOp.EOF.code()) {
                closeRelayChannel(chunk.transferId());
                relayStorage.verifyAndFinalize(finalPath, offer.sha256(), offer.fileSize());
                if (onStatus != null) {
                    onStatus.accept("Relay download verified: " + finalPath.getFileName());
                }
            }
        } catch (Exception ex) {
            closeRelayChannel(chunk.transferId());
            log.warn("Relay chunk error for {}: {}", chunk.transferId(), ex.getMessage());
            if (ex instanceof FileTransferException && onStatus != null) {
                onStatus.accept("Relay error: " + ex.getMessage());
            }
        }
    }

    private void closeRelayChannel(String transferId) {
        FileChannel ch = relayChannels.remove(transferId);
        relayPartPaths.remove(transferId);
        if (ch != null) {
            try {
                ch.close();
            } catch (IOException ignored) {
            }
        }
    }

    public void sendMediaInvite(long roomId, Long targetUserId, boolean voice, boolean screenShare) {
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.MEDIA_INVITE_REQ,
                        new MediaInviteRequest(roomId, targetUserId, voice, screenShare));
            } catch (IOException ex) {
                log.warn("Failed to send media invite", ex);
            }
        });
    }

    public void respondToMediaInvite(MediaInviteEvent invite, boolean accepted,
                                     Consumer<byte[]> remoteScreenFrameConsumer) {
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.MEDIA_RESPONSE_REQ,
                        new MediaResponseRequest(invite.callId(), invite.roomId(), invite.callerId(), accepted));
                if (accepted) {
                    startMediaStreaming(invite.callerIp(), invite.callerVoicePort(),
                            invite.callerScreenPort(), (int) invite.callerId(),
                            invite.voice(), invite.screenShare(), remoteScreenFrameConsumer);
                }
            } catch (IOException ex) {
                log.warn("Media response error", ex);
            }
        });
    }

    public void handleMediaResponse(MediaResponseEvent res, boolean enableVoice, boolean enableScreen,
                                    Consumer<byte[]> remoteScreenFrameConsumer) {
        if (!res.accepted()) {
            return;
        }
        startMediaStreaming(res.responderIp(), res.responderVoicePort(), res.responderScreenPort(),
                (int) res.responderId(), enableVoice, enableScreen, remoteScreenFrameConsumer);
    }

    public void startMediaStreaming(String peerIp, int peerVoicePort, int peerScreenPort, int streamId,
                                    boolean enableVoice, boolean enableScreen,
                                    Consumer<byte[]> remoteScreenFrameConsumer) {
        if (!callRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            if (udpMedia == null) {
                udpMedia = new UdpMediaTransport();
            }
            udpMedia.resetPlaybackState();
            udpMedia.setExpectedPeerAddress(peerIp);
            udpMedia.sendKeepAlive(peerIp, peerVoicePort, peerScreenPort);

            if (enableVoice && audioPlaybackSink == null) {
                try {
                    AudioPlaybackSink sink = new JavaxSoundAudioIO.SpeakerPlaybackSink();
                    sink.open();
                    audioPlaybackSink = sink;
                } catch (Exception ex) {
                    log.warn("Audio playback unavailable: {}", ex.getMessage());
                }
            }

            udpMedia.startReceivers(
                    pcm -> {
                        AudioPlaybackSink sink = audioPlaybackSink;
                        if (sink != null) {
                            sink.writeFrame(pcm);
                        }
                    },
                    remoteScreenFrameConsumer
            );

            if (enableVoice) {
                asyncExecutor.submit(() -> runVoiceCaptureLoop(peerIp, peerVoicePort, streamId));
            }
            screenSharing.set(enableScreen);
            if (enableScreen) {
                asyncExecutor.submit(() -> runScreenCaptureLoop(peerIp, peerScreenPort, streamId));
            }
        } catch (IOException ex) {
            callRunning.set(false);
            log.warn("Failed to start UDP media streaming: {}", ex.getMessage());
        }
    }

    public void setVoiceMuted(boolean muted) {
        voiceMuted.set(muted);
    }

    public void setScreenSharing(boolean active) {
        screenSharing.set(active);
    }

    public void endMediaCall(long roomId, String callId) {
        callRunning.set(false);
        screenSharing.set(false);
        closeMediaDevices();
        if (udpMedia != null) {
            udpMedia.resetPlaybackState();
        }
        asyncExecutor.submit(() -> {
            try {
                if (tcpClient.isConnected()) {
                    tcpClient.sendOneWay(MessageType.MEDIA_END_REQ, new MediaEndRequest(callId, roomId));
                }
            } catch (IOException ex) {
                log.debug("Media end signal skipped: {}", ex.getMessage());
            }
        });
    }

    private void runVoiceCaptureLoop(String peerIp, int peerVoicePort, int streamId) {
        AudioCaptureSource mic = null;
        try {
            mic = new JavaxSoundAudioIO.MicCaptureSource();
            mic.open();
            audioCaptureSource = mic;
            byte[] buf = new byte[JavaxSoundAudioIO.FRAME_BYTES];
            while (callRunning.get()) {
                int read = mic.readFrame(buf);
                if (read <= 0) {
                    continue;
                }
                if (!voiceMuted.get() && peerVoicePort > 0) {
                    byte[] frame = new byte[read];
                    System.arraycopy(buf, 0, frame, 0, read);
                    udpMedia.sendVoiceFrame(peerIp, peerVoicePort, streamId, frame);
                }
            }
        } catch (Exception ex) {
            log.warn("Voice capture ended: {}", ex.getMessage());
        } finally {
            if (mic != null) {
                mic.close();
            }
            if (audioCaptureSource == mic) {
                audioCaptureSource = null;
            }
        }
    }

    private void runScreenCaptureLoop(String peerIp, int peerScreenPort, int streamId) {
        try {
            if (screenCaptureSource == null) {
                screenCaptureSource = new RobotScreenCaptureSource();
            }
            while (callRunning.get()) {
                if (screenSharing.get() && peerScreenPort > 0) {
                    byte[] jpeg = screenCaptureSource.captureJpeg(0.55f);
                    if (jpeg.length <= 200 * 1150) {
                        udpMedia.sendScreenFrame(peerIp, peerScreenPort, streamId, jpeg);
                    }
                }
                Thread.sleep(150);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Screen capture loop ended: {}", ex.getMessage());
        }
    }

    public synchronized void startMulticastListening(
            RoomDto room, MulticastRoomSession.MulticastListener listener) throws IOException {
        stopMulticastListening();
        multicastSession = MulticastRoomSession.fromConfig(
                (int) room.id(), room.multicastIp(), room.multicastPort(), config);
        multicastSession.setListener(listener);
        multicastSession.startListening();
    }

    public synchronized void stopMulticastListening() {
        if (multicastSession != null) {
            multicastSession.close();
            multicastSession = null;
        }
    }

    public void startMulticastBroadcast(long roomId, String title) {
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.MULTICAST_START_REQ, new MulticastActionRequest(roomId, title));
            } catch (IOException ex) {
                log.warn("Failed to start multicast presentation", ex);
            }
        });
    }

    public void stopMulticastBroadcast(long roomId) {
        asyncExecutor.submit(() -> {
            try {
                tcpClient.sendOneWay(MessageType.MULTICAST_STOP_REQ, new MulticastActionRequest(roomId, ""));
            } catch (IOException ex) {
                log.warn("Failed to stop multicast presentation", ex);
            }
        });
    }

    public void sendMulticastAnnouncement(int presenterId, String message) throws IOException {
        MulticastRoomSession session = multicastSession;
        if (session == null) {
            throw new IOException("Multicast room session is not active");
        }
        session.sendAnnouncement(presenterId, message);
    }

    public void sendMulticastSlide(int presenterId, byte[] imageBytes) throws IOException {
        MulticastRoomSession session = multicastSession;
        if (session == null) {
            throw new IOException("Multicast room session is not active");
        }
        session.sendSlideImage(presenterId, imageBytes);
    }

    public CompletableFuture<List<QuizSummaryDto>> listQuizzes(Long roomId) {
        return supplyRmiAsync(adapter -> adapter.listActiveQuizzes(tcpClient.getSessionToken(), roomId));
    }

    public CompletableFuture<QuizSummaryDto> createQuiz(CreateQuizRequest req) {
        return supplyRmiAsync(adapter -> adapter.createQuiz(tcpClient.getSessionToken(), req));
    }

    public CompletableFuture<QuizDetailDto> startQuiz(long quizId) {
        return supplyRmiAsync(adapter -> adapter.startAttempt(tcpClient.getSessionToken(), quizId));
    }

    public CompletableFuture<QuizResultDto> submitQuiz(QuizSubmissionDto submission) {
        return supplyRmiAsync(adapter -> adapter.submitAnswers(tcpClient.getSessionToken(), submission));
    }

    public CompletableFuture<List<LeaderboardEntryDto>> getLeaderboard(long quizId) {
        return supplyRmiAsync(adapter -> adapter.getLeaderboard(tcpClient.getSessionToken(), quizId, 20));
    }

    private <T> CompletableFuture<T> supplyRmiAsync(RmiFunction<T> fn) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                QuizRmiClientAdapter client = rmiClient;
                if (client == null) {
                    throw new IllegalStateException("RMI quiz service not initialized");
                }
                return fn.apply(client);
            } catch (RemoteException ex) {
                throw new RuntimeException(ex.getMessage(), ex);
            }
        }, asyncExecutor);
    }

    @FunctionalInterface
    private interface RmiFunction<T> {
        T apply(QuizRmiClientAdapter adapter) throws RemoteException;
    }

    private void closeMediaDevices() {
        if (audioCaptureSource != null) {
            audioCaptureSource.close();
            audioCaptureSource = null;
        }
        if (audioPlaybackSink != null) {
            audioPlaybackSink.close();
            audioPlaybackSink = null;
        }
    }

    private static String unwrap(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }

    @Override
    public void close() {
        callRunning.set(false);
        closeMediaDevices();
        stopMulticastListening();
        for (String id : List.copyOf(relayChannels.keySet())) {
            closeRelayChannel(id);
        }
        if (udpMedia != null) {
            udpMedia.close();
        }
        p2pFileServer.close();
        tcpClient.close();
        asyncExecutor.shutdownNow();
    }
}
