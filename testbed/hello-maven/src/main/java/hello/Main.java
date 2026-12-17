package hello;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Objects;
import java.util.Properties;

/**
 * Answers every request on {@code $PORT} with one plain-text page, a line per thing a build check
 * asks:
 *
 * <pre>
 * marker=dotenv      &lt;.env's MAVEN_CUSTOM_OPTS reached Maven; pom-default if the builder skipped .env&gt;
 * java=21.0.13       &lt;the JDK system.properties asked for&gt;
 * greeting=unset     &lt;the runtime env var GREETING&gt;
 * starts=3           &lt;the app's starts that $DATA_DIR recorded, this one included; unset without it&gt;
 * </pre>
 */
public final class Main {
    public static void main(String[] args) throws IOException {
        final int port = Integer.parseInt(Objects.requireNonNullElse(System.getenv("PORT"), "8080"));
        final Properties build = new Properties();
        try (InputStream in = Main.class.getResourceAsStream("/hello.properties")) {
            build.load(Objects.requireNonNull(in, "hello.properties is missing from the jar"));
        }
        final String page = "marker=" + build.getProperty("marker") + "\n"
                + "java=" + System.getProperty("java.version") + "\n"
                + "greeting=" + Objects.requireNonNullElse(System.getenv("GREETING"), "unset") + "\n"
                + "starts=" + recordStart(System.getenv("DATA_DIR")) + "\n";
        final byte[] body = page.getBytes(StandardCharsets.UTF_8);

        final HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        System.out.println("hello-maven listening on " + port);
    }

    /** Appends this start to {@code dataDir}'s {@code starts} file; fails the app where it can't write. */
    private static String recordStart(String dataDir) throws IOException {
        if (dataDir == null) {
            return "unset";
        }
        final Path starts = Path.of(dataDir, "starts");
        Files.writeString(starts, Instant.now() + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return String.valueOf(Files.readAllLines(starts).size());
    }
}
