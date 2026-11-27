package com.collab.client.ui.component;

import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.LinkPreviewDto;
import javafx.beans.binding.Bindings;
import javafx.collections.ObservableMap;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Virtualized ListCell rendering chat messages and attached {@link LinkPreviewCard}s without binding leaks.
 */
public final class MessageCell extends ListCell<ChatMessageDto> {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private final ObservableMap<Long, LinkPreviewDto> previews;
    private final long currentUserId;
    private VBox boundCard;
    private LinkPreviewCard currentPreviewCard;

    public MessageCell(ObservableMap<Long, LinkPreviewDto> previews, long currentUserId) {
        this.previews = previews;
        this.currentUserId = currentUserId;
        setOnKeyPressed(e -> {
            if ((e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.O) && currentPreviewCard != null) {
                currentPreviewCard.openExternalUrl();
                e.consume();
            }
        });
    }

    @Override
    protected void updateItem(ChatMessageDto item, boolean empty) {
        super.updateItem(item, empty);
        if (boundCard != null) {
            boundCard.maxWidthProperty().unbind();
            boundCard = null;
        }
        if (empty || item == null) {
            currentPreviewCard = null;
            setText(null);
            setGraphic(null);
            setAccessibleText(null);
            setAccessibleHelp(null);
            return;
        }

        boolean self = item.senderId() == currentUserId;
        VBox card = new VBox(6);
        card.getStyleClass().add("surface-card");
        card.setMinWidth(0);
        if (getListView() != null) {
            card.maxWidthProperty().bind(Bindings.min(620.0, getListView().widthProperty().subtract(44)));
            boundCard = card;
        } else {
            card.setMaxWidth(620);
        }

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        String authorText = self ? item.senderDisplayName() + " (You)" : item.senderDisplayName();
        Label author = new Label(authorText);
        author.setStyle("-fx-font-weight: 700;");
        String timeText = TIME_FMT.format(Instant.ofEpochMilli(item.createdAtEpochMs()));
        Label time = new Label(timeText);
        time.getStyleClass().addAll("muted-text", "tabular-cell");
        header.getChildren().addAll(author, time);

        Label body = new Label(item.content());
        body.setWrapText(true);

        card.getChildren().addAll(header, body);

        LinkPreviewDto preview = previews.get(item.id());
        if (preview != null) {
            currentPreviewCard = new LinkPreviewCard(preview);
            card.getChildren().add(currentPreviewCard);
            setAccessibleHelp("Press Enter or O to open external link preview");
        } else {
            currentPreviewCard = null;
            setAccessibleHelp(null);
        }

        setAccessibleText(authorText + " at " + timeText + ": " + item.content()
                + (preview != null ? ". Link: " + preview.url() : ""));

        HBox row = new HBox(card);
        row.setAlignment(self ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        row.setStyle("-fx-padding: 4 6 4 6;");
        setGraphic(row);
        setText(null);
    }
}
