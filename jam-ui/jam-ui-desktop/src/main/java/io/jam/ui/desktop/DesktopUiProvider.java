package io.jam.ui.desktop;

import io.jam.ui.UiAudit;
import io.jam.ui.UiCapability;
import io.jam.ui.UiChatResult;
import io.jam.ui.UiComponentInfo;
import io.jam.ui.UiContext;
import io.jam.ui.UiFeature;
import io.jam.ui.UiOptions;
import io.jam.ui.UiProvider;
import io.jam.ui.InteractionHandler;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

/**
 * JavaFX desktop management console. Shows loaded components, capabilities, a chat panel and audit
 * records, all driven by the current runtime state.
 */
public class DesktopUiProvider implements UiProvider {

    private static final Logger LOG = LoggerFactory.getLogger(DesktopUiProvider.class);

    private volatile Stage stage;

    @Override
    public String name() {
        return "desktop";
    }

    @Override
    public void start(UiContext context, UiOptions options) {
        if (GraphicsEnvironment.isHeadless()) {
            LOG.warn("Desktop UI skipped: headless environment detected");
            return;
        }
        try {
            Platform.startup(() -> show(context));
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(() -> show(context));
        }
        Platform.setImplicitExit(false);
    }

    @Override
    public void stop() {
        Platform.runLater(() -> {
            if (stage != null) {
                stage.close();
                stage = null;
            }
        });
    }

    private void show(UiContext context) {
        if (stage != null) {
            stage.toFront();
            return;
        }
        stage = new Stage();
        stage.setTitle("Jam Agent Console");

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                new Tab("Components", componentsPane(context)),
                new Tab("Chat", chatPane(context)),
                new Tab("Capabilities", capabilitiesPane(context)),
                new Tab("Audit", auditPane(context)));

        Label header = new Label(context.applicationName() + "  |  components: "
                + context.components().size() + "  |  capabilities: " + context.capabilities().size());
        header.setPadding(new Insets(10, 14, 10, 14));

