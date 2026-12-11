package io.github.lengsukq.opaldesk.daemon.plugin;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Small, schema-validated, per-plugin settings in a trusted private directory. No secrets. */
final class PluginConfigStore {
    private static final int MAX_BYTES = 32768;
    private final Path directory;
    PluginConfigStore(Path directory) { this.directory = directory; }
    private Path file(String id) throws IOException {
        if (id == null || !id.matches("[a-z][a-z0-9_]{0,47}")) throw new IOException("Invalid plugin ID");
        return directory.resolve(id + ".properties");
    }
    synchronized Map<String, String> read(String id, PluginSettings schema) throws IOException {
        Path path = file(id);
        Properties raw = new Properties();
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_BYTES)
                throw new IOException("Invalid plugin configuration");
            try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = io.github.lengsukq.opaldesk.daemon.util.BoundedInput.readUpTo(in, MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("Oversized plugin configuration");
                raw.load(new ByteArrayInputStream(bytes));
            } catch (IllegalArgumentException e) { throw new IOException("Invalid plugin configuration", e); }
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (var option : schema.options) if (option.isValue()) {
            String value = raw.getProperty(option.id);
            result.put(option.id, option.accepts(value) ? value : option.defaultValue);
        }
        return Collections.unmodifiableMap(result);
    }
    synchronized Map<String, String> change(String id, PluginSettings schema, String optionId, String value) throws IOException {
        var option = schema.options.stream().filter(o -> o.id.equals(optionId)).findFirst()
                .orElseThrow(() -> new IOException("Unknown setting"));
        if (option.kind == PluginSettings.Kind.ACTION && "reset_settings".equals(optionId) && "".equals(value)) {
            Files.deleteIfExists(file(id));
            syncDirectory();
            return read(id, schema);
        }
        if (!option.isValue() || !option.accepts(value)) throw new IOException("Invalid setting value");
        Map<String, String> values = new LinkedHashMap<>(read(id, schema));
        values.put(optionId, value);
        Properties raw = new Properties();
        raw.putAll(values);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        raw.store(bytes, null);
        if (bytes.size() > MAX_BYTES) throw new IOException("Oversized plugin configuration");
        Path staged = Files.createTempFile(directory, ".config-", ".tmp");
        try {
            Files.write(staged, bytes.toByteArray());
            try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) { channel.force(true); }
            Files.move(staged, file(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
        } finally { Files.deleteIfExists(staged); }
        return Collections.unmodifiableMap(values);
    }
    private void syncDirectory() throws IOException {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) { channel.force(true); }
    }
}
