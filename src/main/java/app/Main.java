package app;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

public class Main extends Application {

    // ===== 保存先（Mac: ~/.mybookapp/）=====
    private static final Path APP_DIR     = Paths.get(System.getProperty("user.home"), ".mybookapp");
    private static final Path COVERS_DIR  = APP_DIR.resolve("covers");
    private static final Path BOOKS_JSON  = APP_DIR.resolve("books.json");

    private static final double COVER_W = 110;
    private static final double COVER_H = 160;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // ===== 本データ =====
    public static class Book {
        private String id;        // UUID
        private String title;
        private String authors;   // "A, B" など
        private String coverPath; // ~/.mybookapp/covers/xxxx.jpg
        private String source;    // "google" or "local"
        private String volumeId;  // Google volume id（任意）
        private String status;    // "未読" or "読了"

        public Book() {} // Gson用

        public Book(String id, String title, String authors, String coverPath, String source, String volumeId, String status) {
            this.id = id;
            this.title = title;
            this.authors = authors;
            this.coverPath = coverPath;
            this.source = source;
            this.volumeId = volumeId;
            this.status = status;
        }

        public String getId() { return id; }
        public String getTitle() { return title; }
        public String getAuthors() { return authors; }
        public String getCoverPath() { return coverPath; }
        public String getSource() { return source; }
        public String getVolumeId() { return volumeId; }
        public String getStatus() { return status; }

        public void setId(String id) { this.id = id; }
        public void setTitle(String title) { this.title = title; }
        public void setAuthors(String authors) { this.authors = authors; }
        public void setStatus(String status) { this.status = status; }
    }

    // Google検索結果（必要最低限）
    public static class GoogleBookHit {
        public String volumeId;
        public String title;
        public List<String> authors;
        public String thumbnailUrl;

        public String authorsText() {
            return (authors == null || authors.isEmpty()) ? "" : String.join(", ", authors);
        }

        @Override
        public String toString() {
            String a = authorsText();
            return a.isBlank() ? title : (title + " / " + a);
        }
    }

    // Google JSON構造（必要な分だけ）
    private static class GoogleVolumesResponse { List<GoogleVolumeItem> items; }
    private static class GoogleVolumeItem { String id; GoogleVolumeInfo volumeInfo; }
    private static class GoogleVolumeInfo { String title; List<String> authors; GoogleImageLinks imageLinks; }
    private static class GoogleImageLinks { String thumbnail; String smallThumbnail; }

    // ===== データ =====
    private final ObservableList<Book> books = FXCollections.observableArrayList();
    private final ObservableList<Book> filtered = FXCollections.observableArrayList();

    // ===== UI =====
    private TilePane grid;
    private TextField searchField;
    private Label countLabel;

