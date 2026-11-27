package com.collab.client.ui.util;

import javafx.application.Platform;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Safely marshals updates onto the JavaFX Application Thread with coalescing for high-FPS streams.
 */
public final class FxThreadUtil {

    private FxThreadUtil() {
    }

    public static void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }

    /**
     * Coalescing latest-value dispatcher avoiding {@code Platform.runLater} queue flooding for screen/slide frames.
     */
    public static final class LatestFrameDispatcher<T> {
        private final AtomicReference<T> latest = new AtomicReference<>();
        private final AtomicBoolean scheduled = new AtomicBoolean(false);
        private final Consumer<T> fxConsumer;

        public LatestFrameDispatcher(Consumer<T> fxConsumer) {
            this.fxConsumer = fxConsumer;
        }

        public void submit(T value) {
            latest.set(value);
            if (scheduled.compareAndSet(false, true)) {
                runOnFx(() -> {
                    scheduled.set(false);
                    T current = latest.getAndSet(null);
                    if (current != null) {
                        fxConsumer.accept(current);
                    }
                });
            }
        }
    }
}
