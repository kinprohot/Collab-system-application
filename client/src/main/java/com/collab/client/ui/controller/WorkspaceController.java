package com.collab.client.ui.controller;

import com.collab.client.net.multicast.MulticastRoomSession;
import com.collab.client.service.CollabClientEngine;
import com.collab.client.ui.component.FileTransferCell;
import com.collab.client.ui.component.MessageCell;
import com.collab.client.ui.util.FxThreadUtil;
import com.collab.client.ui.util.ThemeService;
import com.collab.client.ui.viewmodel.FileTransferItem;
import com.collab.client.ui.viewmodel.WorkspaceViewModel;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.PresenceEventDto;
import com.collab.common.dto.chat.RoomDto;
import com.collab.common.dto.p2p.FileOfferEvent;
import com.collab.common.dto.p2p.FileRelayChunkDto;
import com.collab.common.dto.p2p.MediaInviteEvent;
import com.collab.common.dto.p2p.MediaResponseEvent;
import com.collab.common.dto.p2p.MulticastInfoDto;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuestionDto;
import com.collab.common.dto.quiz.QuizAnswerDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.protocol.tcp.PacketEnvelope;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/**
 * Coordinates the main multi-protocol collaboration workspace while delegating state to {@link WorkspaceViewModel}
 * and network operations to {@link CollabClientEngine}.
 */
