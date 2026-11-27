package com.collab.client.ui.viewmodel;

import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAndWorkspaceViewModelTest {

    @Test
    void loginViewModel_validatesInputsAndPorts() {
        LoginViewModel vm = new LoginViewModel();
        vm.usernameProperty().set("ab");
        vm.passwordProperty().set("short");
        assertThat(vm.validateInputs()).isFalse();
        assertThat(vm.usernameErrorProperty().get()).isNotBlank();
        assertThat(vm.passwordErrorProperty().get()).isNotBlank();

        vm.usernameProperty().set("alice");
        vm.passwordProperty().set("StrongPass123!");
        vm.serverPortProperty().set("99999");
        assertThat(vm.validateInputs()).isFalse();
        assertThat(vm.errorSummaryProperty().get()).contains("ports");

        vm.serverPortProperty().set("9000");
        vm.rmiPortProperty().set("1099");
        vm.registerModeProperty().set(true);
        vm.displayNameProperty().set("  ");
        assertThat(vm.validateInputs()).isFalse();
        assertThat(vm.displayNameErrorProperty().get()).isNotBlank();

        vm.displayNameProperty().set("Alice");
        assertThat(vm.validateInputs()).isTrue();
        assertThat(vm.parsePort("9000")).isEqualTo(9000);
        assertThat(vm.parsePort("invalid")).isEqualTo(-1);
    }

    @Test
    void workspaceViewModel_deduplicatesMessagesAndExposesAllProperties() {
        WorkspaceViewModel vm = new WorkspaceViewModel();
        ChatMessageDto m1 = new ChatMessageDto(1L, 10L, 1L, "alice", "Alice", "TEXT", "First", 100L);
        ChatMessageDto m2 = new ChatMessageDto(2L, 10L, 2L, "bob", "Bob", "TEXT", "Second", 200L);

        vm.appendMessage(null);
        vm.appendMessage(m2);
        vm.appendMessage(m2);
        vm.prependHistory(null);
        vm.prependHistory(List.of());
        vm.prependHistory(List.of(m1, m2));
        assertThat(vm.getChatMessages()).containsExactly(m1, m2);

        vm.attachLinkPreview(null);
        vm.attachLinkPreview(new LinkPreviewDto(10L, 2L, "https://example.com", "Example", "Desc", null, ""));
        assertThat(vm.getLinkPreviews()).containsKey(2L);

        FileOfferEvent offer = new FileOfferEvent(
                "tx-1", 10L, 1L, "alice", 2L, "slides.pdf", 2048L, "0".repeat(64),
                "127.0.0.1", 40000, "tok");
        FileTransferItem item1 = vm.registerOrFindTransfer(offer);
        FileTransferItem item2 = vm.registerOrFindTransfer(offer);
        assertThat(item1).isSameAs(item2);
        assertThat(item1.fileNameProperty().get()).isEqualTo("slides.pdf");
        assertThat(item1.detailProperty().get()).isNotBlank();
        item1.updateProgress(1024L, 2048L);
        assertThat(item1.progressProperty().get()).isEqualTo(0.5);
        item1.resetForResume();
        assertThat(item1.statusProperty().get()).isEqualTo("RESUMING");
        item1.getCancelRequested().set(true);
        assertThat(item1.getCancelRequested().get()).isTrue();

        vm.addAnnouncement("  ");
        vm.addAnnouncement("Break 10 mins");
        assertThat(vm.getAnnouncements()).containsExactly("Break 10 mins");
        vm.showToast("SUCCESS", "Saved");
        assertThat(vm.toastKindProperty().get()).isEqualTo("SUCCESS");
        assertThat(vm.toastMessageProperty().get()).isEqualTo("Saved");

        vm.currentUserProperty().set(new UserSummaryDto(1L, "alice", "Alice", "MEMBER"));
        vm.activeRoomProperty().set(new RoomDto(10L, "Lab", "Desc", "230.0.0.10", 5510, 1));
        vm.getRooms().add(vm.activeRoomProperty().get());
        vm.getOnlineUsers().add(vm.currentUserProperty().get());
        vm.activePresentationProperty().set(new MulticastInfoDto(10L, 1L, "alice", "Slides", "230.0.0.10", 5510, true));
        vm.latestSlideBytesProperty().set(new byte[]{1, 2});
        vm.callActiveProperty().set(true);
        vm.voiceMutedProperty().set(true);
        vm.screenSharingProperty().set(true);
        vm.remoteScreenBytesProperty().set(new byte[]{3, 4});
        vm.callStatusTextProperty().set("Connected");
        vm.getQuizzes().add(new QuizSummaryDto(1L, 10L, "Q", "D", 60, 1));
        vm.activeQuizProperty().set(new QuizDetailDto(vm.getQuizzes().get(0), List.of()));
        vm.getLeaderboard().add(new LeaderboardEntryDto(1, 1L, "alice", "Alice", 10, 10, 100L, 1000L));
        vm.darkModeProperty().set(true);
        vm.reducedMotionProperty().set(true);
        vm.loadingProperty().set(true);
        vm.connectionStatusProperty().set("Online");

        assertThat(vm.callActiveProperty().get()).isTrue();
        assertThat(vm.connectionStatusProperty().get()).isEqualTo("Online");
        assertThat(vm.getLeaderboard()).hasSize(1);
    }
}
