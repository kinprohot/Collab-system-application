package com.collab.client.ui.controller;

import com.collab.client.service.CollabClientEngine;
import com.collab.client.ui.util.FxThreadUtil;
import com.collab.client.ui.util.ThemeService;
import com.collab.client.ui.viewmodel.LoginViewModel;
import com.collab.common.dto.auth.AuthResponse;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Consumer;

/**
 * Coordinates the Login/Register JavaFX view while delegating validation and I/O to ViewModel &amp; engine.
 */
public final class LoginController {

    private static final PseudoClass INVALID_PSEUDO = PseudoClass.getPseudoClass("invalid");

    @FXML private Button themeToggleButton;
    @FXML private Label errorSummaryLabel;
    @FXML private Label usernameLabel;
    @FXML private TextField usernameField;
    @FXML private Label usernameErrorLabel;
    @FXML private VBox displayNameBox;
    @FXML private Label displayNameLabel;
    @FXML private TextField displayNameField;
    @FXML private Label displayNameErrorLabel;
    @FXML private Label passwordLabel;
    @FXML private PasswordField passwordField;
    @FXML private Label passwordErrorLabel;
    @FXML private CheckBox registerCheckBox;
    @FXML private Label serverHostLabel;
    @FXML private TextField serverHostField;
    @FXML private Label serverPortLabel;
    @FXML private TextField serverPortField;
    @FXML private Label rmiHostLabel;
    @FXML private TextField rmiHostField;
    @FXML private Label rmiPortLabel;
    @FXML private TextField rmiPortField;
    @FXML private Button submitButton;
    @FXML private ProgressIndicator loadingIndicator;
    @FXML private Label signingInLabel;

    private LoginViewModel vm;
    private CollabClientEngine engine;
    private ThemeService themeService;
    private Consumer<AuthResponse> onSuccess;

    public void init(
            LoginViewModel vm,
            CollabClientEngine engine,
            ThemeService themeService,
            Consumer<AuthResponse> onSuccess
    ) {
        this.vm = vm;
        this.engine = engine;
        this.themeService = themeService;
        this.onSuccess = onSuccess;

        wireBindings();
        wireAccessibility();
        updateThemeButtonIcon();
    }

    private void wireBindings() {
        usernameField.textProperty().bindBidirectional(vm.usernameProperty());
        displayNameField.textProperty().bindBidirectional(vm.displayNameProperty());
        passwordField.textProperty().bindBidirectional(vm.passwordProperty());
        registerCheckBox.selectedProperty().bindBidirectional(vm.registerModeProperty());
        serverHostField.textProperty().bindBidirectional(vm.serverHostProperty());
        serverPortField.textProperty().bindBidirectional(vm.serverPortProperty());
        rmiHostField.textProperty().bindBidirectional(vm.rmiHostProperty());
        rmiPortField.textProperty().bindBidirectional(vm.rmiPortProperty());

        displayNameBox.visibleProperty().bind(vm.registerModeProperty());
        displayNameBox.managedProperty().bind(vm.registerModeProperty());

        submitButton.textProperty().bind(Bindings.when(vm.registerModeProperty())
                .then("_Create Account")
                .otherwise("_Sign In"));
        submitButton.disableProperty().bind(vm.busyProperty());

        boolean reducedMotion = themeService.isReducedMotion();
        loadingIndicator.visibleProperty().bind(reducedMotion ? new javafx.beans.property.SimpleBooleanProperty(false) : vm.busyProperty());
        loadingIndicator.managedProperty().bind(loadingIndicator.visibleProperty());
        signingInLabel.visibleProperty().bind(reducedMotion ? vm.busyProperty() : new javafx.beans.property.SimpleBooleanProperty(false));
        signingInLabel.managedProperty().bind(signingInLabel.visibleProperty());

        bindFieldError(usernameField, usernameErrorLabel, vm.usernameErrorProperty());
        bindFieldError(displayNameField, displayNameErrorLabel, vm.displayNameErrorProperty());
        bindFieldError(passwordField, passwordErrorLabel, vm.passwordErrorProperty());

        errorSummaryLabel.textProperty().bind(Bindings.when(vm.errorSummaryProperty().isEmpty())
                .then("")
                .otherwise(Bindings.concat("Form error: ", vm.errorSummaryProperty())));
        errorSummaryLabel.visibleProperty().bind(vm.errorSummaryProperty().isNotEmpty());
        errorSummaryLabel.managedProperty().bind(vm.errorSummaryProperty().isNotEmpty());
        errorSummaryLabel.setGraphic(new FontIcon("mdi2a-alert-circle-outline"));

        applyNumericPortFormatter(serverPortField);
        applyNumericPortFormatter(rmiPortField);
    }

