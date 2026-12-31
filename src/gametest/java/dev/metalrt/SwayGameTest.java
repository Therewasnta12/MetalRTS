// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
package dev.metalrt;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Waving plants: consecutive frames with the switch on and off, and per-pass timings.
 * METALRT_PROFILE=1 METALRT_BENCH=sway ./gradlew runClientGameTest --no-daemon
 */
public class SwayGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (!"sway".equals(System.getenv("METALRT_BENCH"))) return;
        for (String s : "emAuto=0 aaMode=1 temporal=97 denoiser=1 shadows=2 lamps=1 exclusive=1 frameGen=0".split(" "))
            set(s);
        context.getInput().resizeWindow(1708, 960);
        context.runOnClient(mc -> {
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
        });
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            for (String c : new String[] { "gamemode spectator @a", "gamerule minecraft:advance_time false",
                    "weather clear", "time set 5000", "fill -8 179 -8 8 179 8 grass_block", "fill -8 180 -8 8 186 8 air",
                    "fill -4 180 1 -3 180 2 short_grass", "setblock -2 180 1 tall_grass[half=lower]",
                    "setblock -2 181 1 tall_grass[half=upper]", "setblock -1 180 1 poppy", "setblock 0 179 1 farmland",
                    "setblock 0 180 1 wheat[age=7]", "setblock 1 180 1 sunflower[half=lower]",
                    "setblock 1 181 1 sunflower[half=upper]", "setblock 2 180 1 iron_chain", "setblock 3 180 1 lantern",
                    "setblock 4 180 1 oak_leaves[persistent=true]", "tp @a 0.5 180.6 -2.5 0 18" })
                server.runCommand(c);
            context.waitTicks(400);
            for (String s : new String[] { "plantSway=1 exclusive=1", "plantSway=0 exclusive=1",
                    "plantSway=1 exclusive=0", "plantSway=0 exclusive=0" }) {
                for (String one : s.split(" ")) set(one);
                context.waitTicks(100);
                for (int i = 0; i < 4; i++) {
                    context.takeScreenshot(("sway " + s + " " + i).replace(' ', '-').replace('=', '-'));
                    context.waitTicks(1);
                }
                context.runOnClient(mc -> Native.profile());
                context.waitTicks(200);
                context.runOnClient(mc -> System.out.println("BENCH " + s + "\n" + Native.profile() + "END"));
            }
            if (MetalRT.hasFailed()) throw new AssertionError("ray tracing disabled");
        }
    }

    private static void set(String setting) {
        String[] s = setting.split("=");
        Config.set(s[0], Integer.parseInt(s[1]));
    }
}
