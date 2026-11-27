package com.collab.client.ui.util;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;

import java.net.URL;
import java.util.prefs.Preferences;

/**
 * Centralized theme and accessibility preference manager backed by {@link Preferences}.
 */
public final class ThemeService {

    private static final String PREF_DARK = "dark_mode";
    private static final String PREF_REDUCED_MOTION = "reduced_motion";
    private final Preferences prefs = Preferences.userNodeForPackage(ThemeService.class);

    public boolean isDarkMode() {
        return prefs.getBoolean(PREF_DARK, false);
    }

    public boolean isReducedMotion() {
        return prefs.getBoolean(PREF_REDUCED_MOTION, false);
    }

    public void setReducedMotion(boolean enabled) {
        prefs.putBoolean(PREF_REDUCED_MOTION, enabled);
    }

    public void applyTheme(Parent root, boolean darkMode) {
        prefs.putBoolean(PREF_DARK, darkMode);
        Application.setUserAgentStylesheet(
                darkMode ? new PrimerDark().getUserAgentStylesheet()
                        : new PrimerLight().getUserAgentStylesheet());
        if (root != null) {
            if (darkMode) {
                if (!root.getStyleClass().contains("theme-dark")) {
                    root.getStyleClass().add("theme-dark");
                }
            } else {
                root.getStyleClass().remove("theme-dark");
            }
        }
    }

    public void styleDialog(Dialog<?> dialog) {
        if (dialog == null) {
            return;
        }
        stylePaneWithCurrentTheme(dialog.getDialogPane(), isDarkMode());
    }

    public static void stylePaneWithCurrentTheme(DialogPane pane, boolean darkMode) {
        if (pane == null) {
            return;
        }
        URL css = ThemeService.class.getResource("/css/app.css");
        if (css != null) {
            String cssUrl = css.toExternalForm();
            if (!pane.getStylesheets().contains(cssUrl)) {
                pane.getStylesheets().add(cssUrl);
            }
        }
        if (darkMode) {
            if (!pane.getStyleClass().contains("theme-dark")) {
                pane.getStyleClass().add("theme-dark");
            }
        } else {
            pane.getStyleClass().remove("theme-dark");
        }
    }
}
