package com.collab.client.ui.component;

import com.collab.client.ui.viewmodel.FileTransferItem;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Consumer;

/**
 * Reusable ListCell rendering P2P file transfer status, SHA-256 digest, progress bar,
 * and Download/Resume/Cancel actions without leaking property bindings across cell reuse.
 */
public final class FileTransferCell extends ListCell<FileTransferItem> {

    private final Consumer<FileTransferItem> onDownloadOrResume;
    private final Consumer<FileTransferItem> onCancel;

    private final VBox box = new VBox(6);
    private final Label nameLabel = new Label();
    private final Tooltip nameTooltip = new Tooltip();
    private final Label statusLabel = new Label();
    private final Label detailLabel = new Label();
    private final Label hashLabel = new Label();
    private final ProgressBar progressBar = new ProgressBar();
    private final Button downloadBtn = new Button("Resume", new FontIcon("mdi2d-download"));
    private final Button cancelBtn = new Button("Cancel", new FontIcon("mdi2c-close-circle-outline"));

    private FileTransferItem boundItem;

    public FileTransferCell(
            Consumer<FileTransferItem> onDownloadOrResume,
            Consumer<FileTransferItem> onCancel
    ) {
        this.onDownloadOrResume = onDownloadOrResume;
        this.onCancel = onCancel;

        box.getStyleClass().add("surface-card");
        box.setMinWidth(0);

        HBox top = new HBox(8);
        top.setAlignment(Pos.CENTER_LEFT);
        nameLabel.setStyle("-fx-font-weight: 700;");
        nameLabel.setWrapText(true);
        nameLabel.setMinWidth(0);
        nameLabel.setTooltip(nameTooltip);
        HBox.setHgrow(nameLabel, Priority.ALWAYS);

        statusLabel.getStyleClass().add("status-badge");
        statusLabel.setMinWidth(Label.USE_PREF_SIZE);
        top.getChildren().addAll(nameLabel, statusLabel);

        detailLabel.getStyleClass().addAll("muted-text", "tabular-cell");
        detailLabel.setWrapText(true);
        hashLabel.getStyleClass().add("mono-text");
        hashLabel.setWrapText(true);

        progressBar.setMaxWidth(Double.MAX_VALUE);

        FlowPane actions = new FlowPane(8, 6);
        downloadBtn.getStyleClass().add("btn-primary-action");
        downloadBtn.setTooltip(new Tooltip("Download directly P2P or resume from .part"));
        downloadBtn.setOnAction(e -> {
            if (boundItem != null) {
                this.onDownloadOrResume.accept(boundItem);
            }
        });

        cancelBtn.getStyleClass().add("btn-ghost");
        cancelBtn.setTooltip(new Tooltip("Cancel transfer and preserve partial .part file"));
        cancelBtn.setOnAction(e -> {
            if (boundItem != null) {
                this.onCancel.accept(boundItem);
            }
        });

        actions.getChildren().addAll(downloadBtn, cancelBtn);
        box.getChildren().addAll(top, detailLabel, hashLabel, progressBar, actions);
    }

    @Override
    protected void updateItem(FileTransferItem item, boolean empty) {
        super.updateItem(item, empty);
        unbindPrevious();

        if (empty || item == null) {
            setText(null);
            setGraphic(null);
            setAccessibleText(null);
            return;
        }

        boundItem = item;
        nameLabel.textProperty().bind(item.fileNameProperty());
        nameTooltip.setText(item.getOffer().fileName());
        statusLabel.textProperty().bind(item.statusProperty());
        detailLabel.textProperty().bind(item.detailProperty());
        progressBar.progressProperty().bind(item.progressProperty());

        String sha = item.getOffer().sha256();
        hashLabel.setText("SHA-256: " + (sha.length() > 16 ? sha.substring(0, 16) + "..." : sha));

        downloadBtn.setAccessibleText("Download or resume " + item.getOffer().fileName());
        cancelBtn.setAccessibleText("Cancel transfer " + item.getOffer().fileName());

        downloadBtn.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            String st = item.statusProperty().get();
            return "VERIFIED".equals(st) || "DOWNLOADING".equals(st);
        }, item.statusProperty()));

        cancelBtn.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            String st = item.statusProperty().get();
            return "VERIFIED".equals(st) || "CANCELLED".equals(st);
        }, item.statusProperty()));

        accessibleTextProperty().bind(Bindings.concat(
                item.fileNameProperty(), ", status ", item.statusProperty(), ", ", item.detailProperty()));

        setGraphic(box);
        setText(null);
    }

    private void unbindPrevious() {
        boundItem = null;
        nameLabel.textProperty().unbind();
        statusLabel.textProperty().unbind();
        detailLabel.textProperty().unbind();
        progressBar.progressProperty().unbind();
        downloadBtn.disableProperty().unbind();
        cancelBtn.disableProperty().unbind();
        accessibleTextProperty().unbind();
    }
}
