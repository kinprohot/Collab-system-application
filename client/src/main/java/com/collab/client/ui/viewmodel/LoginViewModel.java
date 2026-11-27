package com.collab.client.ui.viewmodel;

import com.collab.common.validation.InputValidator;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Headless-testable MVVM state and inline validation logic for the Login/Register screen.
 */
public final class LoginViewModel {

    private final StringProperty serverHost = new SimpleStringProperty("127.0.0.1");
    private final StringProperty serverPort = new SimpleStringProperty("9000");
    private final StringProperty rmiHost = new SimpleStringProperty("127.0.0.1");
    private final StringProperty rmiPort = new SimpleStringProperty("1099");
    private final StringProperty username = new SimpleStringProperty("");
    private final StringProperty displayName = new SimpleStringProperty("");
    private final StringProperty password = new SimpleStringProperty("");
    private final BooleanProperty registerMode = new SimpleBooleanProperty(false);
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final StringProperty errorSummary = new SimpleStringProperty("");
    private final StringProperty usernameError = new SimpleStringProperty("");
    private final StringProperty passwordError = new SimpleStringProperty("");
    private final StringProperty displayNameError = new SimpleStringProperty("");

    public boolean validateInputs() {
        errorSummary.set("");
        usernameError.set("");
        passwordError.set("");
        displayNameError.set("");

        boolean valid = true;
        try {
            InputValidator.validateUsername(username.get());
        } catch (RuntimeException ex) {
            usernameError.set(ex.getMessage());
            valid = false;
        }
        try {
            InputValidator.validatePassword(password.get());
        } catch (RuntimeException ex) {
            passwordError.set(ex.getMessage());
            valid = false;
        }
        if (registerMode.get()) {
            try {
                InputValidator.validateDisplayName(displayName.get());
            } catch (RuntimeException ex) {
                displayNameError.set(ex.getMessage());
                valid = false;
            }
        }
        if (parsePort(serverPort.get()) <= 0 || parsePort(rmiPort.get()) <= 0) {
            errorSummary.set("Server and RMI ports must be between 1 and 65535");
            valid = false;
        } else if (!valid) {
            errorSummary.set("Please correct the highlighted fields below.");
        }
        return valid;
    }

    public int parsePort(String raw) {
        try {
            int port = Integer.parseInt(raw == null ? "" : raw.trim());
            return (port > 0 && port <= 65535) ? port : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    public StringProperty serverHostProperty() { return serverHost; }
    public StringProperty serverPortProperty() { return serverPort; }
    public StringProperty rmiHostProperty() { return rmiHost; }
    public StringProperty rmiPortProperty() { return rmiPort; }
    public StringProperty usernameProperty() { return username; }
    public StringProperty displayNameProperty() { return displayName; }
    public StringProperty passwordProperty() { return password; }
    public BooleanProperty registerModeProperty() { return registerMode; }
    public BooleanProperty busyProperty() { return busy; }
    public StringProperty errorSummaryProperty() { return errorSummary; }
    public StringProperty usernameErrorProperty() { return usernameError; }
    public StringProperty passwordErrorProperty() { return passwordError; }
    public StringProperty displayNameErrorProperty() { return displayNameError; }
}
