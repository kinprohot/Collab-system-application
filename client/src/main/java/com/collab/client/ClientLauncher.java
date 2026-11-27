package com.collab.client;

import javafx.application.Application;

/**
 * Non-Application launcher wrapper allowing modular JavaFX jars on the classpath under JDK 17-23.
 */
public final class ClientLauncher {

    private ClientLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(ClientApp.class, args);
    }
}