        BorderPane root = new BorderPane(tabs);
        root.setTop(header);
        stage.setScene(new Scene(root, 1000, 700));
        stage.show();
    }

    private TableView<UiComponentInfo> componentsPane(UiContext context) {
        TableView<UiComponentInfo> table = new TableView<>();
        TableColumn<UiComponentInfo, String> id = new TableColumn<>("ID");
        id.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().id()));
        id.setPrefWidth(150);
        TableColumn<UiComponentInfo, String> layer = new TableColumn<>("Layer");
        layer.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().layer()));
        layer.setPrefWidth(110);
        TableColumn<UiComponentInfo, String> type = new TableColumn<>("Type");
        type.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().type()));
        type.setPrefWidth(160);
        TableColumn<UiComponentInfo, String> required = new TableColumn<>("Required");
        required.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().required() ? "yes" : "no"));
        required.setPrefWidth(80);
        TableColumn<UiComponentInfo, String> features = new TableColumn<>("Features");
        features.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                String.join(", ", data.getValue().features())));
        features.setPrefWidth(320);
        table.getColumns().addAll(id, layer, type, required, features);
        table.setItems(FXCollections.observableArrayList(context.components()));
        return table;
    }

    private VBox chatPane(UiContext context) {
        TextArea transcript = new TextArea();
        transcript.setEditable(false);
        transcript.setWrapText(true);
        VBox.setVgrow(transcript, Priority.ALWAYS);

        List<ToggleButton> featureToggles = new ArrayList<>();
        HBox featureRow = new HBox(8);
        for (UiFeature feature : context.features()) {
            ToggleButton toggle = new ToggleButton(iconSymbol(feature.icon()) + " " + feature.label());
            toggle.setSelected(feature.defaultActive());
            toggle.setUserData(feature.id());
            if (feature.tooltip() != null && !feature.tooltip().isBlank()) {
                toggle.setTooltip(new Tooltip(feature.tooltip()));
            }
            featureToggles.add(toggle);
            featureRow.getChildren().add(toggle);
        }
        featureRow.setVisible(!featureToggles.isEmpty());
        featureRow.setManaged(!featureToggles.isEmpty());

        TextField input = new TextField();
        input.setPromptText("输入消息，例如：帮我算 12*8");
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button("Send");
        send.setOnAction(event -> {
            String text = input.getText().trim();
            if (text.isEmpty()) {
                return;
            }
            input.clear();
            List<String> activeFeatures = featureToggles.stream()
                    .filter(ToggleButton::isSelected)
                    .map(toggle -> String.valueOf(toggle.getUserData()))
                    .toList();
            transcript.appendText("You: " + text + "\n");
            InteractionHandler handler = new JavaFxInteractionHandler(stage);
            new Thread(() -> {
                try {
                    UiChatResult result = context.chat("default", text, activeFeatures, "", handler);
                    Platform.runLater(() -> transcript.appendText(
                            "Jam: " + result.content() + "  (steps=" + result.steps()
                                    + ", finish=" + result.finishReason() + ")\n"));
                } catch (RuntimeException e) {
                    Platform.runLater(() -> transcript.appendText("Error: " + e.getMessage() + "\n"));
                }
            }, "jam-desktop-chat").start();
        });

        HBox row = new HBox(8, input, send);
        row.setPadding(new Insets(8));
        VBox box = new VBox(transcript, featureRow, row);
        box.setPadding(new Insets(8));
        return box;
    }

    private String iconSymbol(String icon) {
        return switch (icon == null ? "" : icon) {
            case "globe" -> "\uD83C\uDF10";
            case "file" -> "\uD83D\uDCC4";
            case "image" -> "\uD83D\uDDBC";
            case "desktop" -> "\uD83D\uDDA5";
            default -> "\uD83D\uDD27";
        };
    }

    private ScrollPane capabilitiesPane(UiContext context) {
        VBox box = new VBox(10);
        box.setPadding(new Insets(10));
        List<UiCapability> capabilities = context.capabilities();
        if (capabilities.isEmpty()) {
            box.getChildren().add(new Label("No private capabilities loaded."));
        }
        for (UiCapability capability : capabilities) {
            Label permissions = new Label("permissions: " + String.join(", ", capability.permissions()));
            permissions.setWrapText(true);
            HBox actions = new HBox(8);
            Label result = new Label();
            result.setWrapText(true);
            for (String action : capability.actions()) {
                Button button = new Button(action);
                button.setOnAction(event -> new Thread(() -> {
                    try {
                        Object value = context.invokeAction(capability.id(), action, Map.of());
                        Platform.runLater(() -> result.setText("result: " + value));
                    } catch (RuntimeException e) {
                        Platform.runLater(() -> result.setText("error: " + e.getMessage()));
                    }
                }, "jam-desktop-action").start());
                actions.getChildren().add(button);
            }
            VBox content = new VBox(8, permissions, actions, result);
            content.setPadding(new Insets(8));
            box.getChildren().add(new TitledPane(capability.name() + " (" + capability.id() + ")",
                    content));
        }
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private VBox auditPane(UiContext context) {
        TableView<UiAudit> table = new TableView<>();
        TableColumn<UiAudit, String> decision = new TableColumn<>("Decision");
        decision.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().decision()));
        decision.setPrefWidth(80);
        TableColumn<UiAudit, String> capability = new TableColumn<>("Capability");
        capability.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().capabilityId()));
        capability.setPrefWidth(130);
        TableColumn<UiAudit, String> action = new TableColumn<>("Action");
        action.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().action()));
        action.setPrefWidth(130);
        TableColumn<UiAudit, String> permission = new TableColumn<>("Permission");
        permission.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().permission()));
        permission.setPrefWidth(160);
        TableColumn<UiAudit, String> target = new TableColumn<>("Target");
        target.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().target()));
        target.setPrefWidth(260);
        table.getColumns().addAll(decision, capability, action, permission, target);
        VBox.setVgrow(table, Priority.ALWAYS);

        Button refresh = new Button("Refresh");
        refresh.setOnAction(event -> table.setItems(
                FXCollections.observableArrayList(context.recentAudit(100))));
        table.setItems(FXCollections.observableArrayList(context.recentAudit(100)));

        VBox box = new VBox(8, refresh, table);
        box.setPadding(new Insets(10));
        return box;
    }

    /**
     * InteractionHandler implementation that shows JavaFX dialogs on the JavaFX Application Thread.
     * Since the agent runs on a background thread, each method uses CountDownLatch to block until
     * the user responds.
     */
    private static final class JavaFxInteractionHandler implements InteractionHandler {

        private final Stage owner;

        JavaFxInteractionHandler(Stage owner) {
            this.owner = owner;
        }

        @Override
        public boolean confirm(String title, String message) {
            CountDownLatch latch = new CountDownLatch(1);
            boolean[] result = {false};
            Platform.runLater(() -> {
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.setTitle(title);
                alert.setHeaderText(null);
                alert.setContentText(message);
                alert.initOwner(owner);
                Optional<ButtonType> choice = alert.showAndWait();
                result[0] = choice.isPresent() && choice.get() == ButtonType.OK;
                latch.countDown();
            });
            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            return result[0];
        }

        @Override
        public String choose(String title, String message, List<String> options) {
            CountDownLatch latch = new CountDownLatch(1);
            String[] result = {null};
            Platform.runLater(() -> {
                ChoiceDialog<String> dialog = new ChoiceDialog<>(options.isEmpty() ? null : options.get(0),
                        options);
                dialog.setTitle(title);
                dialog.setHeaderText(null);
                dialog.setContentText(message);
                dialog.initOwner(owner);
                Optional<String> choice = dialog.showAndWait();
                result[0] = choice.orElse(null);
                latch.countDown();
            });
            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return result[0];
        }

        @Override
        public String ask(String title, String message) {
            CountDownLatch latch = new CountDownLatch(1);
            String[] result = {null};
            Platform.runLater(() -> {
                TextInputDialog dialog = new TextInputDialog();
                dialog.setTitle(title);
                dialog.setHeaderText(null);
                dialog.setContentText(message);
                dialog.initOwner(owner);
                Optional<String> input = dialog.showAndWait();
                result[0] = input.orElse(null);
                latch.countDown();
            });
            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return result[0];
        }
    }
}