public final class WorkspaceController {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceController.class);

    @FXML private BorderPane rootPane;
    @FXML private Label connectionBadge;
    @FXML private Label activeRoomBadge;
    @FXML private Label userBadgeLabel;
    @FXML private CheckBox reducedMotionCheck;
    @FXML private Button themeToggleBtn;
    @FXML private Button logoutBtn;
    @FXML private HBox announcementBanner;
    @FXML private Label announcementBannerLabel;
    @FXML private Button dismissAnnouncementBtn;
    @FXML private HBox incomingCallBanner;
    @FXML private Label incomingCallLabel;
    @FXML private Button acceptCallBtn;
    @FXML private Button rejectCallBtn;
    @FXML private Label roomsLabel;
    @FXML private Button refreshRoomsBtn;
    @FXML private Button createRoomBtn;
    @FXML private ListView<RoomDto> roomsListView;
    @FXML private Label onlineUsersLabel;
    @FXML private ListView<UserSummaryDto> onlineUsersListView;
    @FXML private TabPane mainTabs;
    @FXML private Button loadHistoryBtn;
    @FXML private Button attachFileBtn;
    @FXML private ListView<ChatMessageDto> chatListView;
    @FXML private TextField chatInputField;
    @FXML private Button sendMessageBtn;
    @FXML private Label callPeerLabel;
    @FXML private ComboBox<UserSummaryDto> callPeerCombo;
    @FXML private Button clearCallPeerBtn;
    @FXML private Button startVoiceCallBtn;
    @FXML private Button startScreenCallBtn;
    @FXML private Button muteBtn;
    @FXML private Button endCallBtn;
    @FXML private Label callStatusLabel;
    @FXML private StackPane screenContainer;
    @FXML private Label screenPlaceholderLabel;
    @FXML private ImageView remoteScreenView;
    @FXML private Label multicastStatusLabel;
    @FXML private Button startPresenterBtn;
    @FXML private Button broadcastSlideBtn;
    @FXML private Button stopPresenterBtn;
    @FXML private TextField announcementInputField;
    @FXML private Button sendAnnouncementBtn;
    @FXML private StackPane slideContainer;
    @FXML private Label slidePlaceholderLabel;
    @FXML private ImageView slideImageView;
    @FXML private Label announcementsLabel;
    @FXML private ListView<String> announcementsListView;
    @FXML private Button refreshQuizzesBtn;
    @FXML private Button createQuizBtn;
    @FXML private Label quizTimerLabel;
    @FXML private Label quizzesLabel;
    @FXML private ListView<QuizSummaryDto> quizListView;
    @FXML private Button startQuizBtn;
    @FXML private Label activeQuizTitleLabel;
    @FXML private VBox quizQuestionsBox;
    @FXML private Button submitQuizBtn;
    @FXML private Label quizResultLabel;
    @FXML private Label leaderboardLabel;
    @FXML private TableView<LeaderboardEntryDto> leaderboardTable;
    @FXML private TableColumn<LeaderboardEntryDto, Integer> rankCol;
    @FXML private TableColumn<LeaderboardEntryDto, String> studentCol;
    @FXML private TableColumn<LeaderboardEntryDto, String> scoreCol;
    @FXML private TableColumn<LeaderboardEntryDto, String> durationCol;
    @FXML private Label fileTransfersLabel;
    @FXML private ListView<FileTransferItem> fileTransfersListView;
    @FXML private HBox toastBar;
    @FXML private Label toastLabel;
    @FXML private Button dismissToastBtn;

    private Stage stage;
    private WorkspaceViewModel vm;
    private CollabClientEngine engine;
    private ThemeService themeService;
    private Runnable onLogout;

    private final Map<String, Path> pendingHostedPaths = new ConcurrentHashMap<>();
    private final Map<Long, ToggleGroup> quizToggleGroups = new HashMap<>();
    private final BooleanProperty roomsBusy = new SimpleBooleanProperty(false);
    private final BooleanProperty historyBusy = new SimpleBooleanProperty(false);
    private final BooleanProperty fileUploadBusy = new SimpleBooleanProperty(false);
    private final BooleanProperty quizzesBusy = new SimpleBooleanProperty(false);
    private final BooleanProperty quizLoadBusy = new SimpleBooleanProperty(false);

    private volatile MediaInviteEvent pendingInvite;
    private volatile String activeCallId = "";
    private Timeline quizCountdown;
    private long quizStartEpochMs;
    private int quizRemainingSec;

    private FxThreadUtil.LatestFrameDispatcher<byte[]> screenFrameDispatcher;
    private FxThreadUtil.LatestFrameDispatcher<byte[]> slideFrameDispatcher;

    public void init(
            Stage stage,
            WorkspaceViewModel vm,
            CollabClientEngine engine,
            ThemeService themeService,
            Runnable onLogout
    ) {
        this.stage = stage;
        this.vm = vm;
        this.engine = engine;
        this.themeService = themeService;
        this.onLogout = onLogout;

        this.screenFrameDispatcher = new FxThreadUtil.LatestFrameDispatcher<>(this::renderRemoteScreen);
        this.slideFrameDispatcher = new FxThreadUtil.LatestFrameDispatcher<>(this::renderSlideImage);

        setupControls();
        setupAccessibility();
        setupBindings();
        setupTcpEventBridge();
        handleRefreshRooms();
        handleRefreshQuizzes();
    }

    public void registerAccelerators(Scene scene) {
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN),
                () -> roomsListView.requestFocus());
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.M, KeyCombination.SHORTCUT_DOWN),
                this::handleToggleMute);
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.ESCAPE),
                this::handleDismissToast);
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            KeyCode digit = KeyCode.valueOf("DIGIT" + (i + 1));
            scene.getAccelerators().put(
                    new KeyCodeCombination(digit, KeyCombination.SHORTCUT_DOWN),
                    () -> mainTabs.getSelectionModel().select(tabIdx));
        }
    }

    private void setupControls() {
        refreshRoomsBtn.setGraphic(new FontIcon("mdi2r-refresh"));
        createRoomBtn.setGraphic(new FontIcon("mdi2p-plus"));
        sendMessageBtn.setGraphic(new FontIcon("mdi2s-send"));
        attachFileBtn.setGraphic(new FontIcon("mdi2p-paperclip"));
        startVoiceCallBtn.setGraphic(new FontIcon("mdi2p-phone"));
        startScreenCallBtn.setGraphic(new FontIcon("mdi2m-monitor-share"));
        muteBtn.setGraphic(new FontIcon("mdi2m-microphone"));
        endCallBtn.setGraphic(new FontIcon("mdi2p-phone-hangup"));
        connectionBadge.setGraphic(new FontIcon("mdi2c-check-circle-outline"));

        UserSummaryDto user = vm.currentUserProperty().get();
        String userText = user.displayName() + " (@" + user.username() + ")";
        userBadgeLabel.setText(userText);
        userBadgeLabel.setTooltip(new Tooltip(userText));

        roomsListView.setItems(vm.getRooms());
        roomsListView.setPlaceholder(new Label("No rooms yet. Create one to start!"));
        roomsListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(RoomDto item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setAccessibleText(null);
                } else {
                    String txt = item.name() + " (" + item.onlineCount() + " online) • " + item.multicastIp();
                    setText(txt);
                    setAccessibleText(txt + ". Press Enter to join");
                }
            }
        });
        roomsListView.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) {
                RoomDto selected = roomsListView.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    joinSelectedRoom(selected);
                    e.consume();
                }
            }
        });
        roomsListView.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                RoomDto selected = roomsListView.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    joinSelectedRoom(selected);
                }
            }
        });

        onlineUsersListView.setItems(vm.getOnlineUsers());
        onlineUsersListView.setPlaceholder(new Label("Join a room to view peers"));
        onlineUsersListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(UserSummaryDto item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.displayName() + " (@" + item.username() + ")");
            }
        });

        setupCallPeerCombo();

        chatListView.setItems(vm.getChatMessages());
        chatListView.setPlaceholder(new Label("No messages yet. Say hello!"));
        chatListView.setCellFactory(lv -> new MessageCell(vm.getLinkPreviews(), user.userId()));

        fileTransfersListView.setItems(vm.getFileTransfers());
        fileTransfersListView.setPlaceholder(new Label("No active P2P file transfers"));
        fileTransfersListView.setCellFactory(lv -> new FileTransferCell(this::downloadOrResumeTransfer, this::cancelTransfer));

        announcementsListView.setItems(vm.getAnnouncements());
        announcementsListView.setPlaceholder(new Label("Multicast announcements appear here"));

        quizListView.setItems(vm.getQuizzes());
        quizListView.setPlaceholder(new Label("No active quizzes"));
        quizListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(QuizSummaryDto item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.title() + " (" + item.questionCount() + " Qs, " + item.durationSec() + "s)");
            }
        });

        setupLeaderboardTable();

        remoteScreenView.fitWidthProperty().bind(Bindings.max(0.0, screenContainer.widthProperty().subtract(24)));
        remoteScreenView.fitHeightProperty().bind(Bindings.max(0.0, screenContainer.heightProperty().subtract(24)));
        slideImageView.fitWidthProperty().bind(Bindings.max(0.0, slideContainer.widthProperty().subtract(24)));
        slideImageView.fitHeightProperty().bind(Bindings.max(0.0, slideContainer.heightProperty().subtract(24)));

        updateThemeToggleVisual();
    }

    private void setupCallPeerCombo() {
        callPeerCombo.setItems(vm.getOnlineUsers());
        callPeerCombo.setPromptText("All room peers");
        callPeerCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(UserSummaryDto u) {
                return u == null ? "All room peers" : u.displayName() + " (@" + u.username() + ")";
            }

            @Override
            public UserSummaryDto fromString(String s) {
                return null;
            }
        });
        callPeerCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(UserSummaryDto item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.displayName() + " (@" + item.username() + ")");
            }
        });
        callPeerCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(UserSummaryDto item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "All room peers" : item.displayName() + " (@" + item.username() + ")");
            }
        });
    }

    private void setupLeaderboardTable() {
        leaderboardTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        rankCol.setCellValueFactory(d -> new ReadOnlyObjectWrapper<>(d.getValue().rank()));
        rankCol.setCellFactory(col -> tabularCell());
        studentCol.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().displayName()));
        scoreCol.setCellValueFactory(d -> new ReadOnlyStringWrapper(
                d.getValue().score() + "/" + d.getValue().maxScore()));
        scoreCol.setCellFactory(col -> tabularCell());
        durationCol.setCellValueFactory(d -> new ReadOnlyStringWrapper(
                String.format("%.1fs", d.getValue().durationMs() / 1000.0)));
        durationCol.setCellFactory(col -> tabularCell());
        leaderboardTable.setItems(vm.getLeaderboard());
        leaderboardTable.setPlaceholder(new Label("No submissions yet"));
    }

    private static <T> TableCell<LeaderboardEntryDto, T> tabularCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.toString());
                if (!getStyleClass().contains("tabular-cell")) {
                    getStyleClass().add("tabular-cell");
                }
            }
        };
    }

    private void setupAccessibility() {
        roomsLabel.setLabelFor(roomsListView);
        onlineUsersLabel.setLabelFor(onlineUsersListView);
        callPeerLabel.setLabelFor(callPeerCombo);
        announcementsLabel.setLabelFor(announcementsListView);
        quizzesLabel.setLabelFor(quizListView);
        leaderboardLabel.setLabelFor(leaderboardTable);
        fileTransfersLabel.setLabelFor(fileTransfersListView);

        refreshRoomsBtn.setAccessibleText("Refresh rooms");
        refreshRoomsBtn.setTooltip(new Tooltip("Refresh rooms list"));
        createRoomBtn.setAccessibleText("Create new room");
        createRoomBtn.setTooltip(new Tooltip("Create new collaborative room"));
        roomsListView.setAccessibleText("Rooms list");
        roomsListView.setAccessibleHelp("Select a room and press Enter or double-click to join");
        chatInputField.setAccessibleText("Chat message");
        chatInputField.setAccessibleHelp("Type a message or URL and press Enter to send");
        announcementInputField.setAccessibleText("Multicast announcement message");
        clearCallPeerBtn.setAccessibleText("Reset target peer to all room members");
        clearCallPeerBtn.setTooltip(new Tooltip("Call all online members in the room"));
    }

    private void setupBindings() {
        reducedMotionCheck.selectedProperty().bindBidirectional(vm.reducedMotionProperty());
        reducedMotionCheck.selectedProperty().addListener((o, oldV, newV) -> themeService.setReducedMotion(newV));

        refreshRoomsBtn.disableProperty().bind(roomsBusy);
        createRoomBtn.disableProperty().bind(roomsBusy);
        loadHistoryBtn.disableProperty().bind(vm.activeRoomProperty().isNull().or(historyBusy));
        attachFileBtn.disableProperty().bind(vm.activeRoomProperty().isNull().or(fileUploadBusy));
        sendMessageBtn.disableProperty().bind(vm.activeRoomProperty().isNull());

        startVoiceCallBtn.disableProperty().bind(vm.activeRoomProperty().isNull());
        startScreenCallBtn.disableProperty().bind(vm.activeRoomProperty().isNull());
        muteBtn.disableProperty().bind(vm.callActiveProperty().not());
        endCallBtn.disableProperty().bind(vm.callActiveProperty().not());

        startPresenterBtn.disableProperty().bind(vm.activeRoomProperty().isNull());
        sendAnnouncementBtn.disableProperty().bind(vm.activeRoomProperty().isNull());
        stopPresenterBtn.disableProperty().bind(vm.activePresentationProperty().isNull());
        broadcastSlideBtn.disableProperty().bind(vm.activePresentationProperty().isNull());

        refreshQuizzesBtn.disableProperty().bind(quizzesBusy);
        createQuizBtn.disableProperty().bind(quizzesBusy);
        startQuizBtn.disableProperty().bind(
                quizListView.getSelectionModel().selectedItemProperty().isNull().or(quizLoadBusy));

        callStatusLabel.textProperty().bind(vm.callStatusTextProperty());
        toastLabel.textProperty().bind(vm.toastMessageProperty());
        toastBar.visibleProperty().bind(vm.toastMessageProperty().isNotEmpty());
        toastBar.managedProperty().bind(vm.toastMessageProperty().isNotEmpty());
        vm.toastMessageProperty().addListener((o, oldV, newV) -> applyToastPresentation(newV));
    }

    private void applyToastPresentation(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        String kind = vm.toastKindProperty().get();
        toastBar.getStyleClass().removeAll("toast-error", "toast-success", "toast-info");
        String cssClass = switch (kind) {
            case "ERROR" -> "toast-error";
            case "SUCCESS" -> "toast-success";
            default -> "toast-info";
        };
        toastBar.getStyleClass().add(cssClass);
        String icon = switch (kind) {
            case "ERROR" -> "mdi2a-alert-circle-outline";
            case "SUCCESS" -> "mdi2c-check-circle-outline";
            default -> "mdi2i-information-outline";
        };
        toastLabel.setGraphic(new FontIcon(icon));
        if (!vm.reducedMotionProperty().get()) {
            FadeTransition ft = new FadeTransition(Duration.millis(180), toastBar);
            ft.setFromValue(0.2);
            ft.setToValue(1.0);
            ft.play();
        }
    }

    private void setupTcpEventBridge() {
        engine.addTcpEventListener(env -> FxThreadUtil.runOnFx(() -> {
            try {
                handleTcpEvent(env);
            } catch (RuntimeException ex) {
                log.warn("Failed to process TCP event {}: {}", env.type(), safeErrorMessage(ex), ex);
            }
        }));
        engine.addDisconnectListener(reason -> FxThreadUtil.runOnFx(() -> {
            connectionBadge.setText("Disconnected");
            connectionBadge.setGraphic(new FontIcon("mdi2a-alert-circle-outline"));
            vm.showToast("ERROR", "Connection lost: " + (reason == null || reason.isBlank() ? "Disconnected" : reason));
        }));
    }

    private void handleTcpEvent(PacketEnvelope env) {
        RoomDto active = vm.activeRoomProperty().get();
        UserSummaryDto currentUser = vm.currentUserProperty().get();
        switch (env.type()) {
            case CHAT_MESSAGE_EVENT -> {
                ChatMessageDto msg = env.payloadAs(ChatMessageDto.class);
                if (active != null && active.id() == msg.roomId()) {
                    vm.appendMessage(msg);
                    chatListView.scrollTo(vm.getChatMessages().size() - 1);
                }
            }
            case LINK_PREVIEW_EVENT -> {
                LinkPreviewDto preview = env.payloadAs(LinkPreviewDto.class);
                vm.attachLinkPreview(preview);
                chatListView.refresh();
            }
            case PRESENCE_EVENT -> {
                PresenceEventDto pres = env.payloadAs(PresenceEventDto.class);
                if (active != null && active.id() == pres.roomId()) {
                    vm.getOnlineUsers().setAll(pres.onlineUsers());
                }
            }
            case FILE_OFFER_EVENT -> {
                FileOfferEvent offer = env.payloadAs(FileOfferEvent.class);
                Path hostedPath = pendingHostedPaths.remove(offer.fileName() + ":" + offer.sha256());
                if (hostedPath != null && currentUser != null && offer.senderId() == currentUser.userId()) {
                    try {
                        engine.registerHostedOffer(offer, hostedPath);
                    } catch (IOException ex) {
                        vm.showToast("ERROR", "Failed to host file for P2P: " + safeErrorMessage(ex));
                    }
                }
                if (active != null && active.id() == offer.roomId()) {
                    engine.rememberOffer(offer);
                    vm.registerOrFindTransfer(offer);
                    vm.showToast("INFO", offer.senderUsername() + " shared " + offer.fileName());
                }
            }
            case FILE_RELAY_CHUNK -> {
                FileRelayChunkDto chunk = env.payloadAs(FileRelayChunkDto.class);
                if (active != null && active.id() == chunk.roomId()) {
                    engine.handleRelayedFileChunk(chunk, msg -> FxThreadUtil.runOnFx(() -> vm.showToast("SUCCESS", msg)));
                }
            }
            case MEDIA_INVITE_EVENT -> {
                MediaInviteEvent invite = env.payloadAs(MediaInviteEvent.class);
                if (active != null && active.id() == invite.roomId()
                        && currentUser != null && invite.callerId() != currentUser.userId()) {
                    pendingInvite = invite;
                    String desc = "Incoming " + (invite.screenShare() ? "Screen & Voice" : "Voice")
                            + " call from " + invite.callerUsername();
                    incomingCallLabel.setText(desc);
                    acceptCallBtn.setAccessibleText("Accept " + desc);
                    rejectCallBtn.setAccessibleText("Decline " + desc);
                    incomingCallBanner.setVisible(true);
                    incomingCallBanner.setManaged(true);
                    vm.showToast("INFO", desc);
                }
            }
            case MEDIA_RESPONSE_EVENT -> {
                MediaResponseEvent res = env.payloadAs(MediaResponseEvent.class);
                if (res.accepted()) {
                    vm.callActiveProperty().set(true);
                    vm.callStatusTextProperty().set("In call with " + res.responderUsername());
                    engine.handleMediaResponse(res, true, vm.screenSharingProperty().get(),
                            screenFrameDispatcher::submit);
                } else {
                    vm.screenSharingProperty().set(false);
                    vm.showToast("INFO", res.responderUsername() + " declined the call");
                }
            }
            case MEDIA_END_EVENT -> resetCallUiState("Call ended");
            case MULTICAST_START_EVENT -> {
                MulticastInfoDto info = env.payloadAs(MulticastInfoDto.class);
                if (active != null && info != null && active.id() == info.roomId()) {
                    vm.activePresentationProperty().set(info);
                    multicastStatusLabel.setText("Live: " + info.title() + " by " + info.presenterUsername()
                            + " (" + info.multicastIp() + ":" + info.multicastPort() + ")");
                }
            }
            case MULTICAST_STOP_EVENT -> {
                MulticastInfoDto info = env.payloadAs(MulticastInfoDto.class);
                if (active != null && (info == null || active.id() == info.roomId())) {
                    vm.activePresentationProperty().set(null);
                    multicastStatusLabel.setText("Multicast idle");
                }
            }
            default -> {
            }
        }
    }

    @FXML
    private void handleRefreshRooms() {
        roomsBusy.set(true);
        engine.listRooms().whenComplete((list, err) -> FxThreadUtil.runOnFx(() -> {
            roomsBusy.set(false);
            if (err != null) {
                vm.showToast("ERROR", "Failed to load rooms: " + safeErrorMessage(err));
                return;
            }
            vm.getRooms().setAll(list);
        }));
    }

    @FXML
    private void handleCreateRoom() {
        Dialog<RoomDto> dialog = new Dialog<>();
        dialog.initOwner(stage);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Create Room");
        dialog.setHeaderText("Create a collaborative room with dedicated Multicast group");
        ButtonType createType = new ButtonType("Create", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(createType, ButtonType.CANCEL);
        themeService.styleDialog(dialog);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        TextField nameField = new TextField();
        nameField.setPromptText("e.g. Java Network Lab");
        TextField descField = new TextField();
        descField.setPromptText("Optional topic");
        Label nameLbl = new Label("_Room Name:");
        nameLbl.setMnemonicParsing(true);
        nameLbl.setLabelFor(nameField);
        Label descLbl = new Label("_Description:");
        descLbl.setMnemonicParsing(true);
        descLbl.setLabelFor(descField);
        Label errLbl = new Label("Room name cannot be blank");
        errLbl.getStyleClass().add("field-error-text");
        errLbl.visibleProperty().bind(Bindings.createBooleanBinding(
                () -> nameField.getText() == null || nameField.getText().isBlank(), nameField.textProperty()));
        errLbl.managedProperty().bind(errLbl.visibleProperty());

        grid.addRow(0, nameLbl, nameField);
        grid.addRow(1, descLbl, descField);
        grid.add(errLbl, 1, 2);
        dialog.getDialogPane().setContent(grid);

        Node okBtn = dialog.getDialogPane().lookupButton(createType);
        okBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> nameField.getText() == null || nameField.getText().isBlank(), nameField.textProperty()));
        Platform.runLater(nameField::requestFocus);

        dialog.setResultConverter(btn -> btn == createType
                ? new RoomDto(0, nameField.getText().trim(), descField.getText().trim(), "", 0, 0) : null);

        Optional<RoomDto> res = dialog.showAndWait();
        res.ifPresent(req -> {
            roomsBusy.set(true);
            engine.createRoom(req.name(), req.description())
                    .whenComplete((created, err) -> FxThreadUtil.runOnFx(() -> {
                        roomsBusy.set(false);
                        if (err != null) {
                            vm.showToast("ERROR", safeErrorMessage(err));
                            return;
                        }
                        RoomDto current = vm.activeRoomProperty().get();
                        if (current != null && current.id() != created.id()) {
                            engine.leaveRoom(current.id()).exceptionally(leaveErr -> null);
                        }
                        handleRefreshRooms();
                        activateRoom(created);
                    }));
        });
    }

    private void joinSelectedRoom(RoomDto room) {
        RoomDto current = vm.activeRoomProperty().get();
        if (current != null && current.id() == room.id()) {
            return;
        }
        long previousRoomId = current == null ? -1L : current.id();
        engine.joinRoom(room.id()).whenComplete((joined, err) -> FxThreadUtil.runOnFx(() -> {
            if (err != null) {
                vm.showToast("ERROR", "Cannot join room: " + safeErrorMessage(err));
                return;
            }
            if (previousRoomId > 0 && previousRoomId != joined.id()) {
                engine.leaveRoom(previousRoomId).exceptionally(leaveErr -> null);
            }
            activateRoom(joined);
        }));
    }

    private void activateRoom(RoomDto room) {
        vm.activeRoomProperty().set(room);
        vm.getChatMessages().clear();
        vm.getOnlineUsers().clear();
        vm.getAnnouncements().clear();
        vm.activePresentationProperty().set(null);
        vm.latestSlideBytesProperty().set(null);
        announcementBannerLabel.setText("");
        announcementBanner.setVisible(false);
        announcementBanner.setManaged(false);
        multicastStatusLabel.setText("Multicast idle");
        slidePlaceholderLabel.setVisible(true);
        slideImageView.setImage(null);
        String roomTitle = room.name() + " • " + room.multicastIp() + ":" + room.multicastPort();
        activeRoomBadge.setText(roomTitle);
        activeRoomBadge.setTooltip(new Tooltip(roomTitle));

        historyBusy.set(true);
        engine.loadHistory(room.id(), null, 50).whenComplete((hist, err) -> FxThreadUtil.runOnFx(() -> {
            historyBusy.set(false);
            if (err != null) {
                vm.showToast("ERROR", "Failed to load chat history: " + safeErrorMessage(err));
                return;
            }
            if (hist != null) {
                vm.prependHistory(hist.messages());
            }
        }));

        try {
            engine.startMulticastListening(room, new MulticastRoomSession.MulticastListener() {
                @Override
                public void onAnnouncement(int presenterId, String message) {
                    FxThreadUtil.runOnFx(() -> {
                        vm.addAnnouncement(message);
                        announcementBannerLabel.setText("Announcement: " + message);
                        announcementBanner.setVisible(true);
                        announcementBanner.setManaged(true);
                    });
                }

                @Override
                public void onSlideReceived(int presenterId, byte[] imageBytes) {
                    slideFrameDispatcher.submit(imageBytes);
                }
            });
        } catch (IOException ex) {
            vm.showToast("ERROR", "Multicast join warning: " + safeErrorMessage(ex));
        }
    }

    @FXML
    private void handleLoadOlderHistory() {
        RoomDto room = vm.activeRoomProperty().get();
        if (room == null || vm.getChatMessages().isEmpty()) {
            return;
        }
        long oldestId = vm.getChatMessages().get(0).id();
        historyBusy.set(true);
        engine.loadHistory(room.id(), oldestId, 50).whenComplete((hist, err) -> FxThreadUtil.runOnFx(() -> {
            historyBusy.set(false);
            if (err != null) {
                vm.showToast("ERROR", "Failed to load older messages: " + safeErrorMessage(err));
                return;
            }
            if (hist != null) {
                vm.prependHistory(hist.messages());
            }
        }));
    }

    @FXML
    private void handleSendMessage() {
        RoomDto room = vm.activeRoomProperty().get();
        if (room == null) {
            vm.showToast("ERROR", "Select or create a room first");
            return;
        }
        String text = chatInputField.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        engine.sendChatMessage(room.id(), text.trim());
        chatInputField.clear();
    }

    @FXML
    private void handleOfferFile() {
        RoomDto room = vm.activeRoomProperty().get();
        if (room == null) {
            vm.showToast("ERROR", "Join a room before sending files");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle("Select File to Share via P2P");
        File chosen = fc.showOpenDialog(stage);
        if (chosen == null) {
            return;
        }
        Path path = chosen.toPath();
        Path fileNamePath = path.getFileName();
        String fileName = fileNamePath == null ? chosen.getName() : fileNamePath.toString();
        fileUploadBusy.set(true);
        CompletableFuture.supplyAsync(() -> {
            try {
                return Sha256Util.sha256File(path);
            } catch (IOException ex) {
                throw new CompletionException(ex);
            }
        }).thenCompose(sha -> {
            String key = fileName + ":" + sha;
            pendingHostedPaths.put(key, path);
            return engine.offerFile(room.id(), null, path)
                    .whenComplete((offerMeta, offerErr) -> {
                        if (offerErr != null) {
                            pendingHostedPaths.remove(key, path);
                        }
                    });
        }).whenComplete((offerMeta, err) -> FxThreadUtil.runOnFx(() -> {
            fileUploadBusy.set(false);
            if (err != null) {
                vm.showToast("ERROR", "Failed to share file: " + safeErrorMessage(err));
                return;
            }
            vm.showToast("SUCCESS", "Offered " + fileName + " for P2P download");
        }));
    }

    private void downloadOrResumeTransfer(FileTransferItem item) {
        item.resetForResume();
        engine.downloadOffer(item.getOffer(), item.getCancelRequested(),
                (done, total) -> FxThreadUtil.runOnFx(() -> item.updateProgress(done, total)))
                .whenComplete((savedPath, err) -> FxThreadUtil.runOnFx(() -> {
                    if (err != null) {
                        item.statusProperty().set(item.getCancelRequested().get() ? "PAUSED" : "FAILED");
                        vm.showToast("ERROR", safeErrorMessage(err));
                        return;
                    }
                    item.statusProperty().set("VERIFIED");
                    vm.showToast("SUCCESS", "Downloaded & verified SHA-256: " + savedPath.getFileName());
                }));
    }

    private void cancelTransfer(FileTransferItem item) {
        item.getCancelRequested().set(true);
        item.statusProperty().set("PAUSED");
        engine.cancelFileTransfer(item.getOffer().transferId(), item.getOffer().roomId(), "User paused");
    }

    @FXML
    private void handleClearCallPeer() {
        callPeerCombo.setValue(null);
    }

    @FXML
    private void handleStartVoiceCall() {
        startCall(true, false);
    }

    @FXML
    private void handleStartScreenShare() {
        startCall(true, true);
    }

    private void startCall(boolean voice, boolean screen) {
        RoomDto room = vm.activeRoomProperty().get();
        if (room == null) {
            vm.showToast("ERROR", "Join a room before starting a call");
            return;
        }
        UserSummaryDto peer = callPeerCombo.getValue();
        Long targetId = peer != null ? peer.userId() : null;
        vm.screenSharingProperty().set(screen);
        vm.callStatusTextProperty().set("Calling room" + (peer != null ? " (" + peer.displayName() + ")" : "") + "...");
        engine.sendMediaInvite(room.id(), targetId, voice, screen);
    }

    @FXML
    private void handleAcceptCall() {
        MediaInviteEvent invite = pendingInvite;
        if (invite == null) {
            return;
        }
        activeCallId = invite.callId();
        incomingCallBanner.setVisible(false);
        incomingCallBanner.setManaged(false);
        vm.callActiveProperty().set(true);
        vm.callStatusTextProperty().set("Connected to " + invite.callerUsername());
        engine.respondToMediaInvite(invite, true, screenFrameDispatcher::submit);
    }

    @FXML
    private void handleRejectCall() {
        MediaInviteEvent invite = pendingInvite;
        if (invite != null) {
            engine.respondToMediaInvite(invite, false, null);
        }
        incomingCallBanner.setVisible(false);
        incomingCallBanner.setManaged(false);
    }

    @FXML
    private void handleToggleMute() {
        if (!vm.callActiveProperty().get()) {
            return;
        }
        boolean next = !vm.voiceMutedProperty().get();
        vm.voiceMutedProperty().set(next);
        engine.setVoiceMuted(next);
        updateMuteButtonVisual(next);
    }

    private void updateMuteButtonVisual(boolean muted) {
        muteBtn.setText(muted ? "Unmute (Ctrl+M)" : "Mute (Ctrl+M)");
        muteBtn.setGraphic(new FontIcon(muted ? "mdi2m-microphone-off" : "mdi2m-microphone"));
    }

    @FXML
    private void handleEndCall() {
        RoomDto room = vm.activeRoomProperty().get();
        engine.endMediaCall(room == null ? 0L : room.id(), activeCallId);
        resetCallUiState("Call ended");
    }

    private void resetCallUiState(String statusText) {
        vm.callActiveProperty().set(false);
        vm.screenSharingProperty().set(false);
        vm.voiceMutedProperty().set(false);
        engine.setVoiceMuted(false);
        updateMuteButtonVisual(false);
        vm.callStatusTextProperty().set(statusText);
        screenPlaceholderLabel.setVisible(true);
        remoteScreenView.setImage(null);
    }

    @FXML
    private void handleStartPresentation() {
        RoomDto room = vm.activeRoomProperty().get();
        if (room == null) {
            vm.showToast("ERROR", "Join a room first");
            return;
        }
        engine.startMulticastBroadcast(room.id(), room.name() + " Presentation");
    }

    @FXML
    private void handleStopPresentation() {
        RoomDto room = vm.activeRoomProperty().get();
        if (room != null) {
            engine.stopMulticastBroadcast(room.id());
        }
    }

    @FXML
    private void handleSendAnnouncement() {
        String text = announcementInputField.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        try {
            engine.sendMulticastAnnouncement((int) vm.currentUserProperty().get().userId(), text.trim());
            announcementInputField.clear();
        } catch (IOException ex) {
            vm.showToast("ERROR", safeErrorMessage(ex));
        }
    }

    @FXML
    private void handleBroadcastSlide() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Select Slide Image (PNG/JPG <= 200 KB)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg"));
        File file = fc.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            engine.sendMulticastSlide((int) vm.currentUserProperty().get().userId(), bytes);
            slideFrameDispatcher.submit(bytes);
        } catch (Exception ex) {
            vm.showToast("ERROR", "Slide broadcast error: " + safeErrorMessage(ex));
        }
    }

    @FXML
    private void handleRefreshQuizzes() {
        RoomDto room = vm.activeRoomProperty().get();
        quizzesBusy.set(true);
        engine.listQuizzes(room == null ? null : room.id())
                .whenComplete((list, err) -> FxThreadUtil.runOnFx(() -> {
                    quizzesBusy.set(false);
                    if (err != null) {
                        vm.showToast("ERROR", "Quiz RMI unavailable: " + safeErrorMessage(err));
                        return;
                    }
                    vm.getQuizzes().setAll(list);
                }));
    }

    @FXML
    private void handleCreateQuiz() {
        RoomDto room = vm.activeRoomProperty().get();
        Dialog<CreateQuizRequest> dialog = new Dialog<>();
        dialog.initOwner(stage);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Create Quick Quiz");
        dialog.setHeaderText("Publish a 1-question live check via Java RMI");
        ButtonType ok = new ButtonType("Publish Quiz", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        themeService.styleDialog(dialog);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new Insets(14));
        TextField titleField = new TextField("Quick Protocol Check");
        TextField qPrompt = new TextField("Which protocol provides reliable ordered byte streams?");
        TextField optA = new TextField("UDP");
        TextField optB = new TextField("TCP");
        TextField optC = new TextField("ICMP");
        ComboBox<Integer> correctIdx = new ComboBox<>();
        correctIdx.getItems().addAll(0, 1, 2);
        correctIdx.setValue(1);
        correctIdx.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer idx) {
                return idx == null ? "" : "Option " + idx;
            }

            @Override
            public Integer fromString(String s) {
                return null;
            }
        });

        Label titleLbl = new Label("Quiz _Title:");
        titleLbl.setMnemonicParsing(true);
        titleLbl.setLabelFor(titleField);
        Label qLbl = new Label("_Question:");
        qLbl.setMnemonicParsing(true);
        qLbl.setLabelFor(qPrompt);
        Label opt0Lbl = new Label("Option _0:");
        opt0Lbl.setMnemonicParsing(true);
        opt0Lbl.setLabelFor(optA);
        Label opt1Lbl = new Label("Option _1:");
        opt1Lbl.setMnemonicParsing(true);
        opt1Lbl.setLabelFor(optB);
        Label opt2Lbl = new Label("Option _2:");
        opt2Lbl.setMnemonicParsing(true);
        opt2Lbl.setLabelFor(optC);
        Label ansLbl = new Label("_Correct Answer:");
        ansLbl.setMnemonicParsing(true);
        ansLbl.setLabelFor(correctIdx);

        grid.addRow(0, titleLbl, titleField);
        grid.addRow(1, qLbl, qPrompt);
        grid.addRow(2, opt0Lbl, optA);
        grid.addRow(3, opt1Lbl, optB);
        grid.addRow(4, opt2Lbl, optC);
        grid.addRow(5, ansLbl, correctIdx);
        dialog.getDialogPane().setContent(grid);

        Node okBtn = dialog.getDialogPane().lookupButton(ok);
        okBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> isBlank(titleField.getText()) || isBlank(qPrompt.getText())
                        || isBlank(optA.getText()) || isBlank(optB.getText()) || isBlank(optC.getText()),
                titleField.textProperty(), qPrompt.textProperty(),
                optA.textProperty(), optB.textProperty(), optC.textProperty()));
        Platform.runLater(titleField::requestFocus);

        dialog.setResultConverter(btn -> btn == ok ? new CreateQuizRequest(
                room == null ? null : room.id(),
                titleField.getText().trim(),
                "Live room quiz",
                120,
                List.of(new CreateQuestionRequest(
                        qPrompt.getText().trim(),
                        List.of(optA.getText().trim(), optB.getText().trim(), optC.getText().trim()),
                        correctIdx.getValue(),
                        10))
        ) : null);

        dialog.showAndWait().ifPresent(req -> {
            quizzesBusy.set(true);
            engine.createQuiz(req).whenComplete((created, err) -> FxThreadUtil.runOnFx(() -> {
                quizzesBusy.set(false);
                if (err != null) {
                    vm.showToast("ERROR", safeErrorMessage(err));
                    return;
                }
                handleRefreshQuizzes();
                vm.showToast("SUCCESS", "Quiz published: " + created.title());
            }));
        });
    }

    @FXML
    private void handleStartSelectedQuiz() {
        QuizSummaryDto selected = quizListView.getSelectionModel().getSelectedItem();
        if (selected == null) {
            vm.showToast("ERROR", "Select a quiz first");
            return;
        }
        quizLoadBusy.set(true);
        engine.startQuiz(selected.id()).whenComplete((detail, err) -> FxThreadUtil.runOnFx(() -> {
            quizLoadBusy.set(false);
            if (err != null) {
                vm.showToast("ERROR", safeErrorMessage(err));
                return;
            }
            renderActiveQuiz(detail);
            refreshLeaderboard(detail.summary().id());
        }));
    }

    private void renderActiveQuiz(QuizDetailDto detail) {
        vm.activeQuizProperty().set(detail);
        activeQuizTitleLabel.setText(detail.summary().title());
        quizResultLabel.setText("");
        quizQuestionsBox.getChildren().clear();
        quizToggleGroups.clear();

        for (QuestionDto q : detail.questions()) {
            VBox qCard = new VBox(6);
            qCard.getStyleClass().add("surface-card");
            Label prompt = new Label(q.questionOrder() + ". " + q.prompt() + " (" + q.points() + " pts)");
            prompt.setWrapText(true);
            prompt.setStyle("-fx-font-weight: 700;");
            qCard.getChildren().add(prompt);

            ToggleGroup group = new ToggleGroup();
            List<String> opts = q.options();
            for (int i = 0; i < opts.size(); i++) {
                RadioButton rb = new RadioButton(opts.get(i));
                rb.setToggleGroup(group);
                rb.setUserData(i);
                rb.setWrapText(true);
                rb.setAccessibleText("Question " + q.questionOrder() + ", option " + (i + 1) + ": " + opts.get(i));
                qCard.getChildren().add(rb);
            }
            quizToggleGroups.put(q.id(), group);
            quizQuestionsBox.getChildren().add(qCard);
        }
        submitQuizBtn.setDisable(false);
        startQuizTimer(detail.summary().durationSec());
    }

    private void startQuizTimer(int durationSec) {
        if (quizCountdown != null) {
            quizCountdown.stop();
        }
        quizRemainingSec = durationSec;
        quizStartEpochMs = System.currentTimeMillis();
        updateTimerText();
        quizCountdown = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            quizRemainingSec = Math.max(0, quizRemainingSec - 1);
            updateTimerText();
            if (quizRemainingSec == 0) {
                quizCountdown.stop();
                handleSubmitQuiz();
            }
        }));
        quizCountdown.setCycleCount(durationSec);
        quizCountdown.play();
    }

    private void updateTimerText() {
        int m = quizRemainingSec / 60;
        int s = quizRemainingSec % 60;
        quizTimerLabel.setText(String.format("%02d:%02d", m, s));
    }

    @FXML
    private void handleSubmitQuiz() {
        QuizDetailDto quiz = vm.activeQuizProperty().get();
        if (quiz == null) {
            return;
        }
        if (quizCountdown != null) {
            quizCountdown.stop();
        }
        submitQuizBtn.setDisable(true);
        List<QuizAnswerDto> answers = new ArrayList<>();
        for (QuestionDto q : quiz.questions()) {
            ToggleGroup g = quizToggleGroups.get(q.id());
            Toggle selected = g == null ? null : g.getSelectedToggle();
            int idx = selected == null ? -1 : (Integer) selected.getUserData();
            answers.add(new QuizAnswerDto(q.id(), idx));
        }
        long elapsed = Math.max(1L, System.currentTimeMillis() - quizStartEpochMs);
        engine.submitQuiz(new QuizSubmissionDto(quiz.summary().id(), elapsed, answers))
                .whenComplete((result, err) -> FxThreadUtil.runOnFx(() -> {
                    if (err != null) {
                        submitQuizBtn.setDisable(false);
                        vm.showToast("ERROR", safeErrorMessage(err));
                        return;
                    }
                    quizResultLabel.setText("Score: " + result.score() + "/" + result.maxScore()
                            + " (" + result.correctCount() + "/" + result.totalQuestions() + " correct)");
                    refreshLeaderboard(quiz.summary().id());
                }));
    }

    private void refreshLeaderboard(long quizId) {
        engine.getLeaderboard(quizId).whenComplete((rows, err) -> FxThreadUtil.runOnFx(() -> {
            if (err != null) {
                vm.showToast("ERROR", "Failed to load leaderboard: " + safeErrorMessage(err));
                return;
            }
            if (rows != null) {
                vm.getLeaderboard().setAll(rows);
            }
        }));
    }

    private void renderRemoteScreen(byte[] jpegBytes) {
        Image img = new Image(new ByteArrayInputStream(jpegBytes));
        if (!img.isError()) {
            remoteScreenView.setImage(img);
            screenPlaceholderLabel.setVisible(false);
        }
    }

    private void renderSlideImage(byte[] imageBytes) {
        Image img = new Image(new ByteArrayInputStream(imageBytes));
        if (!img.isError()) {
            slideImageView.setImage(img);
            slidePlaceholderLabel.setVisible(false);
        }
    }

    @FXML
    private void handleToggleTheme() {
        boolean nextDark = !themeService.isDarkMode();
        vm.darkModeProperty().set(nextDark);
        themeService.applyTheme(rootPane, nextDark);
        updateThemeToggleVisual();
    }

    private void updateThemeToggleVisual() {
        boolean dark = themeService.isDarkMode();
        themeToggleBtn.setGraphic(new FontIcon(dark ? "mdi2w-white-balance-sunny" : "mdi2w-weather-night"));
        String label = dark ? "Switch to Light mode" : "Switch to Dark mode";
        themeToggleBtn.setAccessibleText(label);
        themeToggleBtn.setTooltip(new Tooltip(label));
    }

    @FXML
    private void handleDismissAnnouncement() {
        announcementBanner.setVisible(false);
        announcementBanner.setManaged(false);
    }

    @FXML
    private void handleDismissToast() {
        vm.toastMessageProperty().set("");
    }

    @FXML
    private void handleLogout() {
        if (quizCountdown != null) {
            quizCountdown.stop();
        }
        engine.logoutQuietly();
        onLogout.run();
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static String safeErrorMessage(Throwable err) {
        if (err == null) {
            return "Unknown error";
        }
        Throwable root = err;
        while (root.getCause() != null && root.getCause() != root
                && (root instanceof CompletionException
                || root instanceof ExecutionException
                || root.getClass() == RuntimeException.class)) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        return (msg == null || msg.isBlank()) ? root.getClass().getSimpleName() : msg;
    }
}
