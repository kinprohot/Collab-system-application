package com.collab.client.ui.component;

import com.collab.client.ui.util.ThemeService;
import com.collab.common.dto.chat.LinkPreviewDto;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.awt.Desktop;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

/**
 * Reusable JavaFX card displaying HTTP Link Preview metadata and optional safe thumbnail.
 */
public final class LinkPreviewCard extends HBox {

    private final LinkPreviewDto preview;

    public LinkPreviewCard(LinkPreviewDto preview) {
        this.preview = preview;
        getStyleClass().add("link-preview-card");
        setSpacing(12);
        setAlignment(Pos.CENTER_LEFT);

        if (preview.thumbnailBase64() != null && !preview.thumbnailBase64().isBlank()) {
            try {
                byte[] bytes = Base64.getDecoder().decode(preview.thumbnailBase64());
                Image img = new Image(new ByteArrayInputStream(bytes), 72, 72, true, true);
                if (!img.isError()) {
                    ImageView thumb = new ImageView(img);
                    thumb.setFitWidth(72);
                    thumb.setFitHeight(72);
                    thumb.setPreserveRatio(true);
                    StackPane thumbFrame = new StackPane(thumb);
                    thumbFrame.getStyleClass().add("media-frame");
                    getChildren().add(thumbFrame);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }

        VBox textBox = new VBox(4);
        textBox.setMinWidth(0);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        Label title = new Label(preview.title() == null || preview.title().isBlank()
                ? preview.url() : preview.title());
        title.setStyle("-fx-font-weight: 700;");
        title.setWrapText(true);

        Label desc = new Label(preview.description() == null ? "" : preview.description());
        desc.getStyleClass().add("muted-text");
        desc.setWrapText(true);
        desc.setVisible(preview.description() != null && !preview.description().isBlank());
        desc.setManaged(desc.isVisible());

        Label domain = new Label(preview.url());
        domain.getStyleClass().add("mono-text");
        domain.setWrapText(true);

        textBox.getChildren().addAll(title, desc, domain);

        Button openBtn = new Button("Open", new FontIcon("mdi2o-open-in-new"));
        openBtn.getStyleClass().add("btn-ghost");
        openBtn.setMinWidth(Button.USE_PREF_SIZE);
        openBtn.setAccessibleText("Open external link " + preview.url());
        openBtn.setTooltip(new Tooltip("Open in browser (with confirmation)"));
        openBtn.setOnAction(e -> openExternalUrl());

        getChildren().addAll(textBox, openBtn);
    }

    public void openExternalUrl() {
        URI parsed;
        try {
            parsed = URI.create(preview.url().trim());
        } catch (IllegalArgumentException ex) {
            showAlert(Alert.AlertType.WARNING, "Invalid URL", "Malformed external link");
            return;
        }
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            showAlert(Alert.AlertType.WARNING, "Blocked URL", "Only http:// and https:// URLs can be opened.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Open External Link");
        confirm.setHeaderText("Open link in system browser?");
        confirm.setContentText(parsed.toString());
        applyOwnerTheme(confirm);
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isPresent() && choice.get() == ButtonType.OK && Desktop.isDesktopSupported()) {
            try {
                Desktop.getDesktop().browse(parsed);
            } catch (Exception ex) {
                showAlert(Alert.AlertType.ERROR, "Browser Launch Failed", ex.getMessage());
            }
        }
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setContentText(content);
        applyOwnerTheme(alert);
        alert.showAndWait();
    }

    private void applyOwnerTheme(Alert alert) {
        boolean dark = false;
        if (getScene() != null && getScene().getWindow() != null) {
            alert.initOwner(getScene().getWindow());
            dark = getScene().getRoot() != null && getScene().getRoot().getStyleClass().contains("theme-dark");
        }
        ThemeService.stylePaneWithCurrentTheme(alert.getDialogPane(), dark);
    }
}
