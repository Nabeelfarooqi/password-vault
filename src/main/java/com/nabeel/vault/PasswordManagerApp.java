package com.nabeel.vault;

import java.io.IOException;
import java.util.Map;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.concurrent.Task;
import javafx.event.Event;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;
import javafx.util.Duration;

public class PasswordManagerApp extends Application {

    private static final Duration AUTO_LOCK_AFTER = Duration.minutes(5);
    private static final Duration CLEAR_CLIPBOARD_AFTER = Duration.seconds(30);

    private final AppConfig config = AppConfig.load();
    private final Pairing pairing = config.openPairing();
    private final UnlockThrottle throttle = new UnlockThrottle(System::currentTimeMillis);
    private final PauseTransition autoLock = new PauseTransition(AUTO_LOCK_AFTER);
    private Vault vault;
    private LocalApiServer apiServer;
    private String browserStatus = "";
    private Stage primaryStage;
    private Scene scene;

    private static final Map<String, String> LOGIN_URLS = Map.ofEntries(
            Map.entry("google", "https://accounts.google.com"),
            Map.entry("gmail", "https://accounts.google.com"),
            Map.entry("youtube", "https://accounts.google.com"),
            Map.entry("netflix", "https://www.netflix.com/login"),
            Map.entry("amazon", "https://www.amazon.com/gp/sign-in.html"),
            Map.entry("playstation", "https://my.account.sony.com"),
            Map.entry("sony", "https://my.account.sony.com"),
            Map.entry("steam", "https://store.steampowered.com/login"),
            Map.entry("github", "https://github.com/login"),
            Map.entry("discord", "https://discord.com/login"),
            Map.entry("reddit", "https://www.reddit.com/login"),
            Map.entry("twitter", "https://x.com/login"),
            Map.entry("x", "https://x.com/login"),
            Map.entry("instagram", "https://www.instagram.com/accounts/login/"),
            Map.entry("facebook", "https://www.facebook.com/login"),
            Map.entry("spotify", "https://accounts.spotify.com/login"),
            Map.entry("twitch", "https://www.twitch.tv/login"),
            Map.entry("epicgames", "https://www.epicgames.com/id/login"),
            Map.entry("epic", "https://www.epicgames.com/id/login"),
            Map.entry("riot", "https://authenticate.riotgames.com"),
            Map.entry("microsoft", "https://login.live.com"),
            Map.entry("outlook", "https://login.live.com"),
            Map.entry("apple", "https://account.apple.com"),
            Map.entry("paypal", "https://www.paypal.com/signin"),
            Map.entry("linkedin", "https://www.linkedin.com/login"),
            Map.entry("tiktok", "https://www.tiktok.com/login"),
            Map.entry("crunchyroll", "https://sso.crunchyroll.com/login"),
            Map.entry("roblox", "https://www.roblox.com/login")
    );

    private static String loginUrlFor(String site) {
        String host = SiteMatcher.normalize(site);
        String name = host.replaceFirst("\\.(com|tv|net|org)$", "");
        if (LOGIN_URLS.containsKey(name)) {
            return LOGIN_URLS.get(name);
        }
        return "https://" + (host.contains(".") ? host : "www." + host + ".com");
    }

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.setTitle("Password Vault");
        scene = new Scene(new StackPane(), 420, 480);
        scene.getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        stage.setScene(scene);

        autoLock.setOnFinished(e -> lock());
        scene.addEventFilter(InputEvent.ANY, (Event e) -> restartAutoLock());

