package com.collab.client;

import com.collab.client.service.CollabClientEngine;
import com.collab.client.ui.controller.LoginController;
import com.collab.client.ui.controller.WorkspaceController;
import com.collab.client.ui.util.ThemeService;
import com.collab.client.ui.viewmodel.LoginViewModel;
import com.collab.client.ui.viewmodel.WorkspaceViewModel;
import com.collab.common.config.AppConfig;
import com.collab.common.config.AppConfigLoader;
import com.collab.common.dto.auth.AuthResponse;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;

/**
 * JavaFX Desktop Application bootstrap managing single-Stage scene navigation,
 * theme switching, and graceful network shutdown.
 */
public final class ClientApp extends Application {

    private AppConfig config;
    private ThemeService themeService;
    private CollabClientEngine engine;
    private Stage primaryStage;

    @Override
    public void start(Stage stage) throws IOException {
        this.primaryStage = stage;
        this.config = AppConfigLoader.loadDefault("client.properties");
        this.themeService = new ThemeService();
        this.engine = new CollabClientEngine(config);

        stage.setTitle("CollabSystem — Distributed Collaboration");
        showLoginScene();
        stage.show();
    }

    public void showLoginScene() throws IOException {
        primaryStage.setMinWidth(480);
        primaryStage.setMinHeight(580);

        LoginViewModel vm = new LoginViewModel();
        vm.serverHostProperty().set(config.getString("SERVER_HOST", "127.0.0.1"));
        vm.serverPortProperty().set(config.getString("SERVER_TCP_PORT", "9000"));
        vm.rmiHostProperty().set(config.getString("RMI_HOST", "127.0.0.1"));
        vm.rmiPortProperty().set(config.getString("RMI_REGISTRY_PORT", "1099"));

        URL fxml = requireResource("/fxml/login.fxml");
        FXMLLoader loader = new FXMLLoader(fxml);
        Parent root = loader.load();
        LoginController controller = loader.getController();
        controller.init(vm, engine, themeService, this::onAuthenticated);

        applyScene(root, 520, 660);
    }

    private void onAuthenticated(AuthResponse auth) {
        try {
            showWorkspaceScene(auth);
        } catch (IOException ex) {
            showFatalAlert("Failed to load workspace screen", ex.getMessage());
        }
    }

    public void showWorkspaceScene(AuthResponse auth) throws IOException {
        WorkspaceViewModel vm = new WorkspaceViewModel();
        vm.currentUserProperty().set(auth.user());
        vm.darkModeProperty().set(themeService.isDarkMode());
        vm.reducedMotionProperty().set(themeService.isReducedMotion());

        URL fxml = requireResource("/fxml/workspace.fxml");
        FXMLLoader loader = new FXMLLoader(fxml);
        Parent root = loader.load();
        WorkspaceController controller = loader.getController();
        controller.init(primaryStage, vm, engine, themeService, () -> {
            try {
                engine = new CollabClientEngine(config);
                showLoginScene();
            } catch (IOException ex) {
                showFatalAlert("Failed to return to login screen", ex.getMessage());
            }
        });

        primaryStage.setMinWidth(980);
        primaryStage.setMinHeight(680);
        Scene scene = applyScene(root, 1240, 780);
        controller.registerAccelerators(scene);
    }

    private Scene applyScene(Parent root, double width, double height) {
        themeService.applyTheme(root, themeService.isDarkMode());
        String cssUrl = requireResource("/css/app.css").toExternalForm();
        Scene scene = primaryStage.getScene();
        if (scene == null) {
            scene = new Scene(root, width, height);
            scene.getStylesheets().add(cssUrl);
            primaryStage.setScene(scene);
        } else {
            scene.getAccelerators().clear();
            scene.setRoot(root);
            if (!scene.getStylesheets().contains(cssUrl)) {
                scene.getStylesheets().add(cssUrl);
            }
            if (width >= 1000 && primaryStage.getWidth() < 1000) {
                primaryStage.setWidth(width);
                primaryStage.setHeight(height);
                primaryStage.centerOnScreen();
            }
        }
        return scene;
    }

    private static URL requireResource(String path) {
        URL url = ClientApp.class.getResource(path);
        if (url == null) {
            throw new IllegalStateException("Missing JavaFX resource: " + path);
        }
        return url;
    }

    private void showFatalAlert(String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(primaryStage);
        alert.setTitle("Application Error");
        alert.setHeaderText(header);
        alert.setContentText(message);
        themeService.styleDialog(alert);
        alert.showAndWait();
    }

    @Override
    public void stop() {
        if (engine != null) {
            engine.close();
        }
    }
}
