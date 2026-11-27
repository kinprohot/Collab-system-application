package com.collab.server.service;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.p2p.FileOfferRequest;
import com.collab.common.dto.p2p.PeerRegisterRequest;
import com.collab.common.exception.CollabException;
import com.collab.server.model.RoomEntity;
import com.collab.server.repository.FileTransferRepository;
import com.collab.server.repository.RoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PeerDirectoryServiceTest {

    @Mock
    private RoomRepository roomRepository;
    @Mock
    private FileTransferRepository fileTransferRepository;

    private PeerDirectoryService service;

    @BeforeEach
    void setUp() {
        service = new PeerDirectoryService(roomRepository, fileTransferRepository);
    }

    @Test
    void createFileOffer_issuesTokenAndPersistsAudit() {
        RoomEntity room = new RoomEntity(3L, "Lab", "", "230.0.0.3", 5503, 1L, Instant.now());
        when(roomRepository.findById(3L)).thenReturn(Optional.of(room));
        when(roomRepository.isMember(3L, 1L)).thenReturn(true);

        service.registerPeer(1L, "alice", "127.0.0.1", new PeerRegisterRequest(45001, 45002, 45003));
        String sha = Sha256Util.sha256Hex("sample");
        var event = service.createFileOffer(1L, "alice", new FileOfferRequest(3L, null, "slides.pdf", 2048L, sha));

        assertThat(event.senderIp()).isEqualTo("127.0.0.1");
        assertThat(event.senderP2pTcpPort()).isEqualTo(45001);
        assertThat(event.transferToken()).isNotBlank();
        verify(fileTransferRepository).create(any());
    }

    @Test
    void startMulticast_enforcesSingleActivePresenterPerRoom() {
        RoomEntity room = new RoomEntity(3L, "Lab", "", "230.0.0.3", 5503, 1L, Instant.now());
        when(roomRepository.findById(3L)).thenReturn(Optional.of(room));
        when(roomRepository.isMember(3L, 1L)).thenReturn(true);
        when(roomRepository.isMember(3L, 2L)).thenReturn(true);

        var active = service.startMulticast(3L, 1L, "alice", "Lecture 1");
        assertThat(active.multicastIp()).isEqualTo("230.0.0.3");
        assertThat(active.active()).isTrue();

        assertThatThrownBy(() -> service.startMulticast(3L, 2L, "bob", "Hijack"))
                .isInstanceOf(CollabException.class);

        var stopped = service.stopMulticast(3L, 1L);
        assertThat(stopped.active()).isFalse();
    }
}