        openVault();
        stage.show();
    }

    @Override
    public void stop() {
        if (apiServer != null) {
            apiServer.stop();
        }
        if (vault != null) {
            vault.lock();
        }
    }

    /** Connects to storage in the background, so a slow or missing connection never freezes the app. */
    private void openVault() {
        showMessageScreen("Opening your vault...", null);
        runInBackground(() -> {
            if (vault == null) {
                vault = config.openVault();
            }
            return vault.exists();
        }, exists -> {
            startApi();
            showLoginScreen(!exists);
        }, error -> showMessageScreen(error.getMessage(), this::openVault));
    }

    private void startApi() {
        if (apiServer != null) {
            return;
        }
        apiServer = new LocalApiServer(vault, pairing, () -> Platform.runLater(this::restartAutoLock));
        try {
            apiServer.start(LocalApiServer.DEFAULT_PORT);
        } catch (IOException e) {
            apiServer = null;
            browserStatus = "Browser autofill is off: another copy of this app may be open.";
        }
    }

    private void restartAutoLock() {
        if (vault != null && vault.isUnlocked()) {
            autoLock.playFromStart();
        }
    }

    private void lock() {
        autoLock.stop();
        vault.lock();
        showLoginScreen(false);
    }

    private void showMessageScreen(String message, Runnable retry) {
        Label title = new Label("Password Vault");
        title.getStyleClass().add("title-label");
        Label text = new Label(message);
        text.getStyleClass().add("subtitle-label");
        text.setWrapText(true);
        text.setMaxWidth(260);
        text.setTextAlignment(TextAlignment.CENTER);
        VBox card = new VBox(14, title, text);
        if (retry != null) {
            Button retryButton = new Button("Try again");
            retryButton.getStyleClass().add("primary-button");
            retryButton.setOnAction(e -> retry.run());
            card.getChildren().add(retryButton);
        }
        showCard(card);
    }

    private void showCard(VBox card) {
        card.getStyleClass().add("card");
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(330);
        StackPane root = new StackPane(card);
        root.getStyleClass().add("root");
        root.setPadding(new Insets(40));
        primaryStage.setWidth(420);
        primaryStage.setHeight(480);
        scene.setRoot(root);
        fadeIn(root);
    }

    private void showLoginScreen(boolean firstTime) {
        Label title = new Label("Password Vault");
        title.getStyleClass().add("title-label");

        Label subtitle = new Label(firstTime
                ? "Create a master password of at least " + Vault.MIN_MASTER_LENGTH
                        + " characters. It can't be recovered if you forget it."
                : "Enter your master password");
        subtitle.getStyleClass().add("subtitle-label");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(260);
        subtitle.setTextAlignment(TextAlignment.CENTER);

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Master password");
        passwordField.getStyleClass().add("password-field");

        PasswordField confirmField = new PasswordField();
        confirmField.setPromptText("Confirm master password");
        confirmField.getStyleClass().add("password-field");

        Label errorLabel = new Label();
        errorLabel.setWrapText(true);

        String actionText = firstTime ? "Create Vault" : "Unlock";
        Button actionButton = new Button(actionText);
        actionButton.getStyleClass().add("primary-button");
        actionButton.setMaxWidth(Double.MAX_VALUE);
        addHoverScale(actionButton);

        VBox card = new VBox(14, title, subtitle, passwordField);
        if (firstTime) {
            card.getChildren().add(confirmField);
        }
        card.getChildren().addAll(errorLabel, actionButton);

        actionButton.setOnAction(e -> {
            String password = passwordField.getText();
            if (firstTime && !password.equals(confirmField.getText())) {
                showError(errorLabel, "Passwords don't match.");
                shake(card);
                return;
            }
            long wait = throttle.secondsLeft();
            if (wait > 0) {
                showError(errorLabel, "Too many tries. Wait " + wait + " seconds.");
                shake(card);
                return;
            }
            actionButton.setDisable(true);
            actionButton.setText(firstTime ? "Creating..." : "Unlocking...");
            runInBackground(() -> {
                if (firstTime) {
                    vault.create(password);
                } else {
                    vault.unlock(password);
                }
                return true;
            }, done -> {
                throttle.succeeded();
                restartAutoLock();
                showVaultScreen();
            }, error -> {
                if (error instanceof WrongPasswordException) {
                    throttle.failed();
                    passwordField.clear();
                }
                actionButton.setDisable(false);
                actionButton.setText(actionText);
                showError(errorLabel, error.getMessage());
                shake(card);
                passwordField.requestFocus();
            });
        });
        passwordField.setOnAction(e -> actionButton.fire());
        confirmField.setOnAction(e -> actionButton.fire());

        showCard(card);
        passwordField.requestFocus();
    }

    private void showVaultScreen() {
        Label title = new Label("Password Vault");
        title.getStyleClass().add("title-label");
        title.setStyle("-fx-font-size: 20px;");

        Button lockButton = new Button("Lock Vault");
        lockButton.getStyleClass().add("secondary-button");
        addHoverScale(lockButton);
        lockButton.setOnAction(e -> lock());

        Button connectButton = new Button("Connect Browser");
        connectButton.getStyleClass().add("secondary-button");
        addHoverScale(connectButton);
        connectButton.setOnAction(e -> connectBrowser());

        Label storageLabel = new Label("Saved to: " + vault.storeLabel());
        storageLabel.getStyleClass().add("subtitle-label");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox header = new HBox(12, title, storageLabel, headerSpacer, connectButton, lockButton);
        header.setAlignment(Pos.CENTER_LEFT);

        TextField siteField = new TextField();
        siteField.setPromptText("Site (e.g. netflix.com)");
        siteField.getStyleClass().add("text-field");

        TextField userField = new TextField();
        userField.setPromptText("Username");
        userField.getStyleClass().add("text-field");

        TextField passwordInput = new TextField();
        passwordInput.setPromptText("Password");
        passwordInput.getStyleClass().add("text-field");
        Tooltip.install(passwordInput, new Tooltip("Type a password, or leave this empty and a strong one is created for you"));

        Button generateButton = new Button("Generate");
        generateButton.getStyleClass().add("icon-button");
        Tooltip.install(generateButton, new Tooltip("Generate a strong password"));
        addHoverScale(generateButton);
        generateButton.setOnAction(e -> passwordInput.setText(PasswordGenerator.generate(PasswordGenerator.DEFAULT_LENGTH)));

        Button saveButton = new Button("Save");
        saveButton.getStyleClass().add("primary-button");
        addHoverScale(saveButton);

        Label statusLabel = new Label();

        TextField searchField = new TextField();
        searchField.setPromptText("Search by site or username...");
        searchField.getStyleClass().add("text-field");

        ObservableList<PasswordRow> rows = FXCollections.observableArrayList();
        FilteredList<PasswordRow> filteredRows = new FilteredList<>(rows, p -> true);

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            String filter = newVal == null ? "" : newVal.toLowerCase();
            filteredRows.setPredicate(row ->
                    row.getSite().toLowerCase().contains(filter)
                    || row.getUsername().toLowerCase().contains(filter));
        });

        TableView<PasswordRow> table = new TableView<>(filteredRows);
        table.getStyleClass().add("table-view");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);

        Label emptyLabel = new Label("Your vault is empty. Add your first password above.");
        emptyLabel.getStyleClass().add("empty-label");
        table.setPlaceholder(emptyLabel);

        TableColumn<PasswordRow, String> siteCol = new TableColumn<>("Site");
        siteCol.setCellValueFactory(d -> d.getValue().siteProperty());

        TableColumn<PasswordRow, String> userCol = new TableColumn<>("Username");
        userCol.setCellValueFactory(d -> d.getValue().usernameProperty());

        TableColumn<PasswordRow, String> passCol = new TableColumn<>("Password");
        passCol.setCellValueFactory(d -> d.getValue().displayPasswordProperty());

        TableColumn<PasswordRow, Void> openCol = new TableColumn<>("");
        openCol.setCellFactory(col -> new TableCell<>() {
            private final Button openBtn = new Button("Open");
            {
                openBtn.getStyleClass().add("icon-button");
                addHoverScale(openBtn);
                openBtn.setOnAction(e -> {
                    PasswordRow row = getTableView().getItems().get(getIndex());
                    getHostServices().showDocument(loginUrlFor(row.getSite()));
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : openBtn);
            }
        });
        openCol.setMaxWidth(80);
        openCol.setMinWidth(80);

        TableColumn<PasswordRow, Void> actionCol = new TableColumn<>("");
        actionCol.setCellFactory(col -> new TableCell<>() {
            private final Button copyBtn = new Button("Copy");
            {
                copyBtn.getStyleClass().add("icon-button");
                addHoverScale(copyBtn);
                copyBtn.setOnAction(e -> {
                    PasswordRow row = getTableView().getItems().get(getIndex());
                    copySecret(row.getActualPassword());
                    copyBtn.setText("Copied!");
                    PauseTransition reset = new PauseTransition(Duration.seconds(1.2));
                    reset.setOnFinished(ev -> copyBtn.setText("Copy"));
                    reset.play();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : copyBtn);
            }
        });
        actionCol.setMaxWidth(90);
        actionCol.setMinWidth(90);

        table.getColumns().addAll(siteCol, userCol, passCol, openCol, actionCol);

        ToggleButton revealToggle = new ToggleButton("Show Passwords");
        revealToggle.getStyleClass().add("secondary-button");
        addHoverScale(revealToggle);
        revealToggle.setOnAction(e -> {
            boolean show = revealToggle.isSelected();
            revealToggle.setText(show ? "Hide Passwords" : "Show Passwords");
            for (PasswordRow row : rows) {
                row.setRevealed(show);
            }
        });

        Button refreshButton = new Button("Refresh");
        refreshButton.getStyleClass().add("secondary-button");
        addHoverScale(refreshButton);
        refreshButton.setOnAction(e -> {
            loadEntries(rows, revealToggle.isSelected());
            showSuccessToast(statusLabel, "Refreshed.");
        });

        Button deleteButton = new Button("Remove Selected");
        deleteButton.getStyleClass().add("secondary-button");
        addHoverScale(deleteButton);
        deleteButton.setOnAction(e -> {
            PasswordRow selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                showError(statusLabel, "Select a row to delete.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Delete the saved password for " + selected.getSite() + "?",
                    ButtonType.YES, ButtonType.NO);
            confirm.setHeaderText(null);
            confirm.setTitle("Confirm Delete");
            confirm.getDialogPane().getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
            confirm.showAndWait().ifPresent(response -> {
                if (response == ButtonType.YES) {
                    runInBackground(() -> {
                        vault.delete(selected.getId());
                        return true;
                    }, done -> {
                        rows.remove(selected);
                        showSuccessToast(statusLabel, "Deleted.");
                    }, error -> showError(statusLabel, "Failed to delete: " + error.getMessage()));
                }
            });
        });

        saveButton.setOnAction(e -> {
            String site = siteField.getText().trim();
            String user = userField.getText().trim();
            if (site.isEmpty() || user.isEmpty()) {
                showError(statusLabel, "Site and username cannot be empty.");
                return;
            }
            String typed = passwordInput.getText();
            String password = (typed == null || typed.isBlank())
                    ? PasswordGenerator.generate(PasswordGenerator.DEFAULT_LENGTH)
                    : typed;
            saveButton.setDisable(true);
            runInBackground(() -> vault.save(site, user, password), saved -> {
                saveButton.setDisable(false);
                loadEntries(rows, revealToggle.isSelected());
                siteField.clear();
                userField.clear();
                passwordInput.clear();
                showSuccessToast(statusLabel, "Saved!");
            }, error -> {
                saveButton.setDisable(false);
                showError(statusLabel, "Failed to save: " + error.getMessage());
            });
        });

        loadEntries(rows, false);
        if (!browserStatus.isEmpty()) {
            showError(statusLabel, browserStatus);
        }

        HBox passwordBox = new HBox(6, passwordInput, generateButton);
        passwordBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(passwordInput, Priority.ALWAYS);

        HBox inputRow = new HBox(10, siteField, userField, passwordBox, saveButton);
        inputRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(siteField, Priority.ALWAYS);
        HBox.setHgrow(userField, Priority.ALWAYS);
        HBox.setHgrow(passwordBox, Priority.ALWAYS);

        HBox actionRow = new HBox(10, revealToggle, refreshButton, deleteButton);

        VBox root = new VBox(14, header, inputRow, statusLabel, searchField, table, actionRow);
        root.getStyleClass().add("root");
        root.setPadding(new Insets(24));
        VBox.setVgrow(table, Priority.ALWAYS);

        primaryStage.setWidth(900);
        primaryStage.setHeight(600);
        scene.setRoot(root);
        fadeIn(root);
    }

    private void loadEntries(ObservableList<PasswordRow> rows, boolean revealed) {
        rows.setAll(vault.entries().stream().map(c -> new PasswordRow(c, revealed)).toList());
    }

    /** Shows a one-time code for the extension. Making a new one disconnects the previous browser. */
    private void connectBrowser() {
        String code = pairing.newCode();
        TextField codeField = new TextField(code);
        codeField.setEditable(false);
        codeField.getStyleClass().add("text-field");
        Label help = new Label("Open the Password Vault extension and paste this code. "
                + "It is shown only once. Any browser connected before is now disconnected.");
        help.setWrapText(true);
        Alert dialog = new Alert(Alert.AlertType.INFORMATION, "", ButtonType.CLOSE);
        dialog.setTitle("Connect Browser");
        dialog.setHeaderText(null);
        dialog.getDialogPane().setContent(new VBox(12, help, codeField));
        dialog.getDialogPane().getStylesheets().add(getClass().getResource("/style.css").toExternalForm());
        copySecret(code);
        dialog.showAndWait();
    }

    /** Copies a secret and removes it after 30 seconds, unless something else was copied since. */
    private void copySecret(String secret) {
        ClipboardContent content = new ClipboardContent();
        content.putString(secret);
        Clipboard clipboard = Clipboard.getSystemClipboard();
        clipboard.setContent(content);
        PauseTransition clear = new PauseTransition(CLEAR_CLIPBOARD_AFTER);
        clear.setOnFinished(e -> {
            if (secret.equals(clipboard.getString())) {
                clipboard.clear();
            }
        });
        clear.play();
    }

    private interface Work<T> {
        T run() throws Exception;
    }

    private static <T> void runInBackground(Work<T> work, java.util.function.Consumer<T> onSuccess,
            java.util.function.Consumer<Throwable> onError) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.run();
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> onError.accept(task.getException()));
        Thread thread = new Thread(task, "vault-work");
        thread.setDaemon(true);
        thread.start();
    }

    private void fadeIn(Node node) {
        node.setOpacity(0);
        FadeTransition ft = new FadeTransition(Duration.millis(280), node);
        ft.setFromValue(0);
        ft.setToValue(1);
        ft.play();
    }

    private void shake(Node node) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(60), node);
        tt.setFromX(0);
        tt.setByX(10);
        tt.setCycleCount(6);
        tt.setAutoReverse(true);
        tt.setOnFinished(e -> node.setTranslateX(0));
        tt.play();
    }

    private void addHoverScale(ButtonBase button) {
        ScaleTransition grow = new ScaleTransition(Duration.millis(120), button);
        grow.setToX(1.05);
        grow.setToY(1.05);
        ScaleTransition shrink = new ScaleTransition(Duration.millis(120), button);
        shrink.setToX(1.0);
        shrink.setToY(1.0);
        button.setOnMouseEntered(e -> { shrink.stop(); grow.playFromStart(); });
        button.setOnMouseExited(e -> { grow.stop(); shrink.playFromStart(); });
    }

    private void showError(Label label, String message) {
        label.getStyleClass().removeAll("toast-label");
        if (!label.getStyleClass().contains("error-label")) {
            label.getStyleClass().add("error-label");
        }
        label.setOpacity(1);
        label.setText(message);
    }

    private void showSuccessToast(Label label, String message) {
        label.getStyleClass().removeAll("error-label");
        if (!label.getStyleClass().contains("toast-label")) {
            label.getStyleClass().add("toast-label");
        }
        label.setText(message);
        label.setOpacity(1);
        PauseTransition pause = new PauseTransition(Duration.seconds(2));
        FadeTransition fade = new FadeTransition(Duration.millis(500), label);
        fade.setFromValue(1);
        fade.setToValue(0);
        new SequentialTransition(pause, fade).play();
    }

    public static class PasswordRow {
        private final String id;
        private final SimpleStringProperty site;
        private final SimpleStringProperty username;
        private final String actualPassword;
        private final SimpleStringProperty displayPassword;

        PasswordRow(Credential credential, boolean revealed) {
            this.id = credential.id();
            this.site = new SimpleStringProperty(credential.site());
            this.username = new SimpleStringProperty(credential.username());
            this.actualPassword = credential.password();
            this.displayPassword = new SimpleStringProperty(revealed ? actualPassword : mask());
        }

        /** Always the same width, so the screen doesn't give away a password's length. */
        private static String mask() {
            return "\u2022".repeat(12);
        }

        public void setRevealed(boolean revealed) {
            displayPassword.set(revealed ? actualPassword : mask());
        }

        public String getId() { return id; }
        public String getSite() { return site.get(); }
        public String getUsername() { return username.get(); }
        public String getActualPassword() { return actualPassword; }
        public SimpleStringProperty siteProperty() { return site; }
        public SimpleStringProperty usernameProperty() { return username; }
        public SimpleStringProperty displayPasswordProperty() { return displayPassword; }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
