package com.collab.client.ui.viewmodel;

import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;

import java.util.List;

/**
 * Central observable UI state for rooms, chat, link previews, P2P file transfers,
 * voice/screen calls, multicast presentation, and RMI quizzes.
 */
public final class WorkspaceViewModel {

    private final ObjectProperty<UserSummaryDto> currentUser = new SimpleObjectProperty<>();
    private final ObjectProperty<RoomDto> activeRoom = new SimpleObjectProperty<>();
    private final ObservableList<RoomDto> rooms = FXCollections.observableArrayList();
    private final ObservableList<UserSummaryDto> onlineUsers = FXCollections.observableArrayList();
    private final ObservableList<ChatMessageDto> chatMessages = FXCollections.observableArrayList();
    private final ObservableMap<Long, LinkPreviewDto> linkPreviews = FXCollections.observableHashMap();
    private final ObservableList<FileTransferItem> fileTransfers = FXCollections.observableArrayList();

    private final ObservableList<String> announcements = FXCollections.observableArrayList();
    private final ObjectProperty<MulticastInfoDto> activePresentation = new SimpleObjectProperty<>();
    private final ObjectProperty<byte[]> latestSlideBytes = new SimpleObjectProperty<>();

    private final BooleanProperty callActive = new SimpleBooleanProperty(false);
    private final BooleanProperty voiceMuted = new SimpleBooleanProperty(false);
    private final BooleanProperty screenSharing = new SimpleBooleanProperty(false);
    private final ObjectProperty<byte[]> remoteScreenBytes = new SimpleObjectProperty<>();
    private final StringProperty callStatusText = new SimpleStringProperty("No active call");

    private final ObservableList<QuizSummaryDto> quizzes = FXCollections.observableArrayList();
    private final ObjectProperty<QuizDetailDto> activeQuiz = new SimpleObjectProperty<>();
    private final ObjectProperty<QuizResultDto> latestQuizResult = new SimpleObjectProperty<>();
    private final ObservableList<LeaderboardEntryDto> leaderboard = FXCollections.observableArrayList();

    private final BooleanProperty darkMode = new SimpleBooleanProperty(false);
    private final BooleanProperty reducedMotion = new SimpleBooleanProperty(false);
    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private final StringProperty connectionStatus = new SimpleStringProperty("Connected");
    private final StringProperty toastMessage = new SimpleStringProperty("");
    private final StringProperty toastKind = new SimpleStringProperty("INFO");

    public void appendMessage(ChatMessageDto message) {
        if (message == null) {
            return;
        }
        boolean exists = chatMessages.stream().anyMatch(m -> m.id() == message.id());
        if (!exists) {
            chatMessages.add(message);
        }
    }

    public void prependHistory(List<ChatMessageDto> history) {
        if (history == null || history.isEmpty()) {
            return;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatMessageDto msg = history.get(i);
            boolean exists = chatMessages.stream().anyMatch(m -> m.id() == msg.id());
            if (!exists) {
                chatMessages.add(0, msg);
            }
        }
    }

    public void attachLinkPreview(LinkPreviewDto preview) {
        if (preview != null) {
            linkPreviews.put(preview.messageId(), preview);
        }
    }

    public FileTransferItem registerOrFindTransfer(FileOfferEvent offer) {
        for (FileTransferItem item : fileTransfers) {
            if (item.getOffer().transferId().equals(offer.transferId())) {
                return item;
            }
        }
        FileTransferItem item = new FileTransferItem(offer);
        fileTransfers.add(0, item);
        return item;
    }

    public void addAnnouncement(String text) {
        if (text != null && !text.isBlank()) {
            announcements.add(0, text.trim());
        }
    }

    public void showToast(String kind, String message) {
        toastKind.set(kind);
        toastMessage.set(message);
    }

    public ObjectProperty<UserSummaryDto> currentUserProperty() { return currentUser; }
    public ObjectProperty<RoomDto> activeRoomProperty() { return activeRoom; }
    public ObservableList<RoomDto> getRooms() { return rooms; }
    public ObservableList<UserSummaryDto> getOnlineUsers() { return onlineUsers; }
    public ObservableList<ChatMessageDto> getChatMessages() { return chatMessages; }
    public ObservableMap<Long, LinkPreviewDto> getLinkPreviews() { return linkPreviews; }
    public ObservableList<FileTransferItem> getFileTransfers() { return fileTransfers; }
    public ObservableList<String> getAnnouncements() { return announcements; }
    public ObjectProperty<MulticastInfoDto> activePresentationProperty() { return activePresentation; }
    public ObjectProperty<byte[]> latestSlideBytesProperty() { return latestSlideBytes; }
    public BooleanProperty callActiveProperty() { return callActive; }
    public BooleanProperty voiceMutedProperty() { return voiceMuted; }
    public BooleanProperty screenSharingProperty() { return screenSharing; }
    public ObjectProperty<byte[]> remoteScreenBytesProperty() { return remoteScreenBytes; }
    public StringProperty callStatusTextProperty() { return callStatusText; }
    public ObservableList<QuizSummaryDto> getQuizzes() { return quizzes; }
    public ObjectProperty<QuizDetailDto> activeQuizProperty() { return activeQuiz; }
    public ObjectProperty<QuizResultDto> latestQuizResultProperty() { return latestQuizResult; }
    public ObservableList<LeaderboardEntryDto> getLeaderboard() { return leaderboard; }
    public BooleanProperty darkModeProperty() { return darkMode; }
    public BooleanProperty reducedMotionProperty() { return reducedMotion; }
    public BooleanProperty loadingProperty() { return loading; }
    public StringProperty connectionStatusProperty() { return connectionStatus; }
    public StringProperty toastMessageProperty() { return toastMessage; }
    public StringProperty toastKindProperty() { return toastKind; }
}