    private void wireAccessibility() {
        usernameLabel.setLabelFor(usernameField);
        displayNameLabel.setLabelFor(displayNameField);
        passwordLabel.setLabelFor(passwordField);
        serverHostLabel.setLabelFor(serverHostField);
        serverPortLabel.setLabelFor(serverPortField);
        rmiHostLabel.setLabelFor(rmiHostField);
        rmiPortLabel.setLabelFor(rmiPortField);

        submitButton.setGraphic(new FontIcon("mdi2l-login"));
        usernameField.setAccessibleText("Username");
        displayNameField.setAccessibleText("Display name");
        passwordField.setAccessibleText("Password");
    }

    @FXML
    private void handleToggleTheme() {
        boolean nextDark = !themeService.isDarkMode();
        themeService.applyTheme(themeToggleButton.getScene().getRoot(), nextDark);
        updateThemeButtonIcon();
    }

    private void updateThemeButtonIcon() {
        boolean dark = themeService.isDarkMode();
        themeToggleButton.setGraphic(new FontIcon(dark ? "mdi2w-white-balance-sunny" : "mdi2w-weather-night"));
        String label = dark ? "Switch to Light mode" : "Switch to Dark mode";
        themeToggleButton.setAccessibleText(label);
        themeToggleButton.setTooltip(new Tooltip(label));
    }

    @FXML
    private void handleSubmit() {
        if (!vm.validateInputs()) {
            errorSummaryLabel.requestFocus();
            return;
        }
        vm.busyProperty().set(true);
        vm.errorSummaryProperty().set("");

        int tcpPort = vm.parsePort(vm.serverPortProperty().get());
        int rmiPort = vm.parsePort(vm.rmiPortProperty().get());
        engine.connectAndAuthenticate(
                vm.serverHostProperty().get().trim(),
                tcpPort,
                vm.rmiHostProperty().get().trim(),
                rmiPort,
                vm.usernameProperty().get().trim(),
                vm.displayNameProperty().get().trim(),
                vm.passwordProperty().get(),
                vm.registerModeProperty().get()
        ).whenComplete((auth, err) -> FxThreadUtil.runOnFx(() -> {
            vm.busyProperty().set(false);
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                vm.errorSummaryProperty().set(cause.getMessage());
                errorSummaryLabel.requestFocus();
                return;
            }
            onSuccess.accept(auth);
        }));
    }

    private static void bindFieldError(TextField field, Label errorLabel, javafx.beans.property.StringProperty prop) {
        errorLabel.textProperty().bind(prop);
        errorLabel.visibleProperty().bind(prop.isNotEmpty());
        errorLabel.managedProperty().bind(prop.isNotEmpty());
        prop.addListener((obs, oldVal, newVal) -> {
            boolean invalid = newVal != null && !newVal.isBlank();
            field.pseudoClassStateChanged(INVALID_PSEUDO, invalid);
            field.setAccessibleHelp(invalid ? "Error: " + newVal : null);
        });
    }

    private static void applyNumericPortFormatter(TextField field) {
        field.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("\\d{0,5}") ? change : null));
    }
}
