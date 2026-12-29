package dev.metalrt;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/** An empty screen (frees the mouse, holds game input) under the settings window, a helper app built from settings.swift. */
final class SettingsScreen extends Screen {
    private static Path app;

    private final Screen parent;
    private final Queue<String> changes = new ConcurrentLinkedQueue<>();
    private Process window;
    private Thread reader;

    SettingsScreen(Screen parent) {
        super(Component.literal("MetalRT Ray Tracing"));
        this.parent = parent;
    }

    private static Path app() throws IOException {
        if (app != null) return app;
        Path file = Files.createTempFile("metalrt-ui", "");
        file.toFile().deleteOnExit();
        try (InputStream in = SettingsScreen.class.getResourceAsStream("/metalrt-ui")) {
            if (in == null) throw new IOException("metalrt-ui missing from jar");
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        if (!file.toFile().setExecutable(true)) throw new IOException("Cannot run " + file);
        return app = file;
    }

    /** Whether the settings window is running. */
    boolean windowOpen() {
        return window != null && window.isAlive();
    }

    private static String json() {
        Gson gson = new Gson();
        JsonArray all = new JsonArray();
        for (Config.Setting s : Config.SETTINGS) {
            JsonObject o = gson.toJsonTree(s).getAsJsonObject();
            o.addProperty("value", Config.get(s.key()));
            all.add(o);
        }
        return gson.toJson(all);
    }

    /** Runs again on every resize, which only refreshes the values of the window already open. */
    @Override
    protected void init() {
        try {
            if (window == null) start();
            window.getOutputStream().write((json() + "\n").getBytes(StandardCharsets.UTF_8));
            window.getOutputStream().flush();
        } catch (IOException e) {
            MetalRT.LOG.error("Could not open the settings window", e);
            onClose();
        }
    }

    private void start() throws IOException {
        window = new ProcessBuilder(app().toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        BufferedReader out = window.inputReader(StandardCharsets.UTF_8);
        reader = Thread.ofPlatform().daemon().start(() -> out.lines().forEach(changes::add));
    }

    @Override
    public void tick() {
        sync();
        if (!windowOpen()) onClose();
    }

    /** Applies what was changed in the window. */
    private void sync() {
        for (String line; (line = changes.poll()) != null; ) {
            String[] pair = line.split("=");
            Config.set(pair[0], Integer.parseInt(pair[1]));
        }
    }

    // for when the game, not the window, has the keyboard
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_I) {
            onClose();
        } else if (event.key() == InputConstants.KEY_Y) {
            sync();
            Config.set("enabled", Config.get("enabled") == 0 ? 1 : 0);
            init();
        } else {
            return super.keyPressed(event);
        }
        return true;
    }

    // the game stays visible and unblurred behind the window, so changes can be judged
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        if (window != null) {
            try {
                window.getOutputStream().close(); // the window exits
                if (!window.waitFor(1, TimeUnit.SECONDS)) window.destroy();
                reader.join(1000);
            } catch (IOException e) {
                window.destroy();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            sync();
            window = null;
        }
        Config.save();
    }
}
