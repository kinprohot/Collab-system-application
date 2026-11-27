package com.collab.client.ui.viewmodel;

import com.collab.common.dto.p2p.FileOfferEvent;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Observable UI state for a single P2P file transfer with pause/cancel/resume metadata.
 */
public final class FileTransferItem {

    private final FileOfferEvent offer;
    private final StringProperty fileName = new SimpleStringProperty();
    private final StringProperty status = new SimpleStringProperty("OFFERED");
    private final StringProperty detail = new SimpleStringProperty();
    private final DoubleProperty progress = new SimpleDoubleProperty(0.0);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    public FileTransferItem(FileOfferEvent offer) {
        this.offer = offer;
        this.fileName.set(offer.fileName());
        this.detail.set(formatBytes(offer.fileSize()) + " from " + offer.senderUsername());
    }

    public FileOfferEvent getOffer() {
        return offer;
    }

    public AtomicBoolean getCancelRequested() {
        return cancelRequested;
    }

    public void resetForResume() {
        cancelRequested.set(false);
        status.set("RESUMING");
    }

    public StringProperty fileNameProperty() {
        return fileName;
    }

    public StringProperty statusProperty() {
        return status;
    }

    public StringProperty detailProperty() {
        return detail;
    }

    public DoubleProperty progressProperty() {
        return progress;
    }

    public void updateProgress(long done, long total) {
        double ratio = total <= 0 ? 0.0 : Math.min(1.0, (double) done / total);
        progress.set(ratio);
        detail.set(formatBytes(done) + " / " + formatBytes(total));
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
