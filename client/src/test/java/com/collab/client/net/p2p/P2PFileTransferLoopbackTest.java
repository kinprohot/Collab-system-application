package com.collab.client.net.p2p;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.exception.FileTransferException;
import com.collab.common.exception.ValidationException;
import com.collab.common.protocol.tcp.P2PFileFrameCodec;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileFrame;
import com.collab.common.protocol.tcp.P2PFileFrameCodec.P2PFileOp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class P2PFileTransferLoopbackTest {

    @Test
    void directP2PTransfer_andCancelResumeWithSha256Verification(@TempDir Path tempDir) throws Exception {
        Path sourceFile = tempDir.resolve("lecture-recording.bin");
        byte[] payload = new byte[220 * 1024]; // 220 KiB -> multiple 32 KiB chunks
        new Random(42).nextBytes(payload);
        Files.write(sourceFile, payload);
        String expectedSha = Sha256Util.sha256File(sourceFile);

        Path downloadDir = tempDir.resolve("downloads");
        Files.createDirectories(downloadDir);

        try (P2PFileServerAdapter senderServer = new P2PFileServerAdapter()) {
            int port = senderServer.start();
            String transferId = "tx-001";
            String token = "secret-transfer-token-123";
            senderServer.hostFile(transferId, token, sourceFile);

            FileOfferEvent offer = new FileOfferEvent(
                    transferId, 1L, 1L, "alice", 2L,
                    "lecture-recording.bin", payload.length, expectedSha,
                    "127.0.0.1", port, token
            );

            // 1. Cancel midway after first chunk -> verify .part persists
            P2PFileClientAdapter receiver = new P2PFileClientAdapter(downloadDir);
            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            List<Long> progressHistory = new ArrayList<>();

            assertThatThrownBy(() -> receiver.downloadDirect(offer, cancelFlag, (done, total) -> {
                progressHistory.add(done);
                if (done >= 32 * 1024) {
                    cancelFlag.set(true);
                }
            })).isInstanceOf(FileTransferException.class);

            Path partFile = downloadDir.resolve("lecture-recording.bin.part");
            assertThat(Files.exists(partFile)).isTrue();
            assertThat(Files.size(partFile)).isGreaterThanOrEqualTo(32 * 1024L);
            assertThat(Files.exists(downloadDir.resolve("lecture-recording.bin"))).isFalse();

            // 2. Resume from persisted .part offset -> completes & passes SHA-256
            AtomicBoolean noCancel = new AtomicBoolean(false);
            List<Long> resumeProgress = new ArrayList<>();
            Path finalPath = receiver.downloadDirect(offer, noCancel, (done, total) -> resumeProgress.add(done));

            assertThat(Files.exists(finalPath)).isTrue();
            assertThat(Files.exists(partFile)).isFalse();
            assertThat(Sha256Util.sha256File(finalPath)).isEqualTo(expectedSha);
            assertThat(resumeProgress.get(0)).isGreaterThanOrEqualTo(32 * 1024L);
            assertThat(resumeProgress.get(resumeProgress.size() - 1)).isEqualTo(payload.length);
        }
    }

    @Test
    void download_rejectsPathTraversalAndCorruptSha256(@TempDir Path tempDir) throws Exception {
        Path sourceFile = tempDir.resolve("good.txt");
        Files.writeString(sourceFile, "Authentic data");
        Path downloadDir = tempDir.resolve("downloads");
        Files.createDirectories(downloadDir);

        try (P2PFileServerAdapter senderServer = new P2PFileServerAdapter()) {
            int port = senderServer.start();
            senderServer.hostFile("tx-bad", "tok", sourceFile);

            FileOfferEvent traversalOffer = new FileOfferEvent(
                    "tx-bad", 1L, 1L, "alice", 2L,
                    "../../evil.exe", 14L, Sha256Util.sha256File(sourceFile),
                    "127.0.0.1", port, "tok"
            );
            P2PFileClientAdapter receiver = new P2PFileClientAdapter(downloadDir);
            assertThatThrownBy(() -> receiver.downloadDirect(traversalOffer, new AtomicBoolean(false), null))
                    .isInstanceOf(ValidationException.class);

            FileOfferEvent wrongHashOffer = new FileOfferEvent(
                    "tx-bad", 1L, 1L, "alice", 2L,
                    "good.txt", 14L, "0".repeat(64),
                    "127.0.0.1", port, "tok"
            );
            assertThatThrownBy(() -> receiver.downloadDirect(wrongHashOffer, new AtomicBoolean(false), null))
                    .isInstanceOf(FileTransferException.class)
                    .hasMessageContaining("SHA-256");
            assertThat(Files.exists(downloadDir.resolve("good.txt"))).isFalse();

            // Negative P2P protocol frames must return clean ERROR frames
            assertThat(senderServer.start()).isEqualTo(port);
            try (Socket s1 = new Socket("127.0.0.1", port);
                 var out1 = new DataOutputStream(s1.getOutputStream());
                 var in1 = new DataInputStream(s1.getInputStream())) {
                P2PFileFrameCodec.writeFrame(out1, new P2PFileFrame(P2PFileOp.EOF, 0L, new byte[0]));
                out1.flush();
                assertThat(P2PFileFrameCodec.readFrame(in1).op()).isEqualTo(P2PFileOp.ERROR);
            }
            try (Socket s2 = new Socket("127.0.0.1", port);
                 var out2 = new DataOutputStream(s2.getOutputStream());
                 var in2 = new DataInputStream(s2.getInputStream())) {
                P2PFileFrameCodec.writeFrame(out2, new P2PFileFrame(P2PFileOp.PULL_REQ, 0L,
                        "malformed_no_pipe".getBytes(StandardCharsets.UTF_8)));
                out2.flush();
                assertThat(P2PFileFrameCodec.readFrame(in2).op()).isEqualTo(P2PFileOp.ERROR);
            }
            try (Socket s3 = new Socket("127.0.0.1", port);
                 var out3 = new DataOutputStream(s3.getOutputStream());
                 var in3 = new DataInputStream(s3.getInputStream())) {
                P2PFileFrameCodec.writeFrame(out3, new P2PFileFrame(P2PFileOp.PULL_REQ, 0L,
                        "tx-bad|wrong-token".getBytes(StandardCharsets.UTF_8)));
                out3.flush();
                assertThat(P2PFileFrameCodec.readFrame(in3).op()).isEqualTo(P2PFileOp.ERROR);
            }
            try (Socket s4 = new Socket("127.0.0.1", port);
                 var out4 = new DataOutputStream(s4.getOutputStream());
                 var in4 = new DataInputStream(s4.getInputStream())) {
                P2PFileFrameCodec.writeFrame(out4, new P2PFileFrame(P2PFileOp.PULL_REQ, 999_999L,
                        "tx-bad|tok".getBytes(StandardCharsets.UTF_8)));
                out4.flush();
                assertThat(P2PFileFrameCodec.readFrame(in4).op()).isEqualTo(P2PFileOp.ERROR);
            }
            senderServer.unhostFile("tx-bad");
        }
    }

    @Test
    void storage_validatesChunkBoundsAndMaxFileSize(@TempDir Path tempDir) throws Exception {
        ResumableFileStorage storage = new ResumableFileStorage(tempDir);
        Path finalPath = storage.resolveFinalPath("valid.bin");

        ResumableFileStorage.validateChunkBounds(100L, 64L, 36);
        assertThatThrownBy(() -> ResumableFileStorage.validateChunkBounds(0L, 0L, 1))
                .isInstanceOf(FileTransferException.class);
        assertThatThrownBy(() -> ResumableFileStorage.validateChunkBounds(ResumableFileStorage.MAX_FILE_SIZE_BYTES + 1, 0L, 1))
                .isInstanceOf(FileTransferException.class);
        assertThatThrownBy(() -> ResumableFileStorage.validateChunkBounds(100L, 90L, 20))
                .isInstanceOf(FileTransferException.class);
        assertThatThrownBy(() -> storage.prepareResumeOffset(finalPath, "tx", "0".repeat(64), ResumableFileStorage.MAX_FILE_SIZE_BYTES + 1))
                .isInstanceOf(FileTransferException.class);
        assertThatThrownBy(() -> storage.prepareResumeOffset(finalPath, "tx", "not-a-sha", 10L))
                .isInstanceOf(FileTransferException.class);

        // Verify verifyAndFinalize cleans corrupt/size-mismatched .part files cleanly
        Path part = storage.resolvePartPath(finalPath);
        try (var ch = storage.openPartForAppend(part, 0L)) {
            storage.writeAt(ch, 0L, "short".getBytes(StandardCharsets.UTF_8));
        }
        assertThatThrownBy(() -> storage.verifyAndFinalize(finalPath, "0".repeat(64), 999L))
                .isInstanceOf(FileTransferException.class);
        assertThat(Files.exists(part)).isFalse();
    }
}
