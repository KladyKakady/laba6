import javax.swing.*;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;

class Download extends Thread {
    private final String address;
    private final Path file;
    private final JLabel status;
    private final JButton button;

    Download(String address, Path file, JLabel status, JButton button) {
        this.address = address;
        this.file = file;
        this.status = status;
        this.button = button;
    }

    /** Ищет ссылку плеера или первый MP3 на странице. */
    private URI findLink(URI page, InputStream input) throws IOException {
        class Parser extends HTMLEditorKit.ParserCallback {
            String link;

            @Override
            public void handleStartTag(HTML.Tag tag, MutableAttributeSet attrs, int pos) {
                if (tag != HTML.Tag.A || link != null) return;
                String href = (String) attrs.getAttribute(HTML.Attribute.HREF);
                String style = (String) attrs.getAttribute(HTML.Attribute.CLASS);
                if (href != null && ("jp-play".equals(style) || href.matches("(?i).*\\.mp3([?#].*)?"))) {
                    link = href;
                }
            }
        }

        Parser parser = new Parser();
        new ParserDelegator().parse(new InputStreamReader(input), parser, true);
        if (parser.link == null) throw new IOException("На странице нет ссылки на MP3");
        return page.resolve(parser.link);
    }

    /** Загружает файл по прямой ссылке или со страницы плеера. */
    void save(URI url, boolean allowPage) throws IOException {
        if (!"https".equalsIgnoreCase(url.getScheme()) && !"http".equalsIgnoreCase(url.getScheme())) {
            throw new IllegalArgumentException();
        }
        HttpURLConnection connection = (HttpURLConnection) url.toURL().openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("Ошибка сервера: HTTP " + code);
            String type = connection.getContentType();
            try (InputStream input = connection.getInputStream()) {
                if (allowPage && type != null && type.startsWith("text/html")) {
                    URI link = findLink(URI.create(connection.getURL().toString()), input);
                    save(link, false);
                    return;
                }
                if (type == null || !type.matches("(?i)audio/(mpeg|mp3)(;.*)?")) {
                    throw new IOException("Сервер не вернул MP3");
                }
                // Готовый файл заменяем только после полной загрузки
                Path temp = Files.createTempFile(file.getParent(), "audio", ".part");
                try {
                    long size = Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
                    long expected = connection.getContentLengthLong();
                    if (size == 0 || (expected >= 0 && size != expected)) {
                        throw new IOException("Файл загрузился не полностью");
                    }
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    @Override
    public void run() {
        String result;
        try {
            save(URI.create(address), true);
            result = "Готово: " + file.getFileName();
        } catch (IllegalArgumentException e) {
            result = "Проверьте ссылку";
        } catch (IOException e) {
            result = "Ошибка: " + e.getMessage();
        }
        // Возвращаем управление окну после загрузки
        String message = result;
        SwingUtilities.invokeLater(() -> {
            status.setText(message);
            button.setEnabled(true);
        });
    }
}

public class Main {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame window = new JFrame("Скачивание MP3");
            JTextField link = new JTextField(32);
            JButton button = new JButton("Скачать");
            JLabel status = new JLabel("Введите ссылку на страницу или MP3");
            JPanel panel = new JPanel(new BorderLayout(8, 10));
            panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
            panel.add(link, BorderLayout.CENTER);
            panel.add(button, BorderLayout.EAST);
            panel.add(status, BorderLayout.SOUTH);

            button.addActionListener(event -> {
                JFileChooser chooser = new JFileChooser();
                chooser.setSelectedFile(new File("audio.mp3"));
                if (chooser.showSaveDialog(window) != JFileChooser.APPROVE_OPTION) return;
                Path file = chooser.getSelectedFile().toPath().toAbsolutePath();
                if (Files.exists(file) && JOptionPane.showConfirmDialog(window,
                        "Заменить файл?", "Сохранение", JOptionPane.YES_NO_OPTION) != 0) return;
                button.setEnabled(false);
                status.setText("Загрузка...");
                new Download(link.getText().trim(), file, status, button).start();
            });

            window.setContentPane(panel);
            window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            window.pack();
            window.setLocationRelativeTo(null);
            window.setVisible(true);
        });
    }
}