    @Override
    public void start(Stage stage) {
        ensureAppDirs();
        loadBooksWithMigration();

        filtered.setAll(books);

        Label titleLabel = new Label("📚 My Bookshelf");
        titleLabel.setStyle("""
            -fx-font-size: 22px;
            -fx-font-weight: bold;
            -fx-text-fill: #1f2937;
            """);

        Label subLabel = new Label("お気に入りの本を管理");
        subLabel.setStyle("""
            -fx-font-size: 11px;
            -fx-text-fill: #6b7280;
            """);

        VBox titleBox = new VBox(2, titleLabel, subLabel);

        searchField = new TextField();
        searchField.setPromptText("タイトル・状態で検索");
        searchField.setStyle("""
            -fx-background-color: white;
            -fx-background-radius: 20;
            -fx-border-radius: 20;
            -fx-border-color: #d1d5db;
            -fx-padding: 10 14 10 14;
            -fx-font-size: 13px;
            """);
        searchField.textProperty().addListener((obs, o, n) -> applyFilter(n));

        Button addBtn = new Button("＋ 本を追加");
        addBtn.setStyle("""
            -fx-background-color: linear-gradient(to right, #4f46e5, #7c3aed);
            -fx-text-fill: white;
            -fx-font-weight: bold;
            -fx-background-radius: 20;
            -fx-padding: 10 18 10 18;
            -fx-cursor: hand;
            """);
        addBtn.setOnAction(e -> openAddDialog(stage));

        addBtn.setOnMouseEntered(e -> addBtn.setStyle("""
            -fx-background-color: linear-gradient(to right, #4338ca, #6d28d9);
            -fx-text-fill: white;
            -fx-font-weight: bold;
            -fx-background-radius: 20;
            -fx-padding: 10 18 10 18;
            -fx-cursor: hand;
            """));

        addBtn.setOnMouseExited(e -> addBtn.setStyle("""
            -fx-background-color: linear-gradient(to right, #4f46e5, #7c3aed);
            -fx-text-fill: white;
            -fx-font-weight: bold;
            -fx-background-radius: 20;
            -fx-padding: 10 18 10 18;
            -fx-cursor: hand;
            """));

        countLabel = new Label();
        countLabel.setStyle("""
            -fx-background-color: #eef2ff;
            -fx-text-fill: #4338ca;
            -fx-font-weight: bold;
            -fx-background-radius: 16;
            -fx-padding: 8 14 8 14;
            """);
        updateCountLabel();

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox.setHgrow(searchField, Priority.ALWAYS);

        HBox top = new HBox(14, titleBox, spacer, searchField, addBtn, countLabel);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(18));
        top.setStyle("""
            -fx-background-color: rgba(255,255,255,0.92);
            -fx-background-radius: 0 0 22 22;
            -fx-border-color: #e5e7eb;
            -fx-border-width: 0 0 1 0;
            """);

        grid = new TilePane();
        grid.setPadding(new Insets(22));
        grid.setHgap(18);
        grid.setVgap(18);
        grid.setPrefTileWidth(COVER_W + 26);
        grid.setPrefTileHeight(COVER_H + 110);
        grid.setTileAlignment(Pos.TOP_LEFT);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.setStyle("""
            -fx-background: transparent;
            -fx-background-color: transparent;
            """);

        BorderPane root = new BorderPane();
        root.setTop(top);
        root.setCenter(scroll);
        root.setStyle("""
            -fx-background-color: linear-gradient(to bottom, #f8fafc, #eef2ff);
            """);

        refreshGrid();

