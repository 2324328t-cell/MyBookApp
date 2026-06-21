package app;

import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;

public class Main extends Application {

    // 本1冊のデータ
    public static class Book {
        public final String title;
        public final String imagePath; // ローカルファイルパス

        public Book(String title, String imagePath) {
            this.title = title;
            this.imagePath = imagePath;
        }
    }

    private final ObservableList<Book> books = FXCollections.observableArrayList();

    @Override
    public void start(Stage stage) {
        ListView<Book> listView = new ListView<>(books);
        listView.setCellFactory(lv -> new ListCell<>() {
            private final ImageView iv = new ImageView();
            private final Label titleLabel = new Label();
            private final HBox root = new HBox(12, iv, titleLabel);

            {
                iv.setFitWidth(60);
                iv.setFitHeight(90);
                iv.setPreserveRatio(true);
                root.setPadding(new Insets(8));
            }

            @Override
            protected void updateItem(Book item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    // file: URI で読み込み
                    Image img = new Image(new File(item.imagePath).toURI().toString(), true);
                    iv.setImage(img);
                    titleLabel.setText(item.title);
                    setGraphic(root);
                }
            }
        });

        TextField titleField = new TextField();
        titleField.setPromptText("タイトル");

        Button chooseImageBtn = new Button("表紙を選ぶ");
        Label chosenPathLabel = new Label("未選択");
        chosenPathLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(chosenPathLabel, Priority.ALWAYS);

        final File[] chosenFile = {null};

        chooseImageBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("表紙画像を選択");
            fc.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("画像ファイル", "*.png", "*.jpg", "*.jpeg", "*.webp")
            );
            File file = fc.showOpenDialog(stage);
            if (file != null) {
                chosenFile[0] = file;
                chosenPathLabel.setText(file.getAbsolutePath());
            }
        });

        Button addBtn = new Button("追加");
        addBtn.setOnAction(e -> {
            String title = titleField.getText() == null ? "" : titleField.getText().trim();
            if (title.isEmpty()) {
                alert("タイトルを入力してください");
                return;
            }
            if (chosenFile[0] == null) {
                alert("表紙画像を選んでください");
                return;
            }
            books.add(new Book(title, chosenFile[0].getAbsolutePath()));
            // 入力リセット
            titleField.clear();
            chosenFile[0] = null;
            chosenPathLabel.setText("未選択");
        });

        HBox top = new HBox(10, new Label("タイトル:"), titleField, chooseImageBtn, chosenPathLabel, addBtn);
        top.setPadding(new Insets(10));
        top.setFillHeight(true);

        BorderPane root = new BorderPane();
        root.setTop(top);
        root.setCenter(listView);

        Scene scene = new Scene(root, 900, 600);
        stage.setTitle("読書記録（表紙＋タイトル）");
        stage.setScene(scene);
        stage.show();
    }

    private void alert(String msg) {
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.setHeaderText(null);
        a.setContentText(msg);
        a.showAndWait();
    }

    public static void main(String[] args) {
        launch();
    }
}