package dev.metalrt;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Water, metal and shadow scene. Run with ./gradlew runClientGameTest. */
public class RtGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode spectator @a");
            server.runCommand("time set 3000");
            server.runCommand("tp @a 0 -55 0 0 20");
            context.waitTicks(40);
            keys(context);
            // superflat ground is at y -61, so -60 is the first free layer
            for (String c : new String[] {
                    "fill -14 -61 -2 14 -61 26 minecraft:smooth_stone",
                    "fill -5 -61 6 5 -61 15 minecraft:water",
                    "fill -6 -60 18 -3 -55 18 minecraft:red_wool",
                    "fill -2 -60 18 1 -55 18 minecraft:yellow_wool",
                    "fill 2 -60 18 5 -55 18 minecraft:blue_wool",
                    "fill -9 -60 8 -9 -57 13 minecraft:iron_block",
                    "fill 9 -60 8 9 -57 13 minecraft:gold_block",
                    "setblock 7 -60 9 minecraft:red_wool",
                    "setblock -7 -60 10 minecraft:lime_wool",
                    "fill -12 -60 4 -12 -54 4 minecraft:oak_log",
                    "fill 7 -60 4 7 -60 6 minecraft:smooth_stone_slab",
                    "fill 10 -60 4 10 -60 6 minecraft:oak_stairs",
                    "fill 6 -60 17 12 -60 17 minecraft:oak_fence",
                    "fill 11 -60 14 11 -58 14 minecraft:cobblestone_wall",
                    "setblock -8 -60 3 minecraft:glass",
                    "setblock -10 -60 16 minecraft:glowstone" }) {
                server.runCommand(c);
            }
            context.waitTicks(200);
            views(context, "morning");
            server.runCommand("tp @a -3 -58 4 -40 15");
            views(context, "iron-side");
            server.runCommand("tp @a 3 -58 4 40 15");
            views(context, "gold-side");
            server.runCommand("time set 11000");
            server.runCommand("tp @a 0 -50 -1 0 38");
            views(context, "evening-high");
            darkRooms(context, server);
        }
    }

    /** Y flips ray tracing, I opens the settings window and it survives a few ticks. */
    private static void keys(ClientGameTestContext context) {
        int before = Config.get("enabled");
        context.getInput().pressKey(InputConstants.KEY_Y);
        context.waitTicks(2);
        if (Config.get("enabled") == before) throw new AssertionError("Y did not toggle ray tracing");
        context.getInput().pressKey(InputConstants.KEY_Y);
        context.getInput().pressKey(InputConstants.KEY_I);
        context.waitTicks(20);
        context.runOnClient(mc -> {
            if (!(mc.gui.screen() instanceof SettingsScreen screen) || !screen.windowOpen()) throw new AssertionError("I did not open settings");
            mc.gui.setScreen(null);
            if (screen.windowOpen()) throw new AssertionError("Settings window outlived its screen");
        });
    }

    /** One sealed stone room per emitter, so each shot is lit by that source alone. */
    private static void darkRooms(ClientGameTestContext context, TestServerContext server) {
        String[] sources = { "torch", "redstone_torch", "soul_torch", "lantern", "glowstone", "lava" };
        for (int i = 0; i < sources.length; i++) {
            int x = 60 + i * 24;
            server.runCommand("tp @a " + x + " -58 1 0 25");
            context.waitTicks(40);
            server.runCommand("fill " + (x - 6) + " -61 0 " + (x + 6) + " -55 18 minecraft:stone hollow");
            server.runCommand("fill " + (x - 5) + " -61 1 " + (x + 5) + " -61 17 minecraft:smooth_stone");
            server.runCommand("fill " + (x - 5) + " -60 17 " + (x + 5) + " -56 17 minecraft:white_wool");
            server.runCommand("setblock " + x + (sources[i].equals("lava") ? " -61" : " -60") + " 12 minecraft:" + sources[i]);
            context.waitTicks(100);
            Config.set("enabled", 0);
            shot(context, "dark-" + sources[i] + "-off");
            Config.set("enabled", 1);
            context.waitTicks(60);
            shot(context, "dark-" + sources[i] + "-on");
        }
    }

    private static void views(ClientGameTestContext context, String name) {
        context.waitTicks(60);
        Config.set("enabled", 0);
        shot(context, name + "-off");
        Config.set("enabled", 1);
        context.waitTicks(60);
        shot(context, name + "-on");
        Config.set("debug", 4);
        shot(context, name + "-refl");
        Config.set("debug", 3);
        shot(context, name + "-shadow");
        Config.set("debug", 0);
    }

    private static void shot(ClientGameTestContext context, String name) {
        context.waitTicks(10);
        context.takeScreenshot(name);
    }
}