        Scene scene = new Scene(root, 1080, 720);
        stage.setTitle("読書記録");
        stage.setScene(scene);
        stage.show();
    }

    // ===== 本棚描画 =====
    private void refreshGrid() {
        grid.getChildren().clear();
        for (Book b : filtered) {
            grid.getChildren().add(createBookCard(b));
        }
    }

    private VBox createBookCard(Book book) {
        ImageView iv = new ImageView();
        iv.setFitWidth(COVER_W);
        iv.setFitHeight(COVER_H);
        iv.setPreserveRatio(true);

        Path cover = Paths.get(book.getCoverPath());
        iv.setImage(new Image(cover.toUri().toString(), true));

        StackPane imageBox = new StackPane(iv);
        imageBox.setPadding(new Insets(6));
        imageBox.setStyle("""
            -fx-background-color: #f8fafc;
            -fx-background-radius: 14;
            """);

        Label t = new Label(book.getTitle());
        t.setWrapText(true);
        t.setMaxWidth(COVER_W + 10);
        t.setStyle("""
            -fx-font-size: 13px;
            -fx-font-weight: bold;
            -fx-text-fill: #111827;
            """);

        Label a = new Label(book.getAuthors() == null ? "" : book.getAuthors());
        a.setWrapText(true);
        a.setMaxWidth(COVER_W + 10);
        a.setStyle("""
            -fx-font-size: 11px;
            -fx-text-fill: #6b7280;
            """);

        String statusText = (book.getStatus() == null || book.getStatus().isBlank()) ? "未読" : book.getStatus();
        Label s = new Label(statusText);

        if ("読了".equals(statusText)) {
            s.setStyle("""
                -fx-font-size: 10px;
                -fx-font-weight: bold;
                -fx-text-fill: white;
                -fx-background-color: linear-gradient(to right, #10b981, #059669);
                -fx-background-radius: 999;
                -fx-padding: 5 12 5 12;
                """);
        } else {
            s.setStyle("""
                -fx-font-size: 10px;
                -fx-font-weight: bold;
                -fx-text-fill: white;
                -fx-background-color: linear-gradient(to right, #f59e0b, #ea580c);
                -fx-background-radius: 999;
                -fx-padding: 5 12 5 12;
                """);
        }

        HBox badgeRow = new HBox(s);
        badgeRow.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(8, imageBox, t, a, badgeRow);
        card.setAlignment(Pos.TOP_LEFT);
        card.setPadding(new Insets(12));
        card.setPrefWidth(COVER_W + 30);
        card.setStyle("""
            -fx-background-color: rgba(255,255,255,0.96);
            -fx-background-radius: 20;
            -fx-border-radius: 20;
            -fx-border-color: #e5e7eb;
            -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.10), 18, 0.18, 0, 4);
            """);

        card.setOnMouseEntered(e -> {
            card.setTranslateY(-4);
            card.setStyle("""
                -fx-background-color: rgba(255,255,255,1.0);
                -fx-background-radius: 20;
                -fx-border-radius: 20;
                -fx-border-color: #c7d2fe;
                -fx-effect: dropshadow(gaussian, rgba(79,70,229,0.18), 24, 0.22, 0, 8);
                """);
        });

        card.setOnMouseExited(e -> {
            card.setTranslateY(0);
            card.setStyle("""
                -fx-background-color: rgba(255,255,255,0.96);
                -fx-background-radius: 20;
                -fx-border-radius: 20;
                -fx-border-color: #e5e7eb;
                -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.10), 18, 0.18, 0, 4);
                """);
        });

        ContextMenu menu = new ContextMenu();

        MenuItem edit = new MenuItem("編集");
        edit.setOnAction(e -> editBook(book));

        MenuItem toggleStatus = new MenuItem(
                "未読".equals(statusText) ? "読了にする" : "未読にする"
        );
        toggleStatus.setOnAction(e -> {
            if ("未読".equals(book.getStatus()) || book.getStatus() == null || book.getStatus().isBlank()) {
                book.setStatus("読了");
            } else {
                book.setStatus("未読");
            }

            applyFilter(searchField.getText());
            refreshGrid();
            updateCountLabel();

            try {
                saveBooks();
            } catch (IOException ex) {
                ex.printStackTrace();
                showInfo("保存に失敗しました:\n" + ex.getMessage());
            }
        });

        MenuItem del = new MenuItem("削除");
        del.setOnAction(e -> deleteBook(book));

        menu.getItems().addAll(edit, toggleStatus, del);

        card.setOnContextMenuRequested(ev -> {
            menu.show(card, ev.getScreenX(), ev.getScreenY());
            ev.consume();
        });

        card.setOnMousePressed(ev -> menu.hide());

        card.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                showInfo("タイトル:\n" + book.getTitle()
                        + "\n\n著者:\n" + (book.getAuthors() == null ? "" : book.getAuthors())
                        + "\n\n状態:\n" + statusText
                        + "\n\n表紙:\n" + book.getCoverPath());
            }
        });

        return card;
    }

    private void editBook(Book book) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("本を編集");

        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField titleField = new TextField(book.getTitle());
        titleField.setPromptText("タイトル");
        titleField.setStyle("""
            -fx-background-radius: 12;
            -fx-border-radius: 12;
            -fx-border-color: #d1d5db;
            -fx-padding: 10 12 10 12;
            -fx-font-size: 13px;
            """);

        TextField authorsField = new TextField(book.getAuthors() == null ? "" : book.getAuthors());
        authorsField.setPromptText("著者");
        authorsField.setStyle("""
            -fx-background-radius: 12;
            -fx-border-radius: 12;
            -fx-border-color: #d1d5db;
            -fx-padding: 10 12 10 12;
            -fx-font-size: 13px;
            """);

        ComboBox<String> statusBox = new ComboBox<>();
        statusBox.getItems().addAll("未読", "読了");
        statusBox.setValue((book.getStatus() == null || book.getStatus().isBlank()) ? "未読" : book.getStatus());
        statusBox.setStyle("""
            -fx-background-radius: 12;
            -fx-border-radius: 12;
            -fx-font-size: 13px;
            """);

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(12);
        form.setPadding(new Insets(16));

        form.add(new Label("タイトル"), 0, 0);
        form.add(titleField, 1, 0);

        form.add(new Label("著者"), 0, 1);
        form.add(authorsField, 1, 1);

        form.add(new Label("状態"), 0, 2);
        form.add(statusBox, 1, 2);

        dialog.getDialogPane().setContent(form);

        Node okBtn = dialog.getDialogPane().lookupButton(ButtonType.OK);
        okBtn.setDisable(titleField.getText() == null || titleField.getText().trim().isEmpty());

        titleField.textProperty().addListener((obs, oldVal, newVal) -> {
            okBtn.setDisable(newVal == null || newVal.trim().isEmpty());
        });

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) return;

        book.setTitle(titleField.getText().trim());
        book.setAuthors(authorsField.getText().trim());
        book.setStatus(statusBox.getValue());

        applyFilter(searchField.getText());
        refreshGrid();
        updateCountLabel();

        try {
            saveBooks();
        } catch (IOException ex) {
            ex.printStackTrace();
            showInfo("保存に失敗しました:\n" + ex.getMessage());
        }
    }

    private void deleteBook(Book book) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setHeaderText(null);
        confirm.setContentText("この本を削除しますか？\n\n" + book.getTitle());
        Optional<ButtonType> res = confirm.showAndWait();
        if (res.isEmpty() || res.get() != ButtonType.OK) return;

        books.removeIf(b ->
                Objects.equals(b.getId(), book.getId()) ||
                        (Objects.equals(b.getTitle(), book.getTitle()) && Objects.equals(b.getCoverPath(), book.getCoverPath()))
        );

        applyFilter(searchField.getText());
        refreshGrid();
        updateCountLabel();

        try {
            saveBooks();
        } catch (IOException ex) {
            ex.printStackTrace();
            showInfo("保存に失敗しました:\n" + ex.getMessage());
        }
    }

    // ===== 追加（Google検索 + ローカル選択）=====
    private void openAddDialog(Stage owner) {
        Dialog<Book> dialog = new Dialog<>();
        dialog.setTitle("本を追加");
        dialog.initOwner(owner);

        ButtonType addType = new ButtonType("追加", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addType, ButtonType.CANCEL);

        TextField titleField = new TextField();
        titleField.setPromptText("タイトル（Google検索にも使う）");
        titleField.setStyle("""
            -fx-background-radius: 12;
            -fx-border-radius: 12;
            -fx-border-color: #d1d5db;
            -fx-padding: 10 12 10 12;
            -fx-font-size: 13px;
            """);

        ComboBox<String> statusBox = new ComboBox<>();
        statusBox.getItems().addAll("未読", "読了");
        statusBox.setValue("未読");
        statusBox.setStyle("""
            -fx-background-radius: 12;
            -fx-border-radius: 12;
            -fx-font-size: 13px;
            """);

        Label localLabel = new Label("未選択");
        localLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(localLabel, Priority.ALWAYS);

        Button localBtn = new Button("ローカルから選ぶ");
        localBtn.setStyle("""
            -fx-background-color: #e0e7ff;
            -fx-text-fill: #3730a3;
            -fx-font-weight: bold;
            -fx-background-radius: 12;
            -fx-cursor: hand;
            """);
        final Path[] localSelected = { null };
        localBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("表紙画像を選択");
            fc.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("画像ファイル", "*.png", "*.jpg", "*.jpeg", "*.webp")
            );
            var f = fc.showOpenDialog(owner);
            if (f != null) {
                localSelected[0] = f.toPath();
                localLabel.setText(f.getAbsolutePath());
            }
        });

        Button searchBtn = new Button("Googleで検索");
        ProgressIndicator progress = new ProgressIndicator();
        progress.setVisible(false);
        progress.setMaxSize(18, 18);
        searchBtn.setStyle("""
            -fx-background-color: #ede9fe;
            -fx-text-fill: #6d28d9;
            -fx-font-weight: bold;
            -fx-background-radius: 12;
            -fx-cursor: hand;
            """);

        ListView<GoogleBookHit> results = new ListView<>();
        results.setPrefHeight(220);
        ObservableList<GoogleBookHit> hits = FXCollections.observableArrayList();
        results.setItems(hits);

        ImageView preview = new ImageView();
        preview.setFitWidth(120);
        preview.setFitHeight(170);
        preview.setPreserveRatio(true);

        Label previewText = new Label("検索して候補を選んでください");
        previewText.setWrapText(true);
        previewText.setMaxWidth(260);

        results.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (n == null) {
                preview.setImage(null);
                previewText.setText("");
                return;
            }
            previewText.setText(n.toString());
            if (n.thumbnailUrl != null && !n.thumbnailUrl.isBlank()) {
                preview.setImage(new Image(normalizeUrl(n.thumbnailUrl), true));
            } else {
                preview.setImage(null);
                previewText.setText(n.toString() + "\n\n（この候補は表紙サムネがありません。ローカル表紙を選んで追加してください）");
            }
        });

        Node okBtn = dialog.getDialogPane().lookupButton(addType);
        okBtn.setDisable(true);

        Runnable validate = () -> {
            boolean hasTitle = titleField.getText() != null && !titleField.getText().trim().isEmpty();
            GoogleBookHit sel = results.getSelectionModel().getSelectedItem();
            boolean googleChosen = sel != null;
            boolean googleHasThumb = googleChosen && sel.thumbnailUrl != null && !sel.thumbnailUrl.isBlank();
            boolean hasLocal = localSelected[0] != null;

            boolean ok = hasTitle && (
                    (googleChosen && (googleHasThumb || hasLocal)) ||
                            (!googleChosen && hasLocal)
            );
            okBtn.setDisable(!ok);
        };

        titleField.textProperty().addListener((o, a, b) -> validate.run());
        results.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> validate.run());

        searchBtn.setOnAction(e -> {
            String q = titleField.getText() == null ? "" : titleField.getText().trim();
            if (q.isEmpty()) {
                showInfo("タイトルを入力してから検索してください");
                return;
            }

            searchBtn.setDisable(true);
            progress.setVisible(true);
            hits.clear();
            results.getSelectionModel().clearSelection();
            preview.setImage(null);
            previewText.setText("検索中…");

            new Thread(() -> {
                try {
                    List<GoogleBookHit> list = searchGoogleBooks(q, 8);
                    Platform.runLater(() -> {
                        hits.setAll(list);
                        previewText.setText(list.isEmpty() ? "見つかりませんでした" : "候補から選んでください");
                        progress.setVisible(false);
                        searchBtn.setDisable(false);
                        validate.run();
                    });
                } catch (Exception ex) {
                    ex.printStackTrace();
                    Platform.runLater(() -> {
                        progress.setVisible(false);
                        searchBtn.setDisable(false);
                        previewText.setText("検索に失敗しました");
                        showInfo("Google検索に失敗しました:\n" + ex.getMessage());
                    });
                }
            }).start();
        });

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(10);
        form.setPadding(new Insets(14));

        form.add(new Label("タイトル"), 0, 0);
        form.add(titleField, 1, 0);

        form.add(new Label("状態"), 0, 1);
        form.add(statusBox, 1, 1);

        HBox localRow = new HBox(10, localBtn, localLabel);
        localRow.setAlignment(Pos.CENTER_LEFT);
        form.add(new Label("表紙(手動)"), 0, 2);
        form.add(localRow, 1, 2);

        HBox googleHeader = new HBox(10, searchBtn, progress);
        googleHeader.setAlignment(Pos.CENTER_LEFT);
        form.add(new Label("Google"), 0, 3);
        form.add(googleHeader, 1, 3);

        HBox googleBody = new HBox(12);
        VBox right = new VBox(8, preview, previewText);
        right.setAlignment(Pos.TOP_CENTER);
        googleBody.getChildren().addAll(results, right);
        HBox.setHgrow(results, Priority.ALWAYS);

        form.add(googleBody, 1, 4);

        dialog.getDialogPane().setContent(form);

        dialog.setResultConverter(bt -> {
            if (bt != addType) return null;

            String title = titleField.getText().trim();
            String status = statusBox.getValue();
            GoogleBookHit sel = results.getSelectionModel().getSelectedItem();

            try {
                if (sel != null) {
                    String authors = sel.authorsText();

                    Path coverPath;
                    if (sel.thumbnailUrl != null && !sel.thumbnailUrl.isBlank()) {
                        coverPath = downloadCoverToAppDir(normalizeUrl(sel.thumbnailUrl));
                    } else {
                        coverPath = copyCoverToAppDir(localSelected[0]);
                    }

                    return new Book(
                            UUID.randomUUID().toString(),
                            title,
                            authors,
                            coverPath.toString(),
                            "google",
                            sel.volumeId,
                            status
                    );
                }

                Path copied = copyCoverToAppDir(localSelected[0]);
                return new Book(
                        UUID.randomUUID().toString(),
                        title,
                        "",
                        copied.toString(),
                        "local",
                        null,
                        status
                );

            } catch (Exception ex) {
                ex.printStackTrace();
                showInfo("追加に失敗しました:\n" + ex.getMessage());
                return null;
            }
        });

        Optional<Book> result = dialog.showAndWait();
        if (result.isPresent()) {
            books.add(result.get());
            applyFilter(searchField.getText());
            refreshGrid();
            updateCountLabel();
            try {
                saveBooks();
            } catch (IOException ex) {
                ex.printStackTrace();
                showInfo("保存に失敗しました:\n" + ex.getMessage());
            }
        }
    }

    // ===== Google Books API（429リトライ対応）=====
    private List<GoogleBookHit> searchGoogleBooks(String titleQuery, int maxResults) throws IOException, InterruptedException {
        String q = "intitle:" + titleQuery;
        String encoded = URLEncoder.encode(q, StandardCharsets.UTF_8);
        int m = Math.min(Math.max(maxResults, 1), 40);

        String url = "https://www.googleapis.com/books/v1/volumes?q=" + encoded + "&maxResults=" + m;

        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "MyBookApp/1.0 (JavaFX)")
                .GET()
                .build();

        HttpResponse<String> res = sendWithRetry(req);

        if (res.statusCode() != 200) {
            throw new IOException("HTTP " + res.statusCode() + " : " + res.body());
        }

        GoogleVolumesResponse parsed = gson.fromJson(res.body(), GoogleVolumesResponse.class);
        if (parsed == null || parsed.items == null) return List.of();

        List<GoogleBookHit> list = new ArrayList<>();
        for (GoogleVolumeItem it : parsed.items) {
            if (it == null || it.volumeInfo == null) continue;

            GoogleBookHit hit = new GoogleBookHit();
            hit.volumeId = it.id;
            hit.title = (it.volumeInfo.title == null) ? "(no title)" : it.volumeInfo.title;
            hit.authors = it.volumeInfo.authors;

            String thumb = null;
            if (it.volumeInfo.imageLinks != null) {
                thumb = it.volumeInfo.imageLinks.thumbnail != null ? it.volumeInfo.imageLinks.thumbnail
                        : it.volumeInfo.imageLinks.smallThumbnail;
            }
            hit.thumbnailUrl = thumb;

            list.add(hit);
        }
        return list;
    }

    private HttpResponse<String> sendWithRetry(HttpRequest req) throws IOException, InterruptedException {
        int maxAttempts = 5;
        long baseSleepMs = 800;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (res.statusCode() != 429) return res;

            long sleepMs = baseSleepMs * (1L << (attempt - 1));
            Optional<String> ra = res.headers().firstValue("Retry-After");
            if (ra.isPresent()) {
                try {
                    sleepMs = Math.max(sleepMs, Long.parseLong(ra.get()) * 1000L);
                } catch (NumberFormatException ignored) {}
            }
            sleepMs += (long)(Math.random() * 250);
            Thread.sleep(sleepMs);
        }
        throw new IOException("HTTP 429: リクエストが多すぎます。少し待って再試行してください。");
    }

    private String normalizeUrl(String url) {
        return url.replace("http://", "https://");
    }

    private Path downloadCoverToAppDir(String imageUrl) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(imageUrl))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "MyBookApp/1.0 (JavaFX)")
                .GET()
                .build();

        int maxAttempts = 4;
        long baseSleepMs = 700;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 200) {
                Path dest = COVERS_DIR.resolve(UUID.randomUUID() + ".jpg");
                Files.write(dest, res.body(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                return dest;
            }
            if (res.statusCode() != 429) {
                throw new IOException("画像ダウンロード失敗 HTTP " + res.statusCode());
            }

            long sleepMs = baseSleepMs * (1L << (attempt - 1));
            sleepMs += (long)(Math.random() * 250);
            Thread.sleep(sleepMs);
        }

        throw new IOException("画像ダウンロードでHTTP 429。少し待ってから再試行してください。");
    }

    // ===== 検索フィルタ =====
    private void applyFilter(String query) {
        String q = (query == null) ? "" : query.trim().toLowerCase();
        if (q.isEmpty()) {
            filtered.setAll(books);
        } else {
            filtered.setAll(
                    books.stream()
                            .filter(b ->
                                    (b.getTitle() != null && b.getTitle().toLowerCase().contains(q)) ||
                                            (b.getStatus() != null && b.getStatus().toLowerCase().contains(q))
                            )
                            .collect(Collectors.toList())
            );
        }
        refreshGrid();
    }

    private void updateCountLabel() {
        long unread = books.stream().filter(b -> !"読了".equals(b.getStatus())).count();
        long finished = books.stream().filter(b -> "読了".equals(b.getStatus())).count();

        countLabel.setText("全" + books.size() + "冊  /  未読 " + unread + "  /  読了 " + finished);
    }

    // ===== 保存/読み込み（旧データ移行込み）=====
    private void ensureAppDirs() {
        try {
            Files.createDirectories(APP_DIR);
            Files.createDirectories(COVERS_DIR);
        } catch (IOException e) {
            throw new RuntimeException("アプリ用フォルダ作成に失敗: " + e.getMessage(), e);
        }
    }

    private void saveBooks() throws IOException {
        String json = gson.toJson(new ArrayList<>(books));
        Files.writeString(BOOKS_JSON, json, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private void loadBooksWithMigration() {
        if (!Files.exists(BOOKS_JSON)) return;

        boolean changed = false;

        try {
            String json = Files.readString(BOOKS_JSON, StandardCharsets.UTF_8);
            Type type = new TypeToken<List<Book>>() {}.getType();
            List<Book> list = gson.fromJson(json, type);

            if (list != null) {
                for (Book b : list) {
                    if (b.getId() == null || b.getId().isBlank()) {
                        b.setId(UUID.randomUUID().toString());
                        changed = true;
                    }
                    if (b.getStatus() == null || b.getStatus().isBlank()) {
                        b.setStatus("未読");
                        changed = true;
                    }
                }
                books.setAll(list);
            }

            if (changed) {
                saveBooks();
            }

        } catch (Exception e) {
            e.printStackTrace();
            showInfo("保存データの読み込みに失敗しました。\n\n" + e.getMessage());
        }
    }

    // ===== 表紙の保存（ローカルコピー）=====
    private Path copyCoverToAppDir(Path original) throws IOException {
        String ext = getExtension(original.getFileName().toString());
        String fileName = UUID.randomUUID() + (ext.isEmpty() ? "" : ("." + ext));
        Path dest = COVERS_DIR.resolve(fileName);
        Files.copy(original, dest, StandardCopyOption.REPLACE_EXISTING);
        return dest;
    }

    private String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase();
    }

    private void showInfo(String msg) {
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.setHeaderText(null);
        a.setContentText(msg);
        a.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}