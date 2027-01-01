// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
package dev.metalrt;

/**
 * What an object does to the fluid it falls into, in SI units and free of Minecraft so it can be checked alone:
 * java -ea -cp build/classes/java/main dev.metalrt.Impact
 * An estimate for pictures: masses are guesses, and the fluid is one lump of "added mass" rather than a simulation.
 *
 * radius: of the cavity (m), height: of the splash (m), breakup: 0 a closed surface, 1 fine spray,
 * drop: typical droplet radius (m), slant: 0 straight down, 1 skimming, gForce: peak deceleration on entry.
 */
record Impact(double radius, double height, double breakup, double drop, double slant, double gForce, double energy) {
    static final double G = 9.81;

    /** density kg/m3, viscosity Pa s, surface tension N/m. */
    record Fluid(double density, double viscosity, double tension) {
        static final Fluid WATER = new Fluid(1000, 0.001, 0.072), LAVA = new Fluid(2700, 100, 0.4);
    }

    /** Speeds in m/s, mass in kg, sizes and depth in m; power scales the energy, maxHeight is approached but never passed. */
    static Impact of(Fluid f, double down, double sideways, double mass, double width, double tall, double depth,
            double power, double maxHeight) {
        double speed = Math.max(Math.hypot(down, sideways), 1e-3), slant = sideways / speed;
        // the object shares its momentum with the fluid it has to push aside, so a feather keeps next to none of its speed
        double added = f.density * 0.5 * width * width * Math.min(width, 2 * depth);
        double share = mass / (mass + added);
        // the downward energy digs the cavity; what moves along the surface mostly slides
        double useful = down * down + 0.3 * sideways * sideways;
        // scales with the object's own mass, so an anvil still beats sand once both outweigh the fluid in the way
        double fluidEnergy = 0.5 * mass * share * useful;
        // thick fluid turns motion into heat instead of waves
        double reynolds = f.density * speed * width / f.viscosity;
        fluidEnergy *= reynolds / (reynolds + 150) * power;
        // the energy it takes to hold a cavity open against gravity: pi rho g R^4 / 4
        double dug = Math.pow(4 * fluidEnergy / (Math.PI * f.density * G), 0.25);
        double radius = Math.min(dug, 2 * depth + 0.5 * width);  // a puddle has no room for more
        double fluidSpeed = share * Math.sqrt(useful);
        double weber = f.density * fluidSpeed * fluidSpeed * width / f.tension;
        double re = f.density * fluidSpeed * width / f.viscosity;
        // splashing starts near We^1/2 Re^1/4 = 57.7 (Mundo et al.)
        double breakup = Math.clamp(Math.log10(Math.max(Math.sqrt(weber) * Math.pow(re, 0.25), 1e-9) / 57.7) / 3, 0, 1);
        // pictorial: speed counts again so the drop height shows, and shallow water still throws it all
        double height = 1.7 * dug * (speed / 12) * (1 - 0.5 * slant) * (0.35 + 0.65 * breakup);
        height = maxHeight * (1 - Math.exp(-height / maxHeight));  // air drag and spray use up the rest
        // how hard it brakes shapes the spray, and adds no energy of its own
        double g = speed * speed * (1 - share) / Math.max(Math.min(tall, depth), 0.05) / G;
        double drop = Math.clamp(0.045 * radius, 0.008, 0.05) / (1 + g / 60);
        return new Impact(radius, height, breakup, drop, slant, g, 0.5 * mass * speed * speed);
    }

    /** Droplets for a new impact. Once earlier ones have used the budget up it still gets a share, or it would not show. */
    static int drops(double count, int left, int budget, int events) {
        return (int) Math.clamp(count, 0, Math.max(Math.min(left, budget / 2), budget / events));
    }

    /** Impact speed after a fall, when nothing better is known. */
    static double fallSpeed(double gravity, double distance) {
        return Math.sqrt(2 * gravity * Math.max(distance, 0));
    }

    public static void main(String[] args) {
        Fluid w = Fluid.WATER, l = Fluid.LAVA;
        var feather = of(w, 4, 0, 0.005, 0.25, 0.25, 3, 1, 4);
        var item = of(w, 8, 0, 0.3, 0.25, 0.25, 3, 1, 4);
        var stone = of(w, 8, 0, 40, 0.25, 0.25, 3, 1, 4);
        var player = of(w, 10, 0, 78, 0.6, 1.8, 3, 1, 4);
        var anvil = of(w, 25, 0, 2500, 0.98, 0.98, 3, 1, 4);
        for (var i : new Impact[] { feather, item, stone, player, anvil, of(l, 8, 0, 40, 0.25, 0.25, 3, 1, 4), of(l, 25, 0, 2500, 0.98, 0.98, 3, 1, 4) })
            System.out.printf("R %.3f m  H %.2f m  breakup %.2f  drop %.0f mm  %.1f g  %.0f J%n", i.radius, i.height, i.breakup,
                    i.drop * 1000, i.gForce, i.energy);
        assert feather.radius < 0.05 && feather.breakup == 0 : "a feather barely disturbs water";
        assert feather.radius < item.radius && item.radius < stone.radius && stone.radius < player.radius
                && player.radius < anvil.radius : "heavier hits dig deeper";
        var sand = of(w, 15, 0, 1600, 0.98, 0.98, 3, 1, 4);
        var cart = of(w, 15, 0, 81, 0.98, 0.7, 3, 1, 4);
        var heavy = of(w, 15, 0, 7800, 0.98, 0.98, 3, 1, 4);
        assert cart.radius < sand.radius && heavy.radius > 1.3 * sand.radius : "denser blocks dig clearly deeper";
        // an anvil dropped about 3, 10 and 30 blocks, in deep and in one block of water
        for (double depth : new double[] { 3, 1 }) {
            double low = of(w, 8.7, 0, 7800, 0.98, 0.98, depth, 1, 4).height, mid = of(w, 15, 0, 7800, 0.98, 0.98, depth, 1, 4).height;
            double high = of(w, 23, 0, 7800, 0.98, 0.98, depth, 1, 4).height;
            System.out.printf("anvil, depth %.0f: H %.2f %.2f %.2f m%n", depth, low, mid, high);
            assert mid > 1.35 * low && high > 1.1 * mid : "higher drops splash clearly higher";
        }
        assert of(w, 20, 0, 78, 0.6, 1.8, 3, 1, 4).height > player.height : "faster is higher";
        assert of(w, 7, 7, 78, 0.6, 1.8, 3, 1, 4).height < player.height : "shallow angles splash lower";
        assert of(w, 25, 0, 2500, 0.98, 0.98, 0.4, 1, 4).radius < anvil.radius : "shallow water has less to give";
        assert of(w, 78, 0, 1e6, 3, 3, 9, 3, 4).height <= 4 : "bounded";
        for (double v : new double[] { 2, 8, 25 })
            assert of(l, v, 0, 40, 0.25, 0.25, 3, 1, 4).height < of(w, v, 0, 40, 0.25, 0.25, 3, 1, 4).height : "lava is thicker";
        assert Double.isFinite(of(l, 0, 0, 0.001, 0.1, 0.1, 0.1, 0, 1).height) : "no impact is no NaN";
        assert drops(9000, 3000, 3000, 16) == 1500 : "one hit takes at most half";
        assert drops(9000, 0, 3000, 16) == 187 && drops(9000, -900, 3000, 16) == 187 : "a hit after big ones still sprays";
        assert drops(40, 0, 3000, 16) == 40 && drops(0, 3000, 3000, 16) == 0 : "never more than the impact throws";
        System.out.println("Impact: ok");
    }
}
// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
