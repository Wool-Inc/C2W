import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarFile;

public class RunMinecraftServer {
    private static final String PAPER_USER_AGENT =
            "C2W-IntelliJ-Dev-Runner/1.0 (https://github.com/WoolInc/C2W)";
    private static final String BUILDTOOLS_URL =
            "https://hub.spigotmc.org/jenkins/job/BuildTools/lastSuccessfulBuild/artifact/target/BuildTools.jar";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception exception) {
            System.err.println("Could not start the local Minecraft development server: " + exception.getMessage());
            exception.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException(
                    "Expected: <paper|spigot> <plugin jar> <server directory> <Minecraft version>");
        }

        String serverType = args[0].toLowerCase(Locale.ROOT);
        Path pluginJar = Path.of(args[1]).toAbsolutePath().normalize();
        Path serverDirectory = Path.of(args[2]).toAbsolutePath().normalize();
        String minecraftVersion = args[3];

        if (!Files.isRegularFile(pluginJar)) {
            throw new IOException("Packaged plugin jar does not exist: " + pluginJar);
        }
        Files.createDirectories(serverDirectory);

        Path serverJar = serverDirectory.resolve("server.jar");
        switch (serverType) {
            case "paper" -> ensurePaperServer(serverDirectory, serverJar, minecraftVersion);
            case "spigot" -> ensureSpigotServer(serverDirectory, serverJar, minecraftVersion);
            default -> throw new IllegalArgumentException("Unknown server type: " + serverType);
        }

        Path pluginsDirectory = serverDirectory.resolve("plugins");
        Files.createDirectories(pluginsDirectory);
        Path installedPlugin = pluginsDirectory.resolve("c2w-dev.jar");
        Files.copy(pluginJar, installedPlugin, StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Installed " + pluginJar.getFileName() + " as " + installedPlugin);
        System.out.println("Starting " + serverType + " for Minecraft " + minecraftVersion + "...");
        System.out.println("Stop the server with the IntelliJ Stop button or by entering 'stop'.");

        String maxMemory = System.getenv().getOrDefault("C2W_SERVER_MAX_MEMORY", "2G");
        if (!maxMemory.matches("[1-9][0-9]*[MG]")) {
            throw new IllegalArgumentException("C2W_SERVER_MAX_MEMORY must look like 2G or 1536M");
        }

        List<String> command = new ArrayList<>();
        command.add(javaExecutable().toString());
        command.add("-Xms512M");
        command.add("-Xmx" + maxMemory);
        if ("true".equalsIgnoreCase(System.getenv("C2W_SERVER_DEBUG"))) {
            command.add("-agentlib:jdwp=transport=dt_socket,server=n,suspend=y,address=127.0.0.1:5005");
            System.out.println("Waiting for IntelliJ debugger on localhost:5005...");
        }
        command.add("-jar");
        command.add(serverJar.toString());
        command.add("--nogui");

        int exitCode = startServer(command, serverDirectory);
        if (exitCode != 0) {
            throw new IOException("Server process exited with code " + exitCode);
        }
    }

    private static int startServer(List<String> command, Path serverDirectory) throws IOException, InterruptedException {
        Process server = new ProcessBuilder(command)
                .directory(serverDirectory.toFile())
                .redirectErrorStream(true)
                .start();
        OutputStream serverInput = server.getOutputStream();
        Object serverInputLock = new Object();

        Thread outputForwarder = new Thread(() -> forwardServerOutput(server.getInputStream()),
                "c2w-server-output");
        outputForwarder.setDaemon(true);
        outputForwarder.start();

        Thread inputForwarder = new Thread(() -> forwardConsoleInput(server, serverInput, serverInputLock),
                "c2w-server-input");
        inputForwarder.setDaemon(true);
        inputForwarder.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (!server.isAlive()) {
                return;
            }
            try {
                synchronized (serverInputLock) {
                    serverInput.write("stop\n".getBytes(StandardCharsets.UTF_8));
                    serverInput.flush();
                }
            } catch (IOException ignored) {
                // The server may already be closing its console.
            }
            try {
                if (!server.waitFor(20, TimeUnit.SECONDS)) {
                    server.destroy();
                    if (!server.waitFor(5, TimeUnit.SECONDS)) {
                        server.destroyForcibly();
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                server.destroyForcibly();
            }
        }, "c2w-server-shutdown"));

        int exitCode = server.waitFor();
        try {
            synchronized (serverInputLock) {
                serverInput.close();
            }
            outputForwarder.join(1000);
        } catch (IOException exception) {
            System.err.println("Could not close the server console input: " + exception.getMessage());
        }
        return exitCode;
    }

    private static void forwardServerOutput(InputStream serverOutput) {
        try (serverOutput) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = serverOutput.read(buffer)) >= 0) {
                System.out.write(buffer, 0, count);
                System.out.flush();
            }
        } catch (IOException exception) {
            System.err.println("Could not read server output: " + exception.getMessage());
        }
    }

    private static void forwardConsoleInput(Process server, OutputStream serverInput, Object lock) {
        try {
            byte[] buffer = new byte[1024];
            int count;
            while (server.isAlive() && (count = System.in.read(buffer)) >= 0) {
                synchronized (lock) {
                    serverInput.write(buffer, 0, count);
                    serverInput.flush();
                }
            }
        } catch (IOException ignored) {
            // The server or IntelliJ console can close stdin while the process is stopping.
        }
    }

    private static void ensurePaperServer(Path serverDirectory, Path serverJar, String version) throws Exception {
        Path metadataFile = serverDirectory.resolve(".paper-build");
        PaperBuild latestBuild;
        try {
            latestBuild = latestPaperBuild(version);
        } catch (IOException exception) {
            if (hasCachedPaperServer(serverJar, metadataFile, version)) {
                System.err.println("Paper downloads API is unavailable; using the cached " + version + " server jar.");
                return;
            }
            throw exception;
        }

        if (!latestBuild.channel().equals("STABLE")) {
            System.err.println("No stable Paper build is available for " + version
                    + "; using " + latestBuild.channel() + " build " + latestBuild.id()
                    + " for local development.");
        }

        List<String> cachedMetadata = Files.exists(metadataFile) ? Files.readAllLines(metadataFile) : List.of();
        if (Files.isRegularFile(serverJar)
                && cachedMetadata.size() >= 3
                && cachedMetadata.get(0).equals(version)
                && cachedMetadata.get(1).equals(latestBuild.id())
                && sha256(serverJar).equalsIgnoreCase(latestBuild.sha256())) {
            System.out.println("Using cached Paper " + version + " build " + latestBuild.id() + ".");
            return;
        }

        System.out.println("Downloading Paper " + version + " build " + latestBuild.id() + "...");
        downloadAndVerify(latestBuild.url(), latestBuild.sha256(), serverJar);
        Files.write(metadataFile, List.of(version, latestBuild.id(), latestBuild.sha256()), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static PaperBuild latestPaperBuild(String version) throws IOException, InterruptedException {
        URI apiUri = URI.create("https://fill.papermc.io/v3/projects/paper/versions/" + version + "/builds");
        HttpRequest request = HttpRequest.newBuilder(apiUri)
                .timeout(Duration.ofSeconds(45))
                .header("User-Agent", PAPER_USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Paper downloads API returned HTTP " + response.statusCode() + " for " + version);
        }

        Object parsed = new JsonParser(response.body()).parse();
        if (!(parsed instanceof List<?> builds)) {
            throw new IOException("Paper downloads API returned an unexpected response for " + version);
        }

        PaperBuild latestStable = null;
        PaperBuild latestAvailable = null;
        long latestStableId = Long.MIN_VALUE;
        long latestAvailableId = Long.MIN_VALUE;
        for (Object value : builds) {
            if (!(value instanceof Map<?, ?> build)) {
                continue;
            }
            String channel = stringValue(build.get("channel")).toUpperCase(Locale.ROOT);
            if (!List.of("STABLE", "BETA", "ALPHA").contains(channel)) {
                continue;
            }
            if (!(build.get("downloads") instanceof Map<?, ?> downloads)
                    || !(downloads.get("server:default") instanceof Map<?, ?> download)
                    || !(download.get("checksums") instanceof Map<?, ?> checksums)) {
                continue;
            }

            String id = stringValue(build.get("id"));
            String url = stringValue(download.get("url"));
            String checksum = stringValue(checksums.get("sha256"));
            if (url.isBlank() || !checksum.matches("(?i)[0-9a-f]{64}")) {
                continue;
            }
            long numericId;
            try {
                numericId = Long.parseLong(id);
            } catch (NumberFormatException exception) {
                continue;
            }

            URI downloadUri = URI.create(url);
            if (!"https".equalsIgnoreCase(downloadUri.getScheme())
                    || !"fill-data.papermc.io".equalsIgnoreCase(downloadUri.getHost())) {
                throw new IOException("Paper API returned an unexpected download host: " + downloadUri.getHost());
            }
            PaperBuild candidate = new PaperBuild(id, channel, url, checksum);
            if (numericId > latestAvailableId) {
                latestAvailable = candidate;
                latestAvailableId = numericId;
            }
            if (channel.equals("STABLE") && numericId > latestStableId) {
                latestStable = candidate;
                latestStableId = numericId;
            }
        }
        if (latestStable != null) {
            return latestStable;
        }
        if (latestAvailable != null) {
            return latestAvailable;
        }
        throw new IOException("Paper has no server builds available for Minecraft " + version);
    }

    private static void downloadAndVerify(String url, String expectedSha256, Path target) throws Exception {
        Path temporaryFile = target.resolveSibling(target.getFileName() + ".download");
        Files.deleteIfExists(temporaryFile);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", PAPER_USER_AGENT)
                .GET()
                .build();
        HttpResponse<Path> response = HTTP.send(request, HttpResponse.BodyHandlers.ofFile(temporaryFile));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temporaryFile);
            throw new IOException("Paper jar download returned HTTP " + response.statusCode());
        }

        String actualSha256 = sha256(temporaryFile);
        if (!actualSha256.equalsIgnoreCase(expectedSha256)) {
            Files.deleteIfExists(temporaryFile);
            throw new IOException("Paper jar SHA-256 did not match the downloads API response");
        }
        Files.move(temporaryFile, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static boolean hasCachedPaperServer(Path serverJar, Path metadataFile, String version) throws IOException {
        if (!Files.isRegularFile(serverJar) || !Files.exists(metadataFile)) {
            return false;
        }
        List<String> metadata = Files.readAllLines(metadataFile);
        return metadata.size() >= 3
                && metadata.getFirst().equals(version)
                && sha256(serverJar).equalsIgnoreCase(metadata.get(2));
    }

    private static void ensureSpigotServer(Path serverDirectory, Path serverJar, String version) throws Exception {
        Path metadataFile = serverDirectory.resolve(".spigot-version");
        if (Files.isRegularFile(serverJar)
                && Files.exists(metadataFile)
                && Files.readString(metadataFile, StandardCharsets.UTF_8).trim().equals(version)) {
            System.out.println("Using cached Spigot " + version + " server jar.");
            return;
        }

        Path buildToolsDirectory = serverDirectory.getParent().resolve("buildtools");
        Files.createDirectories(buildToolsDirectory);
        Path buildToolsJar = buildToolsDirectory.resolve("BuildTools.jar");
        if (!Files.isRegularFile(buildToolsJar) || Files.size(buildToolsJar) == 0) {
            System.out.println("Downloading Spigot BuildTools...");
            downloadBuildTools(buildToolsJar);
        }

        System.out.println("Building Spigot " + version + " with BuildTools. The first build may take several minutes...");
        int buildExitCode = new ProcessBuilder(javaExecutable().toString(), "-Xmx2G", "-jar",
                buildToolsJar.toString(), "--rev", version)
                .directory(buildToolsDirectory.toFile())
                .inheritIO()
                .start()
                .waitFor();
        if (buildExitCode != 0) {
            throw new IOException("Spigot BuildTools exited with code " + buildExitCode
                    + ". Check that Git is installed and available on PATH.");
        }

        Path builtServerJar = buildToolsDirectory.resolve("spigot-" + version + ".jar");
        if (!Files.isRegularFile(builtServerJar)) {
            throw new IOException("BuildTools completed but did not create " + builtServerJar.getFileName());
        }
        Files.copy(builtServerJar, serverJar, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(metadataFile, version + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static void downloadBuildTools(Path target) throws Exception {
        Path temporaryFile = target.resolveSibling(target.getFileName() + ".download");
        Files.deleteIfExists(temporaryFile);
        HttpRequest request = HttpRequest.newBuilder(URI.create(BUILDTOOLS_URL))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", PAPER_USER_AGENT)
                .GET()
                .build();
        HttpResponse<Path> response = HTTP.send(request, HttpResponse.BodyHandlers.ofFile(temporaryFile));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temporaryFile);
            throw new IOException("BuildTools download returned HTTP " + response.statusCode());
        }
        try (JarFile jarFile = new JarFile(temporaryFile.toFile())) {
            if (jarFile.getManifest() == null) {
                throw new IOException("Downloaded BuildTools jar has no manifest");
            }
        } catch (IOException exception) {
            Files.deleteIfExists(temporaryFile);
            throw exception;
        }
        Files.move(temporaryFile, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static Path javaExecutable() {
        String executable = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe"
                : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable);
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    digest.update(buffer, 0, count);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private record PaperBuild(String id, String channel, String url, String sha256) {
    }

    private static final class JsonParser {
        private final String json;
        private int position;

        private JsonParser(String json) {
            this.json = json;
        }

        private Object parse() throws IOException {
            skipWhitespace();
            Object value = parseValue();
            skipWhitespace();
            if (position != json.length()) {
                throw error("Unexpected trailing content");
            }
            return value;
        }

        private Object parseValue() throws IOException {
            skipWhitespace();
            if (position >= json.length()) {
                throw error("Unexpected end of JSON");
            }
            return switch (json.charAt(position)) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() throws IOException {
            expect('{');
            Map<String, Object> object = new LinkedHashMap<>();
            skipWhitespace();
            if (take('}')) {
                return object;
            }
            while (true) {
                skipWhitespace();
                if (position >= json.length() || json.charAt(position) != '"') {
                    throw error("Expected an object key");
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                object.put(key, parseValue());
                skipWhitespace();
                if (take('}')) {
                    return object;
                }
                expect(',');
            }
        }

        private List<Object> parseArray() throws IOException {
            expect('[');
            List<Object> array = new ArrayList<>();
            skipWhitespace();
            if (take(']')) {
                return array;
            }
            while (true) {
                array.add(parseValue());
                skipWhitespace();
                if (take(']')) {
                    return array;
                }
                expect(',');
            }
        }

        private String parseString() throws IOException {
            expect('"');
            StringBuilder value = new StringBuilder();
            while (position < json.length()) {
                char current = json.charAt(position++);
                if (current == '"') {
                    return value.toString();
                }
                if (current != '\\') {
                    value.append(current);
                    continue;
                }
                if (position >= json.length()) {
                    throw error("Unfinished string escape");
                }
                char escaped = json.charAt(position++);
                switch (escaped) {
                    case '"', '\\', '/' -> value.append(escaped);
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append('\n');
                    case 'r' -> value.append('\r');
                    case 't' -> value.append('\t');
                    case 'u' -> value.append(parseUnicodeEscape());
                    default -> throw error("Invalid string escape");
                }
            }
            throw error("Unterminated string");
        }

        private char parseUnicodeEscape() throws IOException {
            if (position + 4 > json.length()) {
                throw error("Incomplete Unicode escape");
            }
            try {
                char value = (char) Integer.parseInt(json.substring(position, position + 4), 16);
                position += 4;
                return value;
            } catch (NumberFormatException exception) {
                throw error("Invalid Unicode escape");
            }
        }

        private Object parseNumber() throws IOException {
            int start = position;
            take('-');
            if (take('0')) {
                // A leading zero is a complete integer component.
            } else {
                requireDigits();
            }
            if (take('.')) {
                requireDigits();
            }
            if (take('e') || take('E')) {
                if (!take('+')) {
                    take('-');
                }
                requireDigits();
            }
            try {
                return new BigDecimal(json.substring(start, position));
            } catch (NumberFormatException exception) {
                throw error("Invalid number");
            }
        }

        private void requireDigits() throws IOException {
            int start = position;
            while (position < json.length() && Character.isDigit(json.charAt(position))) {
                position++;
            }
            if (start == position) {
                throw error("Expected a digit");
            }
        }

        private Object parseLiteral(String literal, Object value) throws IOException {
            if (!json.startsWith(literal, position)) {
                throw error("Invalid JSON value");
            }
            position += literal.length();
            return value;
        }

        private void skipWhitespace() {
            while (position < json.length() && Character.isWhitespace(json.charAt(position))) {
                position++;
            }
        }

        private boolean take(char expected) {
            if (position < json.length() && json.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void expect(char expected) throws IOException {
            if (!take(expected)) {
                throw error("Expected '" + expected + "'");
            }
        }

        private IOException error(String message) {
            return new IOException(message + " at JSON position " + position);
        }
    }
}
