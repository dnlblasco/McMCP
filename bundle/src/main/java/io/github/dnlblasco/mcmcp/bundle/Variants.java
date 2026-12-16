package io.github.dnlblasco.mcmcp.bundle;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds which of the packed builds is the one for the running game. */
final class Variants {
    static final String PACKAGE = "io.github.dnlblasco.mcmcp.bundle";

    private static Properties table;
    private static String id;

    private Variants() {
    }

    /** The directory name of the build for this version of Minecraft, such as v3. */
    static synchronized String current() {
        if (id == null) {
            String minecraft = minecraftVersion();
            id = table().getProperty("version." + minecraft);
            if (id == null) throw new IllegalStateException("McMCP has no build for Minecraft " + minecraft);
        }
        return id;
    }

    static String get(String key) {
        return table().getProperty(key + "." + current());
    }

    private static synchronized Properties table() {
        if (table == null) {
            Properties loaded = new Properties();
            try (InputStream in = Variants.class.getResourceAsStream("/mcmcp-variants.properties")) {
                loaded.load(in);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            table = loaded;
        }
        return table;
    }

    private static String minecraftVersion() {
        Pattern pattern = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
        ClassLoader[] loaders = {Thread.currentThread().getContextClassLoader(), Variants.class.getClassLoader(), ClassLoader.getSystemClassLoader()};
        for (ClassLoader loader : loaders) {
            if (loader == null) continue;
            try {
                Enumeration<URL> files = loader.getResources("version.json");
                while (files.hasMoreElements()) {
                    Matcher match = pattern.matcher(read(files.nextElement()));
                    // Other jars can have a file with this name, so only a version that was packed counts.
                    if (match.find() && table().containsKey("version." + match.group(1))) return match.group(1);
                }
            } catch (IOException ignored) {
                // Try the next class loader.
            }
        }
        String old = fromOldForge();
        // The game has this file since 1.14, which leaves 1.13.2.
        return old != null ? old : "1.13.2";
    }

    /** Forge for 1.8 to 1.12.2 keeps the version of the game in a constant, in a place that moved. */
    private static String fromOldForge() {
        String[][] constants = {{"net.minecraftforge.common.ForgeVersion", "mcVersion"}, {"net.minecraftforge.common.MinecraftForge", "MC_VERSION"}};
        for (String[] constant : constants) {
            try {
                Object value = Class.forName(constant[0], false, Variants.class.getClassLoader()).getField(constant[1]).get(null);
                if (value != null && table().containsKey("version." + value)) return value.toString();
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Not in this version of Forge.
            }
        }
        return null;
    }

    private static String read(URL url) throws IOException {
        try (InputStream in = url.openStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) >= 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }
}
