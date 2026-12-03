package edenmod.mods.elevators;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Game-bound elevator logic (only loaded when the game build is the exact known one).
 *
 * Parts (all use the game's elevator behaviour 35, the mod takes over its update and its "use"):
 *  - cabins ("exterior" / "interior"): stay at the floor they last stopped at;
 *  - call stations ("station"): placed on the floor right in front of a cabin, one per floor. Every station near
 *    a cabin (same shaft column) is a stop; the cabin's own floor is always a stop too.
 *  - Elevator Base Compartment modules ("module"): 7x7x4 rooms with a lift shaft. Modules stacked on the same
 *    spot form one column = one shaft with one cabin (a child part of each module; only the module whose floor
 *    range holds the cabin shows it). Every module is a stop, the built-in panel / shaft calls the cabin.
 *    The support tower of the exterior elevator (child parts) is stretched to the highest stop the same way.
 * Using a station calls the cabin to that floor. Using the cabin while standing in it rides to the other stop
 * (2 stops) or opens a list of stops (3 or more). During a ride the player is carried: gravity, collision and
 * walking are paused for the player only, and switched back on when the ride ends (or if anything goes wrong).
 */
public final class ElevatorLogic {
    private ElevatorLogic() {}

    static final float SPEED = 3.0f;          // units per second at full speed
    static final float REACH = 3.6f;          // max horizontal distance station <-> cabin centre
    public static volatile String lastInfo = "";
    /** true while a ride is in progress. */
    static volatile boolean rideActive;

    /** cabin -> current offset above its build position (kept for the whole session). */
    private static final Map<net.osaris.alchemist.d.c, Float> OFFSET = new WeakHashMap<>();
    /** parts seen by their update (fallback when a chunk lookup misses one). */
    private static final Map<net.osaris.alchemist.d.c, Boolean> SEEN = new WeakHashMap<>();

    // ride state (game thread only)
    private static net.osaris.alchemist.d.c cabin;
    private static net.osaris.alchemist.c.x rider;
    private static float baseY, fromOff, toOff, curOff, t, dur;
    private static boolean loggedPositions;

    // ---------------------------------------------------------------- roles / geometry

    static String role(net.osaris.alchemist.c.be e) {
        if (!(e instanceof net.osaris.alchemist.d.c)) return null;
        net.osaris.alchemist.d.c c = (net.osaris.alchemist.d.c) e;
        if (c.dr == null) return null;
        return ElevatorsMod.role(c.dr.uid);
    }
    static boolean isCabin(net.osaris.alchemist.c.be e) { String r = role(e); return "exterior".equals(r) || "interior".equals(r); }
    static boolean isStation(net.osaris.alchemist.c.be e) { return "station".equals(role(e)); }
    static boolean isModule(net.osaris.alchemist.c.be e) { return "module".equals(role(e)); }

    /** Height of the cabin floor's top above the cabin origin. */
    static float floorTop(net.osaris.alchemist.d.c c) { String r = role(c); return "module".equals(r) ? MOD_FLOOR : "interior".equals(r) ? 0.08f : 0.05f; }
    /** Half size of the walkable inside (square, so the build rotation does not matter). */
    static float inside(net.osaris.alchemist.d.c c) { String r = role(c); return "module".equals(r) ? MOD_IN : "interior".equals(r) ? 1.05f : 0.98f; }

    // module geometry (world units, see elevator/v6: a copy of the game's Base Compartment, Interior Door on local +Z)
    static final float LEVEL = 4.0f;          // module height = Base Compartment stacking height
    static final float MOD_STEP = 7.0f;       // module footprint (Base Compartment size)
    static final float MOD_IN = 2.2f;         // player centre inside the room/cabin (walls' inner face at 2.5)
    static final float MOD_OUT = 3.8f;        // player centre outside the walls (outer face at 3.5)
    static final float DOOR_FREE = 1.0f;      // doorway half width usable by the player (door opening is 2.44 wide)
    static final float DOOR_Z = 3.0f;         // Interior Door (leaves) plane, local +Z
    static final float DOOR_SLIDE = 2.25f;    // leaf slide in leaf model units (same as the game's Interior Door, behaviour 49)
    static final float MOD_FLOOR = 0.02f;     // cabin floor top above the compartment floor surface
    static final int CABIN_UID = "EdenElevatorCar FBX".hashCode();
    static final int PIT_UID = "EdenElevatorPit FBX".hashCode();
    static final int FLOOR_LINE = "Floor_Line_Cache_01 FBX".hashCode();
    static final int FLOOR_ANGLE = "Floor_Angle_Cache_01 FBX".hashCode();
    static final int ROOF_LINE = -1488006214, ROOF_ANGLE = 446383409;
    static final int LEAF_L = "Wall_Interior_Door_01 FBX#Door_Left".hashCode();
    static final int LEAF_R = "Wall_Interior_Door_01 FBX#Door_Right".hashCode();
    /** Ceiling pieces of the Base Compartment copy: only on the top compartment of a shaft (roof border handled before). */
    static boolean isRoof(int uid) {
        return uid == 1171394659 /* Roof_Pattern_Angle_01 */ || uid == "Roof_Cache_Angle_01 FBX".hashCode()
            || uid == -1488006214 /* Roof_Line_Cache_01 */ || uid == 446383409 /* Roof_Angle_Cache_01 */;
    }
    private static final Map<net.osaris.alchemist.d.c, Float> DOOR = new WeakHashMap<>();
    static final int TOWER_UID = "EdenElevatorTower FBX".hashCode();
    static final float CABIN_H = 2.75f;
    static final float CAB_HALF = 1.45f;      // exterior/interior cabin + tower footprint (half size)
    static final float CAB_BRIDGE = 2.6f;     // support reaches this far out of the cabin door (local +Z)       // exterior cabin + roof, tower reaches this far above the top stop

    private static final Map<net.osaris.alchemist.d.c, Object[]> COL = new WeakHashMap<>();
    private static final Map<net.osaris.alchemist.d.c, Object[]> TOP = new WeakHashMap<>();

    /** Modules stacked on the same spot as m (one shaft), lowest first. Cached ~1 s. */
    @SuppressWarnings("unchecked")
    static List<net.osaris.alchemist.d.c> column(net.osaris.alchemist.d.c m) {
        long now = System.nanoTime();
        Object[] e = COL.get(m);
        if (e != null && now - (Long) e[1] < 1_000_000_000L) {
            List<net.osaris.alchemist.d.c> l = (List<net.osaris.alchemist.d.c>) e[0];
            boolean ok = true;
            for (net.osaris.alchemist.d.c o : l) if (o.aZ && o != m) { ok = false; break; }
            if (ok) return l;
        }
        List<net.osaris.alchemist.d.c> col = new ArrayList<>();
        for (net.osaris.alchemist.d.c o : partsNear(m, m.ak.x, m.ak.z)) {
            if (isModule(o) && Math.abs(o.ak.x - m.ak.x) < 0.5f && Math.abs(o.ak.z - m.ak.z) < 0.5f) col.add(o);
        }
        if (!col.contains(m)) col.add(m);
        col.sort((a, b) -> Float.compare(a.ak.y, b.ak.y));
        COL.put(m, new Object[]{col, now});
        return col;
    }
    static net.osaris.alchemist.d.c host(net.osaris.alchemist.d.c m) { return column(m).get(0); }

    /** True when the column's cabin stands (not moving) at module m's floor. */
    static boolean cabinHere(net.osaris.alchemist.d.c m) {
        net.osaris.alchemist.d.c h = host(m);
        if (cabin == h) return false;
        return Math.abs(offsetOf(h) - (m.ak.y - h.ak.y)) < 0.3f;
    }

    /** Exterior elevator: height of the support tower (highest stop + cabin), cached ~1 s. */
    static float towerTop(net.osaris.alchemist.d.c c) {
        long now = System.nanoTime();
        Object[] t = TOP.get(c);
        if (t != null && now - (Long) t[1] < 1_000_000_000L) return (Float) t[0];
        List<Float> s = stops(c);
        float top = s.get(s.size() - 1) + CABIN_H;
        TOP.put(c, new Object[]{top, now});
        return top;
    }

    static float offsetOf(net.osaris.alchemist.d.c c) {
        if (c == cabin) return curOff;
        Float f = OFFSET.get(c);
        return f == null ? 0f : f;
    }

    static boolean playerInside(net.osaris.alchemist.d.c c, net.osaris.alchemist.c.x p, float off) {
        if (p == null || c == null) return false;
        float h = inside(c);
        float fy = c.ak.y + off + floorTop(c);
        return Math.abs(p.ak.x - c.ak.x) < h && Math.abs(p.ak.z - c.ak.z) < h && p.ak.y > fy - 0.9f && p.ak.y < fy + 1.4f;
    }

    /** Parts in the collision chunks around (x, z). */
    static List<net.osaris.alchemist.d.c> partsNear(net.osaris.alchemist.c.be at, float x, float z) {
        List<net.osaris.alchemist.d.c> out = new ArrayList<>();
        Map<Object, Boolean> chunks = new IdentityHashMap<>();
        Map<Object, Boolean> seen = new IdentityHashMap<>();
        if (at.ah != null) chunks.put(at.ah, true);
        if (at.aA != null) {
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                net.osaris.alchemist.world.r r = at.aA.getCollisionChunk(x + i * 4f, z + j * 4f);
                if (r != null && r != net.osaris.alchemist.world.ae.EMPTY) chunks.put(r, true);
            }
        }
        for (Object o : chunks.keySet()) {
            java.util.Set<net.osaris.alchemist.c.be> set = ((net.osaris.alchemist.world.r) o).aY;
            if (set == null) continue;
            synchronized (set) {
                for (net.osaris.alchemist.c.be e : set) {
                    if (e instanceof net.osaris.alchemist.d.c && !e.aZ && seen.put(e, true) == null && role(e) != null) out.add((net.osaris.alchemist.d.c) e);
                }
            }
        }
        for (net.osaris.alchemist.d.c e : new ArrayList<>(SEEN.keySet())) {
            if (e != null && !e.aZ && seen.put(e, true) == null && role(e) != null) out.add(e);
        }
        return out;
    }

    static float hdist(net.osaris.alchemist.c.be a, net.osaris.alchemist.c.be b) {
        float dx = a.ak.x - b.ak.x, dz = a.ak.z - b.ak.z;
        return (float) Math.sqrt(dx * dx + dz * dz);
    }

    /** The cabin a station belongs to: nearest cabin column within reach, built at or below the station. */
    static net.osaris.alchemist.d.c cabinFor(net.osaris.alchemist.d.c station) {
        net.osaris.alchemist.d.c best = null;
        float bd = Float.MAX_VALUE;
        for (net.osaris.alchemist.d.c e : partsNear(station, station.ak.x, station.ak.z)) {
            if (!isCabin(e) || e.ak.y > station.ak.y + 0.6f) continue;
            float d = hdist(e, station);
            if (d <= REACH && d < bd - 0.01f) { bd = d; best = e; }
        }
        return best;
    }

    /** Stops of a cabin as offsets above its build position, sorted, always starting with 0. */
    static List<Float> stops(net.osaris.alchemist.d.c c) {
        List<Float> s = new ArrayList<>();
        s.add(0f);
        if (isModule(c)) {                                   // every module of the column is a stop
            List<net.osaris.alchemist.d.c> col = column(c);
            float base = col.get(0).ak.y;
            for (net.osaris.alchemist.d.c m : col) {
                float off = Math.max(0f, m.ak.y - base);
                boolean dup = false;
                for (float f : s) if (Math.abs(f - off) < 0.75f) { dup = true; break; }
                if (!dup) s.add(off);
            }
            s.sort(null);
            return s;
        }
        for (net.osaris.alchemist.d.c e : partsNear(c, c.ak.x, c.ak.z)) {
            if (!isStation(e) || hdist(e, c) > REACH || e.ak.y < c.ak.y - 0.6f) continue;
            if (cabinFor(e) != c) continue;
            float off = Math.max(0f, e.ak.y - c.ak.y);
            boolean dup = false;
            for (float f : s) if (Math.abs(f - off) < 0.75f) { dup = true; break; }
            if (!dup) s.add(off);
        }
        s.sort(null);
        return s;
    }

    static int nearestStop(List<Float> s, float off) {
        int bi = 0;
        for (int i = 1; i < s.size(); i++) if (Math.abs(s.get(i) - off) < Math.abs(s.get(bi) - off)) bi = i;
        return bi;
    }

    static void say(String msg) {
        try { net.osaris.alchemist.i.g.e(msg); } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------- use

    /** u.c(part, user) - player used one of our parts. true = handled (game code skipped). */
    public static boolean onUse(Object behaviourObj, Object partObj, Object userObj) {
        net.osaris.alchemist.e.a_K part = (net.osaris.alchemist.e.a_K) partObj;
        net.osaris.alchemist.c.be user = (net.osaris.alchemist.c.be) userObj;
        if (part == null || part.a == null || part.a.dr == null) return false;
        String owner = ElevatorsMod.owner(part.a.dr.uid);
        if (owner == null) return false;                              // not ours: vanilla behaviour
        if (user != net.osaris.alchemist.u.Z) return true;            // only the local player rides
        if (!edenmod.api.ModApi.isOn(owner)) {
            say("Elevators are switched off in the mod menu (F8 or /mods)");
            return true;
        }
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        net.osaris.alchemist.d.c c = part.a;
        if (!loggedPositions) {
            loggedPositions = true;
            edenmod.loader.Log.info(String.format(java.util.Locale.ROOT, "Elevator use: part %s at %.2f %.2f %.2f facing %.2f %.2f, player at %.2f %.2f %.2f",
                    role(c), c.ak.x, c.ak.y, c.ak.z, c.at.x, c.at.z, p.ak.x, p.ak.y, p.ak.z));
        }
        if (cabin != null) { say("The elevator is moving"); return true; }
        if (isModule(c)) {
            net.osaris.alchemist.d.c h = host(c);
            List<Float> s = stops(h);
            float cur = offsetOf(h);
            if (s.size() < 2) { say("Stack another Elevator Base Compartment on top of this one to add a floor"); return true; }
            if (playerInside(h, p, cur)) {
                int ci = nearestStop(s, cur);
                if (s.size() == 2) { startRide(h, s.get(1 - ci), true); return true; }
                part.o = false;
                net.osaris.alchemist.i.l.a(new StopUI(h, s, ci));
                return true;
            }
            // call panel / shaft used from a floor: bring the cabin to the floor the player is on
            float target = s.get(nearestStop(s, p.ak.y - h.ak.y - floorTop(h)));
            if (Math.abs(cur - target) < 0.05f) say("The elevator is here. Walk in and use it to ride");
            else { startRide(h, target, false); say("Elevator called"); }
            return true;
        }
        if (isStation(c)) {
            net.osaris.alchemist.d.c cab = cabinFor(c);
            if (cab == null) { say("No elevator here. Place the call station on the floor right in front of an elevator."); return true; }
            List<Float> s = stops(cab);
            float target = s.get(nearestStop(s, Math.max(0f, c.ak.y - cab.ak.y)));
            float cur = offsetOf(cab);
            if (Math.abs(cur - target) < 0.05f) { say("The elevator is here"); return true; }
            startRide(cab, target, playerInside(cab, p, cur));
            return true;
        }
        // a cabin
        List<Float> s = stops(c);
        float cur = offsetOf(c);
        if (s.size() < 2) {
            say("Place an Elevator Call Station on the floor in front of the elevator on each floor you want to stop at.");
            return true;
        }
        if (!playerInside(c, p, cur)) {
            // used from outside: call it to the floor the player is on
            float target = s.get(nearestStop(s, p.ak.y - c.ak.y - floorTop(c)));
            if (Math.abs(cur - target) < 0.05f) say("Walk in and use the elevator to ride");
            else startRide(c, target, false);
            return true;
        }
        int ci = nearestStop(s, cur);
        if (s.size() == 2) { startRide(c, s.get(1 - ci), true); return true; }
        part.o = false;
        net.osaris.alchemist.i.l.a(new StopUI(c, s, ci));
        return true;
    }

    /** Called by the stop list window. */
    static void rideTo(net.osaris.alchemist.d.c c, float off) {
        if (cabin != null || c == null || c.aZ) return;
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        startRide(c, off, playerInside(c, p, offsetOf(c)));
    }

    static void startRide(net.osaris.alchemist.d.c c, float targetOff, boolean carry) {
        if (cabin != null || c == null) return;
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        float from = offsetOf(c);
        float dist = Math.abs(targetOff - from);
        if (dist < 0.05f) return;
        cabin = c;
        rider = carry ? p : null;
        baseY = c.ak.y;
        fromOff = from; toOff = targetOff; curOff = from;
        dur = Math.max(1.2f, dist / SPEED + 0.8f);
        t = 0f;
        if (rider != null) {
            rider.C = false;                     // no gravity/collision/walking for the player while riding
            if (rider.al != null) rider.al.setZero();
        }
        rideActive = true;
        lastInfo = String.format(java.util.Locale.ROOT, "%s ride %.2f -> %.2f in %.1fs%s", role(c), fromOff, toOff, dur, rider != null ? " with player" : "");
        edenmod.loader.Log.info("Elevator " + lastInfo);
    }

    // ---------------------------------------------------------------- per frame / per update

    /** Start of every frame (EdenMod.onFrame). */
    public static void frame() {
        doors();
        try { links(); } catch (Throwable th) { if (!linkErr) { linkErr = true; edenmod.loader.Log.error("Compartment connections failed", th); } }
        if (cabin != null) {
            net.osaris.alchemist.c.x p = rider;
            try {
                if (cabin.aZ || (p != null && (p != net.osaris.alchemist.u.Z || p.aZ))) { finish(false); return; }
                float dt = com.badlogic.gdx.Gdx.graphics == null ? 0.016f : Math.min(0.1f, com.badlogic.gdx.Gdx.graphics.getDeltaTime());
                t += dt;
                float k = Math.min(1f, t / dur);
                float e = k * k * (3f - 2f * k);                  // ease in/out
                curOff = fromOff + (toOff - fromOff) * e;
                if (!isModule(cabin)) cabin.dL.set(0f, curOff, 0f);
                if (p != null) {
                    p.C = false;
                    p.ak.y = baseY + curOff + floorTop(cabin) + 0.02f;
                    p.cB = p.ak.y;
                    if (p.al != null) p.al.setZero();
                }
                else ceilingGuard();                               // cabin called without a rider: shaft stays closed
                if (k >= 1f) finish(true);
            } catch (Throwable th) {
                finish(false);
                throw th;
            }
            return;
        }
        support();
        moduleGuard();
        ceilingGuard();
    }

    // (0.6.5) solid cabin roofs / closed shafts vertically (the cabin and roof pieces have no real collision)
    static final float PLAYER_H = 1.85f;      // player height (game: 1.8) + a little
    static final float CAR_ROOF = 2.80f;      // Elevator Base Compartment car: ceiling underside above the cabin base
    static final float CAR_TOP = 2.92f, CAR_BOTTOM = -0.13f, CAR_HALF = 2.5f;
    static final float MOD_CEIL = 3.01f, MOD_ROOF = 3.51f, MOD_HALF = 3.5f;   // top compartment ceiling / roof surface
    static final float EXT_ROOF = 2.30f, EXT_TOP = 2.40f, EXT_HALF = 1.1f;     // Exterior Elevator cabin
    static final float INT_ROOF = 2.71f, INT_TOP = 2.85f, INT_HALF = 1.2f;     // Interior Elevator cabin

    /** Keeps the player's head below a ceiling at y (feet at most y - PLAYER_H); stops upward speed. */
    private static void headBelow(net.osaris.alchemist.c.x p, float ceil) {
        float max = ceil - PLAYER_H;
        if (p.ak.y > max) p.ak.y = max;
        if (p.al != null && p.al.y > 0f) p.al.y = 0f;
    }

    /**
     * Vertical walls of our elevators: no flying / jumping up through a cabin roof or the roof of the top compartment,
     * no flying up into the empty shaft above (or below) the Elevator Base Compartment cabin, and landing on the roofs.
     */
    private static void ceilingGuard() {
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        if (p == null || p.aZ || !p.C) return;
        for (net.osaris.alchemist.d.c c : new ArrayList<>(SEEN.keySet())) {
            if (c == null || c.aZ) continue;
            float dx = p.ak.x - c.ak.x, dz = p.ak.z - c.ak.z;
            if (Math.abs(dx) > 6f || Math.abs(dz) > 6f) continue;
            String r = role(c);
            float[] l = local(c, dx, dz);
            float ax = Math.abs(l[0]), az = Math.abs(l[1]);
            if ("module".equals(r)) {
                List<net.osaris.alchemist.d.c> col = column(c);
                if (col.get(0) != c) continue;                        // once per column (from its lowest compartment)
                net.osaris.alchemist.d.c top = col.get(col.size() - 1);
                float y = p.ak.y;
                if (y < c.ak.y - 1f || y > top.ak.y + MOD_ROOF + 1f) continue;
                float roof = top.ak.y + MOD_ROOF;
                if (ax < MOD_HALF && az < MOD_HALF && y > roof - 0.7f) { stand(p, roof); continue; }   // land on the roof
                if (ax >= CAR_HALF || az >= CAR_HALF) continue;     // walls / door passage: moduleGuard
                float yc = c.ak.y + offsetOf(c);                      // cabin base (= floor surface of its stop)
                if (y >= yc - 0.6f && y < yc + CAR_TOP - 0.2f) headBelow(p, yc + CAR_ROOF);                 // in the cabin
                else if (y >= yc + CAR_TOP - 0.2f) headBelow(p, top.ak.y + MOD_CEIL);                     // shaft above it
                else if (y + PLAYER_H > yc + CAR_BOTTOM) headBelow(p, yc + CAR_BOTTOM);                   // shaft below it
                continue;
            }
            boolean ext = "exterior".equals(r);
            if (!ext && !"interior".equals(r)) continue;
            float half = ext ? EXT_HALF : INT_HALF;
            if (ax >= half || az >= half) continue;
            float yc = c.ak.y + offsetOf(c);
            float y = p.ak.y;
            float topY = yc + (ext ? EXT_TOP : INT_TOP);
            if (y > topY - 0.7f && y < topY + 1f) { stand(p, topY); continue; }                            // land on the roof
            if (y >= yc - 0.6f && y < topY - 0.7f) headBelow(p, yc + (ext ? EXT_ROOF : INT_ROOF));         // inside
        }
    }

    /** Keeps the player standing on a cabin floor that is above the ground (upper floors / open shaft). */
    private static void support() {
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        if (p == null || p.aZ || !p.C || OFFSET.isEmpty()) return;
        for (Map.Entry<net.osaris.alchemist.d.c, Float> en : OFFSET.entrySet()) {
            net.osaris.alchemist.d.c c = en.getKey();
            float off = en.getValue();
            if (c == null || c.aZ || off < 0.3f) continue;
            float h = inside(c);
            if (isModule(c)) {
                if (Math.abs(p.ak.x - c.ak.x) >= h || Math.abs(p.ak.z - c.ak.z) >= h) continue;
            } else {
                // whole cabin floor plus a bridge out of the door (local +Z), so the gap between the cabin
                // and the floor around the shaft can't swallow the player when walking in or out
                float[] l = local(c, p.ak.x - c.ak.x, p.ak.z - c.ak.z);
                if (Math.abs(l[0]) >= CAB_HALF || l[1] <= -CAB_HALF || l[1] >= CAB_BRIDGE) continue;
            }
            stand(p, c.ak.y + off + floorTop(c));
            return;
        }
    }

    /**
     * Holds the player on a cabin / compartment floor that has no real collision and tells the game they stand on
     * the ground (be.ap). Without ap the game uses its in-air movement (slow speed changes = sliding like on ice).
     */
    private static boolean stand(net.osaris.alchemist.c.x p, float fy) {
        if (p.al != null && p.al.y > 0.5f) return false;              // jumping up: let them
        if (p.ak.y >= fy + 0.08f || p.ak.y <= fy - 0.7f) return false;
        if (p.ak.y < fy) p.ak.y = fy;
        if (p.al != null && p.al.y < 0f) p.al.y = 0f;
        p.ap = true;
        return true;
    }

    /** End of the elevator behaviour's update for any of our parts: cabins stay where they are, stations stay put. */
    public static void tick(Object behaviourObj, Object partObj) {
        net.osaris.alchemist.e.a_K part = (net.osaris.alchemist.e.a_K) partObj;
        if (part == null || part.a == null) return;
        net.osaris.alchemist.d.c c = part.a;
        String r = role(c);
        if (r == null) return;
        SEEN.put(c, Boolean.TRUE);
        if ("station".equals(r)) { c.dL.setZero(); return; }
        if ("module".equals(r)) {
            c.dL.setZero();
            if (c != cabin && !OFFSET.containsKey(c) && host(c) == c) initialOffset(c);
            return;
        }
        if (c == cabin) { c.dL.set(0f, curOff, 0f); return; }
        Float off = OFFSET.get(c);
        if (off == null) off = initialOffset(c);
        c.dL.set(0f, off, 0f);
        support();
    }

    // ---------------------------------------------------------------- module / tower child parts

    // BEGIN SLOTS (generated by elevator/v7/mkdesc7.py: partUid,type,index,variant | offsetX,Y,Z,angleX,angleY)
    static final int[] SL_I = {-626367293,0,0,0,-1374966286,0,0,0,1609951593,0,0,14,-626367293,0,1,0,-1374966286,0,1,0,1609951593,0,1,14,-626367293,0,4,0,-1374966286,0,4,0,1609951593,0,4,14,-1113692844,0,5,13,1883515273,0,5,13,-1734907686,0,5,13,-1867797844,1,7,0,-1548473352,1,7,1,-929458763,1,7,1,-1548473352,1,7,2,-929458763,1,7,2,1689226577,1,7,3,-1867797844,1,8,0,-1548473352,1,8,1,-929458763,1,8,1,-1548473352,1,8,2,-929458763,1,8,2,1689226577,1,8,3,-1867797844,1,9,0,-1548473352,1,9,1,-929458763,1,9,1,-1548473352,1,9,2,-929458763,1,9,2,1689226577,1,9,3,-1867797844,1,10,0,-1548473352,1,10,1,-929458763,1,10,1,-1548473352,1,10,2,-929458763,1,10,2,1689226577,1,10,3,1171394659,2,7,0,1071311985,2,7,0,929687255,2,7,1,806643045,2,7,1,929687255,2,7,2,806643045,2,7,2,1171394659,2,7,3,1071311985,2,7,3,1171394659,2,8,0,1071311985,2,8,0,929687255,2,8,1,806643045,2,8,1,929687255,2,8,2,806643045,2,8,2,1171394659,2,8,3,1071311985,2,8,3,1171394659,2,9,0,1071311985,2,9,0,929687255,2,9,1,806643045,2,9,1,929687255,2,9,2,806643045,2,9,2,1171394659,2,9,3,1071311985,2,9,3,1171394659,2,10,0,1071311985,2,10,0,929687255,2,10,1,806643045,2,10,1,929687255,2,10,2,806643045,2,10,2,1171394659,2,10,3,1071311985,2,10,3,-1488006214,3,0,0,-391969090,3,0,1,-2135147892,3,0,1,-391969090,3,0,1,-2135147892,3,0,1,-1488006214,3,1,0,-391969090,3,1,1,-2135147892,3,1,1,-391969090,3,1,1,-2135147892,3,1,1,-1488006214,3,4,0,-391969090,3,4,1,-2135147892,3,4,1,-391969090,3,4,1,-2135147892,3,4,1,-1488006214,3,5,0,-391969090,3,5,1,-2135147892,3,5,1,-391969090,3,5,1,-2135147892,3,5,1,446383409,4,7,0,-1487082693,4,7,1,-1487082693,4,7,2,447306930,4,7,3,446383409,4,8,0,-1487082693,4,8,1,-1487082693,4,8,2,447306930,4,8,3,446383409,4,9,0,-1487082693,4,9,1,-1487082693,4,9,2,447306930,4,9,3,446383409,4,10,0,-1487082693,4,10,1,-1487082693,4,10,2,447306930,4,10,3,1047545010,6,0,0,-1488006214,6,0,1,624710342,6,0,2,-1213443858,6,0,2,624710342,6,0,2,-1213443858,6,0,2,1047545010,6,1,0,-1488006214,6,1,1,624710342,6,1,2,-1213443858,6,1,2,624710342,6,1,2,-1213443858,6,1,2,1047545010,6,4,0,-1488006214,6,4,1,624710342,6,4,2,-1213443858,6,4,2,624710342,6,4,2,-1213443858,6,4,2,1047545010,6,5,0,-1488006214,6,5,1,624710342,6,5,2,-1213443858,6,5,2,624710342,6,5,2,-1213443858,6,5,2,1739060025,7,7,0,1048468531,7,7,1,1048468531,7,7,2,1739983546,7,7,3,446383409,7,7,4,-1487082693,7,7,5,-1487082693,7,7,6,447306930,7,7,7,1739060025,7,8,0,1048468531,7,8,1,1048468531,7,8,2,1739983546,7,8,3,446383409,7,8,4,-1487082693,7,8,5,-1487082693,7,8,6,447306930,7,8,7,1739060025,7,9,0,1048468531,7,9,1,1048468531,7,9,2,1739983546,7,9,3,446383409,7,9,4,-1487082693,7,9,5,-1487082693,7,9,6,447306930,7,9,7,1739060025,7,10,0,1048468531,7,10,1,1048468531,7,10,2,1739983546,7,10,3,446383409,7,10,4,-1487082693,7,10,5,-1487082693,7,10,6,447306930,7,10,7};
    static final float[] SL_F = {-2.5f,0.009f,-2.5f,0.0f,90.0f,-2.5f,0.009f,-2.5f,0.0f,90.0f,-2.5f,0.009f,-2.5f,0.0f,90.0f,2.5f,0.009f,2.5f,0.0f,270.0f,2.5f,0.009f,2.5f,0.0f,270.0f,2.5f,0.009f,2.5f,0.0f,270.0f,2.5f,0.009f,-2.5f,0.0f,0.0f,2.5f,0.009f,-2.5f,0.0f,0.0f,2.5f,0.009f,-2.5f,0.0f,0.0f,-2.5f,0.009f,3.5f,0.0f,180.0f,0.0f,0.039f,3.0f,0.0f,180.0f,0.0f,0.039f,3.0f,0.0f,180.0f,-2.5f,0.009f,-2.5f,0.0f,270.0f,-2.5f,0.009f,-3.5f,0.0f,0.0f,-2.5f,0.009f,-3.5f,0.0f,0.0f,-3.5f,0.009f,-3.5f,0.0f,90.0f,-3.5f,0.009f,-3.5f,0.0f,90.0f,-3.5f,0.009f,-3.5f,0.0f,90.0f,2.5f,0.009f,-2.5f,0.0f,180.0f,3.5f,0.009f,-3.5f,0.0f,0.0f,3.5f,0.009f,-3.5f,0.0f,0.0f,3.5f,0.009f,-2.5f,0.0f,270.0f,3.5f,0.009f,-2.5f,0.0f,270.0f,3.5f,0.009f,-3.5f,0.0f,0.0f,2.5f,0.009f,2.5f,0.0f,90.0f,2.5f,0.009f,3.5f,0.0f,180.0f,2.5f,0.009f,3.5f,0.0f,180.0f,3.5f,0.009f,3.5f,0.0f,270.0f,3.5f,0.009f,3.5f,0.0f,270.0f,3.5f,0.009f,3.5f,0.0f,270.0f,-2.5f,0.009f,2.5f,0.0f,0.0f,-3.5f,0.009f,3.5f,0.0f,180.0f,-3.5f,0.009f,3.5f,0.0f,180.0f,-3.5f,0.009f,2.5f,0.0f,90.0f,-3.5f,0.009f,2.5f,0.0f,90.0f,-3.5f,0.009f,3.5f,0.0f,180.0f,-0.0f,3.009f,0.0f,0.0f,270.0f,-0.0f,3.009f,0.0f,0.0f,270.0f,-2.5f,3.009f,-2.5f,0.0f,90.0f,-2.5f,3.009f,-2.5f,0.0f,90.0f,0.0f,3.009f,-2.5f,0.0f,0.0f,0.0f,3.009f,-2.5f,0.0f,0.0f,-2.5f,3.009f,-2.5f,0.0f,90.0f,-2.5f,3.009f,-2.5f,0.0f,90.0f,0.0f,3.009f,0.0f,0.0f,180.0f,0.0f,3.009f,0.0f,0.0f,180.0f,0.0f,3.009f,-2.5f,0.0f,90.0f,0.0f,3.009f,-2.5f,0.0f,90.0f,2.5f,3.009f,-2.5f,0.0f,0.0f,2.5f,3.009f,-2.5f,0.0f,0.0f,2.5f,3.009f,-2.5f,0.0f,0.0f,2.5f,3.009f,-2.5f,0.0f,0.0f,0.0f,3.009f,0.0f,0.0f,90.0f,0.0f,3.009f,0.0f,0.0f,90.0f,2.5f,3.009f,2.5f,0.0f,270.0f,2.5f,3.009f,2.5f,0.0f,270.0f,2.5f,3.009f,0.0f,0.0f,0.0f,2.5f,3.009f,0.0f,0.0f,0.0f,2.5f,3.009f,2.5f,0.0f,270.0f,2.5f,3.009f,2.5f,0.0f,270.0f,0.0f,3.009f,0.0f,0.0f,0.0f,0.0f,3.009f,0.0f,0.0f,0.0f,-2.5f,3.009f,0.0f,0.0f,90.0f,-2.5f,3.009f,0.0f,0.0f,90.0f,0.0f,3.009f,0.0f,0.0f,0.0f,0.0f,3.009f,0.0f,0.0f,0.0f,-2.5f,3.009f,2.5f,0.0f,180.0f,-2.5f,3.009f,2.5f,0.0f,180.0f,-2.5f,3.009f,-2.5f,0.0f,90.0f,-2.5f,3.009f,2.5f,0.0f,270.0f,-2.5f,3.009f,2.5f,0.0f,270.0f,-2.5f,3.009f,0.0f,0.0f,270.0f,-2.5f,3.009f,0.0f,0.0f,270.0f,2.5f,3.009f,2.5f,0.0f,270.0f,2.5f,3.009f,-2.5f,0.0f,90.0f,2.5f,3.009f,-2.5f,0.0f,90.0f,2.5f,3.009f,0.0f,0.0f,90.0f,2.5f,3.009f,0.0f,0.0f,90.0f,2.5f,3.009f,-2.5f,0.0f,0.0f,-2.5f,3.009f,-2.5f,0.0f,180.0f,-2.5f,3.009f,-2.5f,0.0f,180.0f,0.0f,3.009f,-2.5f,0.0f,180.0f,0.0f,3.009f,-2.5f,0.0f,180.0f,-2.5f,3.009f,2.5f,0.0f,180.0f,2.5f,3.009f,2.5f,0.0f,0.0f,2.5f,3.009f,2.5f,0.0f,0.0f,0.0f,3.009f,2.5f,0.0f,0.0f,0.0f,3.009f,2.5f,0.0f,0.0f,-2.5f,3.009f,-2.5f,0.0f,270.0f,-2.5f,3.009f,-2.5f,0.0f,0.0f,-2.5f,3.009f,-3.5f,0.0f,90.0f,-3.5f,3.009f,-3.5f,0.0f,90.0f,2.5f,3.009f,-2.5f,0.0f,180.0f,3.5f,3.009f,-2.5f,0.0f,0.0f,2.5f,3.009f,-2.5f,0.0f,270.0f,3.5f,3.009f,-3.5f,0.0f,0.0f,2.5f,3.009f,2.5f,0.0f,90.0f,2.5f,3.009f,2.5f,0.0f,180.0f,2.5f,3.009f,3.5f,0.0f,270.0f,3.5f,3.009f,3.5f,0.0f,270.0f,-2.5f,3.009f,2.5f,0.0f,0.0f,-3.5f,3.009f,2.5f,0.0f,180.0f,-2.5f,3.009f,2.5f,0.0f,90.0f,-3.5f,3.009f,3.5f,0.0f,180.0f,-2.5f,0.009f,2.5f,180.0f,90.0f,-2.5f,0.009f,2.5f,180.0f,90.0f,-2.5f,-0.491f,2.5f,0.0f,270.0f,-2.5f,-0.491f,2.5f,0.0f,270.0f,-2.5f,-0.491f,0.0f,0.0f,270.0f,-2.5f,-0.491f,0.0f,0.0f,270.0f,2.5f,0.009f,-2.5f,180.0f,270.0f,2.5f,0.009f,-2.5f,180.0f,270.0f,2.5f,-0.491f,-2.5f,0.0f,90.0f,2.5f,-0.491f,-2.5f,0.0f,90.0f,2.5f,-0.491f,0.0f,0.0f,90.0f,2.5f,-0.491f,0.0f,0.0f,90.0f,-2.5f,0.009f,-2.5f,180.0f,180.0f,-2.5f,0.009f,-2.5f,180.0f,180.0f,-2.5f,-0.491f,-2.5f,0.0f,180.0f,-2.5f,-0.491f,-2.5f,0.0f,180.0f,0.0f,-0.491f,-2.5f,0.0f,180.0f,0.0f,-0.491f,-2.5f,0.0f,180.0f,2.5f,0.009f,2.5f,180.0f,0.0f,2.5f,0.009f,2.5f,180.0f,0.0f,2.5f,-0.491f,2.5f,0.0f,0.0f,2.5f,-0.491f,2.5f,0.0f,0.0f,0.0f,-0.491f,2.5f,0.0f,0.0f,0.0f,-0.491f,2.5f,0.0f,0.0f,-2.5f,0.009f,-2.5f,180.0f,0.0f,-3.5f,0.009f,-2.5f,180.0f,180.0f,-2.5f,0.009f,-2.5f,180.0f,90.0f,-3.5f,0.009f,-3.5f,180.0f,180.0f,-2.5f,0.009f,-2.5f,180.0f,0.0f,-3.5f,0.009f,-2.5f,180.0f,180.0f,-2.5f,0.009f,-2.5f,180.0f,90.0f,-3.5f,0.009f,-3.5f,180.0f,180.0f,2.5f,0.009f,-2.5f,180.0f,90.0f,2.5f,0.009f,-2.5f,180.0f,180.0f,2.5f,0.009f,-3.5f,180.0f,270.0f,3.5f,0.009f,-3.5f,180.0f,270.0f,2.5f,0.009f,-2.5f,180.0f,90.0f,2.5f,0.009f,-2.5f,180.0f,180.0f,2.5f,0.009f,-3.5f,180.0f,270.0f,3.5f,0.009f,-3.5f,180.0f,270.0f,2.5f,0.009f,2.5f,180.0f,180.0f,3.5f,0.009f,2.5f,180.0f,0.0f,2.5f,0.009f,2.5f,180.0f,270.0f,3.5f,0.009f,3.5f,180.0f,0.0f,2.5f,0.009f,2.5f,180.0f,180.0f,3.5f,0.009f,2.5f,180.0f,0.0f,2.5f,0.009f,2.5f,180.0f,270.0f,3.5f,0.009f,3.5f,180.0f,0.0f,-2.5f,0.009f,2.5f,180.0f,270.0f,-2.5f,0.009f,2.5f,180.0f,0.0f,-2.5f,0.009f,3.5f,180.0f,90.0f,-3.5f,0.009f,3.5f,180.0f,90.0f,-2.5f,0.009f,2.5f,180.0f,270.0f,-2.5f,0.009f,2.5f,180.0f,0.0f,-2.5f,0.009f,3.5f,180.0f,90.0f,-3.5f,0.009f,3.5f,180.0f,90.0f};
    // END SLOTS

    static final int S_WALL = 0, S_CORNER = 1, S_ROOFQ = 2, S_RIM = 3, S_RIMC = 4, S_EDGE = 6, S_EDGEC = 7;
    static final int IWALL_VAR = 14;            // "Interior Wall" variant of the wall slot (partition towards a neighbour)
    private static final int[] NOSLOT = new int[0];
    private static final Map<Object, int[]> SLOT_OF = new java.util.concurrent.ConcurrentHashMap<>();
    /** Slot (type, index, variant) of one of our module children, from the generated table; NOSLOT for our own parts. */
    static int[] slotOf(net.osaris.alchemist.descriptors.AssembledPart a) {
        int[] r = SLOT_OF.get(a);
        if (r != null) return r;
        r = NOSLOT;
        for (int k = 0; k < SL_I.length / 4; k++) {
            if (SL_I[k * 4] != a.partUid) continue;
            if (Math.abs(SL_F[k * 5] - a.offsetX) > 0.01f || Math.abs(SL_F[k * 5 + 1] - a.offsetY) > 0.01f || Math.abs(SL_F[k * 5 + 2] - a.offsetZ) > 0.01f) continue;
            if (Math.abs(SL_F[k * 5 + 3] - a.angleX) > 0.5f) continue;
            float da = Math.abs(((SL_F[k * 5 + 4] - a.angleY) % 360f + 540f) % 360f - 180f);
            if (da > 0.5f) continue;
            r = new int[]{SL_I[k * 4 + 1], SL_I[k * 4 + 2], SL_I[k * 4 + 3]};
            break;
        }
        SLOT_OF.put(a, r);
        return r;
    }
    /** Corner variant like b.i.b(): 1 = neighbour on the X side, 2 = on the Z side, 3 = both. nb bits = 1 << side (0,1,4,5). */
    static int corner(int i, int nb) {
        boolean n0 = (nb & 1) != 0, n1 = (nb & 2) != 0, n4 = (nb & 16) != 0, n5 = (nb & 32) != 0;
        if (i == 7 && n4 && n0 || i == 8 && n4 && n1 || i == 9 && n1 && n5 || i == 10 && n0 && n5) return 3;
        if ((i == 7 || i == 10) && n0 || (i == 8 || i == 9) && n1) return 1;
        if ((i == 7 || i == 8) && n4 || (i == 9 || i == 10) && n5) return 2;
        return 0;
    }
    static boolean slotVisible(int t, int i, int v, int nb, boolean ground, boolean top) {
        boolean has = (nb & (1 << i)) != 0;
        switch (t) {
            case S_WALL:
                if (i == 5) return true;                      // Interior Door side
                return v == IWALL_VAR ? has : !has;           // outer wall, or the partition wall towards a neighbour
            case S_CORNER: case S_RIMC: return v == corner(i, nb);
            case S_ROOFQ: return top && v == corner(i, nb);   // ceiling only on the top compartment (shaft open inside)
            case S_EDGEC: return v == corner(i, nb) + (ground ? 0 : 4);
            case S_RIM: return v == (has ? 1 : 0);
            case S_EDGE: return v == (has ? 2 : ground ? 0 : 1);
            default: return true;
        }
    }
    private static final Map<net.osaris.alchemist.d.c, Integer> NB = new WeakHashMap<>();
    static int neighbours(net.osaris.alchemist.d.c m) { Integer n = NB.get(m); return n == null ? 0 : n; }
    /** World (x, z) step to the compartment beside module m on local side 0 (-X), 1 (+X), 4 (-Z) or 5 (+Z, Interior Door). */
    static float[] sideStep(net.osaris.alchemist.d.c m, int side) {
        float[] d = doorDir(m);
        float dx, dz;
        switch (side) {
            case 0: dx = -d[1]; dz = d[0]; break;
            case 1: dx = d[1]; dz = -d[0]; break;
            case 4: dx = -d[0]; dz = -d[1]; break;
            default: dx = d[0]; dz = d[1];
        }
        return new float[]{Math.round(dx) * MOD_STEP, Math.round(dz) * MOD_STEP};
    }
    /** Which sides of module m have a game compartment or another elevator compartment right beside it (same floor). */
    static int computeNeighbours(net.osaris.alchemist.d.c m) {
        int nb = 0;
        for (int side : new int[]{0, 1, 4, 5}) {
            float[] st = sideStep(m, side);
            float tx = m.ak.x + st[0], tz = m.ak.z + st[1];
            boolean found = !compartmentsAt(tx, tz, m.ak.y).isEmpty();
            if (!found) for (net.osaris.alchemist.d.c o : new ArrayList<>(SEEN.keySet())) {
                if (o == null || o == m || o.aZ || !isModule(o)) continue;
                if (Math.abs(o.ak.x - tx) < 0.3f && Math.abs(o.ak.z - tz) < 0.3f && Math.abs(o.ak.y - m.ak.y) < 0.3f) { found = true; break; }
            }
            if (found) nb |= 1 << side;
        }
        return nb;
    }

    private static void hide(com.badlogic.gdx.math.Matrix4 m) {
        m.translate(0f, -4000f, 0f);
        m.scale(0.0001f, 0.0001f, 0.0001f);
    }

    /** u.a(part, matrix) for every part of our pieces (render and collider matrix, every frame). */
    public static void matrix(Object behaviourObj, Object partObj, Object matrixObj) {
        net.osaris.alchemist.e.a_K part = (net.osaris.alchemist.e.a_K) partObj;
        if (part == null || part.a == null || part.h == null || part == part.a.dB) return;
        net.osaris.alchemist.d.c c = part.a;
        String r = role(c);
        if (r == null) return;
        com.badlogic.gdx.math.Matrix4 m = (com.badlogic.gdx.math.Matrix4) matrixObj;
        int uid = part.h.partUid;
        if ("module".equals(r)) {
            List<net.osaris.alchemist.d.c> col = column(c);
            net.osaris.alchemist.d.c h = col.get(0);
            float local = offsetOf(h) - (c.ak.y - h.ak.y);
            if (uid == LEAF_L || uid == LEAF_R) {            // Interior Door leaves slide open while the cabin waits here
                Float o = DOOR.get(c);
                if (o != null && o > 0.001f) m.translate((uid == LEAF_L ? -DOOR_SLIDE : DOOR_SLIDE) * o, 0f, 0f);
                return;
            }
            if (uid == PIT_UID) { if (c != h) hide(m); return; }
            // (0.6.4) the game's Base Compartment pieces: every slot variant is a child; show the one the game would pick
            // (b.i.b()) for this compartment's neighbours (real compartments / elevator compartments beside it), stacking and top.
            int[] sl = slotOf(part.h);
            if (sl.length == 3) {
                if (!slotVisible(sl[0], sl[1], sl[2], neighbours(c), c == h, c == col.get(col.size() - 1))) hide(m);
                return;
            }
            if (uid == CABIN_UID) {
                int i = col.indexOf(c);
                float next = i >= 0 && i + 1 < col.size() ? col.get(i + 1).ak.y - c.ak.y : Float.MAX_VALUE;
                if (local > -0.01f && local < next - 0.01f) { if (local != 0f) m.translate(0f, local, 0f); }
                else hide(m);
            }
            return;
        }
        if ("exterior".equals(r) && uid == TOWER_UID) {
            if (part.h.offsetY > towerTop(c) - 0.05f) { hide(m); return; }
            float dy = c.dL.y;                               // the cabin moves the whole piece: keep the tower on the ground
            if (dy != 0f) m.translate(0f, -dy, 0f);
        }
    }

    private static float lpx, lpz;
    private static boolean lp;

    /** World offset -> module local coordinates (local +Z = Interior Door side). Same yaw as be.h(): 270 - angle(-at.x, -at.z). */
    private static float[] local(net.osaris.alchemist.d.c m, float wx, float wz) {
        double yaw = Math.toRadians(270.0 - Math.toDegrees(Math.atan2(-m.at.z, -m.at.x)));
        float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
        return new float[]{c * wx - s * wz, s * wx + c * wz};
    }

    /** Opens/closes the Interior Door of every module (open while the cabin waits on that floor and the player is near). */
    private static void doors() {
        if (SEEN.isEmpty()) return;
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        float dt = com.badlogic.gdx.Gdx.graphics == null ? 0.016f : Math.min(0.1f, com.badlogic.gdx.Gdx.graphics.getDeltaTime());
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m)) continue;
            boolean want = false;
            if (p != null && !p.aZ && cabinHere(m)) {
                float[] l = local(m, p.ak.x - m.ak.x, p.ak.z - m.ak.z);
                float dz = l[1] - DOOR_Z;
                want = p.ak.y > m.ak.y - 0.8f && p.ak.y < m.ak.y + 2.6f
                        && ((Math.abs(l[0]) < 2.6f && Math.abs(dz) < 2.6f) || (Math.abs(l[0]) < MOD_IN + 0.2f && Math.abs(l[1]) < MOD_IN + 0.2f));
            }
            Float o = DOOR.get(m);
            float cur = o == null ? 0f : o;
            float nxt = want ? Math.min(1f, cur + dt * 2.2f) : Math.max(0f, cur - dt * 2.2f);
            if (o == null || nxt != cur) DOOR.put(m, nxt);
        }
    }

    /** Module walls, floors and the Interior Door (mod pieces only collide by points, so the rooms are guarded here). */
    private static void moduleGuard() {
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        if (p == null || p.aZ || !p.C) { lp = false; return; }
        float nx = p.ak.x, nz = p.ak.z;
        if (lp && Math.abs(nx - lpx) + Math.abs(nz - lpz) < 2f && blocked(p, nx, nz)) {
            // slide along the wall instead of stopping dead: keep the part of the step that is allowed
            if (!blocked(p, nx, lpz)) { p.ak.z = lpz; if (p.al != null) p.al.z = 0f; }
            else if (!blocked(p, lpx, nz)) { p.ak.x = lpx; if (p.al != null) p.al.x = 0f; }
            else { p.ak.x = lpx; p.ak.z = lpz; if (p.al != null) { p.al.x = 0f; p.al.z = 0f; } }
        }
        // door sill and cabin floor
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m)) continue;
            float bx = p.ak.x - m.ak.x, bz = p.ak.z - m.ak.z;
            if (Math.abs(bx) > 6f || Math.abs(bz) > 6f) continue;
            float fy = m.ak.y + MOD_FLOOR;
            if (p.ak.y < fy - 0.7f || p.ak.y > m.ak.y + LEVEL - 0.4f) continue;
            float[] lb = local(m, bx, bz);
            int rb = region(lb[0], lb[1]);
            if ((rb == 3 && inDoor(lb[0], lb[1])) || (rb == 2 && cabinHere(m)) || (rb == 0 && Math.abs(lb[0]) < DOOR_FREE + 0.3f && lb[1] > 0f && lb[1] < MOD_OUT + 0.6f && cabinHere(m))) {
                if (stand(p, fy)) break;
            }
        }
        lpx = p.ak.x; lpz = p.ak.z; lp = true;
    }

    /** True when moving the player from the last position to (nx, nz) goes through a module wall, closed door or into an empty shaft. */
    private static boolean blocked(net.osaris.alchemist.c.x p, float nx, float nz) {
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m)) continue;
            float bx = nx - m.ak.x, bz = nz - m.ak.z;
            if (Math.abs(bx) > 6f || Math.abs(bz) > 6f) continue;
            float fy = m.ak.y + MOD_FLOOR;
            if (p.ak.y < fy - 0.7f || p.ak.y > m.ak.y + LEVEL - 0.4f) continue;
            float[] lb = local(m, bx, bz);
            int rb = region(lb[0], lb[1]);
            boolean db = inDoor(lb[0], lb[1]);
            float[] la = local(m, lpx - m.ak.x, lpz - m.ak.z);
            int ra = region(la[0], la[1]);
            boolean da = inDoor(la[0], la[1]);
            Float o = DOOR.get(m);
            boolean open = cabinHere(m) && o != null && o > 0.6f;
            if (rb == 3 && !db && !(ra == 3 && !da)) return true;          // into a wall
            if (rb == 3 && db && ra != 3 && !open) return true;            // closed Interior Door
            if (rb == 2 && ra != 2 && !cabinHere(m)) return true;          // empty shaft
        }
        return false;
    }

    /** 0 = outside, 2 = room/cabin, 3 = in the wall band (local coordinates). */
    private static int region(float x, float z) {
        float a = Math.max(Math.abs(x), Math.abs(z));
        if (a >= MOD_OUT) return 0;
        if (a > MOD_IN) return 3;
        return 2;
    }
    /** Inside the Interior Door's passage (local +Z wall). */
    private static boolean inDoor(float x, float z) { return z > 0f && Math.abs(x) < DOOR_FREE && z >= Math.abs(x); }

    // ---------------------------------------------------------------- connections with the game's real compartments

    /** Stand-ins put into a real compartment's neighbour slot (type 99: the compartment code ignores them otherwise). */
    private static final Map<net.osaris.alchemist.b.i, Boolean> PROXIES = new WeakHashMap<>();
    /** Real compartments opened towards each module (strong refs, so they can be closed again when the module goes). */
    private static final Map<net.osaris.alchemist.d.c, List<net.osaris.alchemist.b.i>> LINKED = new java.util.HashMap<>();
    private static long lastLinks;
    private static boolean linkErr;
    private static java.lang.reflect.Method refreshWalls;

    /** World direction (x, z) the module's Interior Door faces (local +Z). */
    private static float[] doorDir(net.osaris.alchemist.d.c m) {
        double yaw = Math.toRadians(270.0 - Math.toDegrees(Math.atan2(-m.at.z, -m.at.x)));
        return new float[]{(float) Math.sin(yaw), (float) Math.cos(yaw)};
    }
    private static float[] sideOffset(net.osaris.alchemist.b.j b, int side) {
        switch (side) {
            case 0: return new float[]{-b.T, 0f};
            case 1: return new float[]{b.T, 0f};
            case 4: return new float[]{0f, -b.V};
            case 5: return new float[]{0f, b.V};
            default: return null;
        }
    }
    /** The module standing next to compartment ci on that side (any of its sides), or null. */
    private static net.osaris.alchemist.d.c moduleAt(net.osaris.alchemist.b.i ci, int side) {
        net.osaris.alchemist.b.j b = ci.b;
        if (b == null || b.T != MOD_STEP || b.V != MOD_STEP) return null;
        float[] o = sideOffset(b, side);
        if (o == null) return null;
        float cx = ci.e - b.W + b.T / 2f + o[0], cz = ci.g - b.Y + b.V / 2f + o[1], floor = ci.f - b.X + 1f;
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m)) continue;
            if (Math.abs(m.ak.x - cx) > 0.3f || Math.abs(m.ak.z - cz) > 0.3f || Math.abs(m.ak.y - floor) > 0.3f) continue;
            return m;                                    // (0.6.4) any side: the game compartment opens + gets its joint pieces
        }
        return null;
    }

    /** End of b.i.a(ae, i, i) (hook): an elevator compartment next to a real one counts as a connected compartment. */
    public static void compartmentNeighbours(Object compObj) {
        if (SEEN.isEmpty()) return;
        for (int side : new int[]{0, 1, 4, 5}) compartmentNeighbour((net.osaris.alchemist.b.i) compObj, side);
    }
    private static void compartmentNeighbour(net.osaris.alchemist.b.i ci, int side) {
        if (ci == null || ci.b == null || ci.i == null || PROXIES.containsKey(ci)) return;
        if (side != 0 && side != 1 && side != 4 && side != 5) return;
        if (ci.i[side] != null) return;
        net.osaris.alchemist.d.c m = moduleAt(ci, side);
        if (m == null) return;
        float[] o = sideOffset(ci.b, side);
        net.osaris.alchemist.b.i px = new net.osaris.alchemist.b.i(ci.b, ci.e + o[0], ci.f, ci.g + o[1]);
        px.a = 99;
        PROXIES.put(px, Boolean.TRUE);
        ci.i[side] = px;
    }

    /** Re-runs the compartment's own neighbour check + wall update (opens / closes the wall towards a module). */
    private static void refresh(net.osaris.alchemist.b.i ci) throws Exception {
        net.osaris.alchemist.world.ae w = ci.c != null ? ci.c : net.osaris.alchemist.u.fT;
        if (w == null) return;
        if (refreshWalls == null) {
            java.lang.reflect.Method mm = net.osaris.alchemist.b.i.class.getDeclaredMethod("b", net.osaris.alchemist.world.ae.class);
            mm.setAccessible(true);
            refreshWalls = mm;
        }
        ci.a(w, (net.osaris.alchemist.b.i) null, (net.osaris.alchemist.b.i) null);
        refreshWalls.invoke(ci, w);
    }

    /** Real compartments right next to module m, on any of its four sides. */
    private static List<net.osaris.alchemist.b.i> facing(net.osaris.alchemist.d.c m) {
        List<net.osaris.alchemist.b.i> out = new ArrayList<>();
        for (int side : new int[]{0, 1, 4, 5}) {
            float[] st = sideStep(m, side);
            for (net.osaris.alchemist.b.i ci : compartmentsAt(m.ak.x + st[0], m.ak.z + st[1], m.ak.y)) if (!out.contains(ci)) out.add(ci);
        }
        return out;
    }
    /** Game 7x7 compartments centred at (tx, tz) with their floor at y (stand-ins excluded). */
    private static List<net.osaris.alchemist.b.i> compartmentsAt(float tx, float tz, float y) {
        List<net.osaris.alchemist.b.i> out = new ArrayList<>();
        net.osaris.alchemist.world.ae w = net.osaris.alchemist.u.fT;
        if (w == null) return out;
        net.osaris.alchemist.world.q q = w.getQuadTree(tx, tz, 4);
        if (q == null || q.s == null || q.s.bc == null) return out;
        synchronized (q.s.bc) {
            for (net.osaris.alchemist.b.i ci : q.s.bc.g()) {
                if (ci == null || ci.b == null || PROXIES.containsKey(ci)) continue;
                net.osaris.alchemist.b.j b = ci.b;
                if (b.T != MOD_STEP || b.V != MOD_STEP) continue;
                float cx = ci.e - b.W + b.T / 2f, cz = ci.g - b.Y + b.V / 2f, floor = ci.f - b.X + 1f;
                if (Math.abs(cx - tx) < 0.3f && Math.abs(cz - tz) < 0.3f && Math.abs(floor - y) < 0.3f && !out.contains(ci)) out.add(ci);
            }
        }
        return out;
    }

    /** Twice a second: open the wall of real compartments in front of new modules, close it again when a module is removed. */
    private static void links() throws Exception {
        long now = System.nanoTime();
        if (now - lastLinks < 500_000_000L || net.osaris.alchemist.u.fT == null) return;
        lastLinks = now;
        if (!edenmod.api.ModApi.hookReady("compartmentNeighbours")) return;
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m) || LINKED.containsKey(m)) continue;
            List<net.osaris.alchemist.b.i> l = facing(m);
            for (net.osaris.alchemist.b.i ci : l) refresh(ci);
            LINKED.put(m, l);
            if (!l.isEmpty()) edenmod.loader.Log.info(String.format(java.util.Locale.ROOT, "Elevator compartment at %.1f %.1f %.1f connected to %d compartment(s)", m.ak.x, m.ak.y, m.ak.z, l.size()));
        }
        for (net.osaris.alchemist.d.c m : new ArrayList<>(SEEN.keySet())) {
            if (m == null || m.aZ || !isModule(m)) continue;
            int nb = computeNeighbours(m);
            Integer old = NB.put(m, nb);
            if ((old == null ? 0 : old) != nb) edenmod.loader.Log.info(String.format(java.util.Locale.ROOT, "Elevator compartment at %.1f %.1f %.1f: joined sides %s", m.ak.x, m.ak.y, m.ak.z, sidesText(nb)));
        }
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        for (java.util.Iterator<Map.Entry<net.osaris.alchemist.d.c, List<net.osaris.alchemist.b.i>>> it = LINKED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<net.osaris.alchemist.d.c, List<net.osaris.alchemist.b.i>> en = it.next();
            net.osaris.alchemist.d.c m = en.getKey();
            if (!m.aZ) continue;
            it.remove();
            // removed while the player is around (deconstructed) -> give the compartments their wall back; far away = just unloaded
            if (p != null && Math.abs(p.ak.x - m.ak.x) < 64f && Math.abs(p.ak.z - m.ak.z) < 64f) {
                for (net.osaris.alchemist.b.i ci : en.getValue()) refresh(ci);
                if (!en.getValue().isEmpty()) edenmod.loader.Log.info("Elevator compartment removed: wall of " + en.getValue().size() + " compartment(s) restored");
            }
        }
    }

    private static String sidesText(int nb) {
        if (nb == 0) return "none";
        StringBuilder b = new StringBuilder();
        if ((nb & 1) != 0) b.append("x- ");
        if ((nb & 2) != 0) b.append("x+ ");
        if ((nb & 16) != 0) b.append("back ");
        if ((nb & 32) != 0) b.append("door ");
        return b.toString().trim();
    }

    private static String lastSnap = "", lastComp = "";
    private static int snapLogs;

    /** End of l.e() (build placement target): snaps a held Elevator Base Compartment to modules / compartments. */
    public static void placement() {
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        if (p == null || p.bz == null || p.bz.ep == null) return;
        if (!"module".equals(ElevatorsMod.role(p.bz.ep.uid))) return;
        com.badlogic.gdx.math.Vector3 R = net.osaris.alchemist.l.R;
        if (R == null) return;
        float tx, ty, tz;
        String how;
        net.osaris.alchemist.d.c best = null;
        float bd = Float.MAX_VALUE;
        for (net.osaris.alchemist.d.c o : partsNear(p, R.x, R.z)) {
            if (!isModule(o)) continue;
            if (R.y < o.ak.y - 2f || R.y > o.ak.y + LEVEL + 2f) continue;
            float d = (float) Math.hypot(R.x - o.ak.x, R.z - o.ak.z);
            if (d < bd) { bd = d; best = o; }
        }
        if (best != null && bd < 9.5f) {
            float dx = R.x - best.ak.x, dz = R.z - best.ak.z;
            if (Math.abs(dx) < 3.4f && Math.abs(dz) < 3.4f) {
                List<net.osaris.alchemist.d.c> col = column(best);
                net.osaris.alchemist.d.c top = col.get(col.size() - 1);
                tx = best.ak.x; tz = best.ak.z; ty = top.ak.y + LEVEL; how = "stack on module";
            } else if (Math.abs(dx) >= Math.abs(dz)) {
                tx = best.ak.x + Math.signum(dx) * MOD_STEP; tz = best.ak.z; ty = best.ak.y; how = "beside module";
            } else {
                tx = best.ak.x; tz = best.ak.z + Math.signum(dz) * MOD_STEP; ty = best.ak.y; how = "beside module";
            }
        } else {
            float[] t = compartmentSnap(R);
            if (t == null) return;
            tx = t[0]; ty = t[1]; tz = t[2]; how = t[3] > 0 ? "stack on compartment" : "beside compartment";
        }
        String key = String.format(java.util.Locale.ROOT, "%s %.1f %.1f %.1f", how, tx, ty, tz);
        if (!key.equals(lastSnap) && snapLogs < 60) {
            snapLogs++;
            edenmod.loader.Log.info(String.format(java.util.Locale.ROOT, "Module snap: %s, aim %.2f %.2f %.2f -> %.2f %.2f %.2f", how, R.x, R.y, R.z, tx, ty, tz));
        }
        lastSnap = key;
        R.set(tx, ty, tz);
    }

    /** Next to (or on top of) the nearest game compartment, aligned with its walls. null = none near. */
    private static float[] compartmentSnap(com.badlogic.gdx.math.Vector3 R) {
        net.osaris.alchemist.world.ae w = net.osaris.alchemist.u.fT;
        if (w == null) return null;
        net.osaris.alchemist.world.q q = w.getQuadTree(R.x, R.z, 4);
        if (q == null || q.s == null || q.s.bc == null) return null;
        net.osaris.alchemist.b.i best = null;
        float bd = Float.MAX_VALUE;
        synchronized (q.s.bc) {
            for (net.osaris.alchemist.b.i ci : q.s.bc.g()) {
                if (ci == null || ci.b == null) continue;
                float ox = ci.e - ci.b.W, oz = ci.g - ci.b.Y, floor = ci.f - ci.b.X + 1f;
                if (R.y < floor - 2.5f || R.y > floor + ci.b.U + 1.5f) continue;
                float ex = Math.max(Math.max(ox - R.x, 0f), R.x - (ox + ci.b.T));
                float ez = Math.max(Math.max(oz - R.z, 0f), R.z - (oz + ci.b.V));
                float d = (float) Math.hypot(ex, ez);
                if (d < bd) { bd = d; best = ci; }
            }
        }
        if (best == null || bd > 5f) return null;
        net.osaris.alchemist.b.j b = best.b;
        float cx = best.e - b.W + b.T / 2f, cz = best.g - b.Y + b.V / 2f, floor = best.f - b.X + 1f;
        float dx = R.x - cx, dz = R.z - cz;
        String ck = "c " + best.e + " " + best.f + " " + best.g;
        if (snapLogs < 60 && !ck.equals(lastComp)) {
            lastComp = ck;
            snapLogs++;
            edenmod.loader.Log.info(String.format(java.util.Locale.ROOT, "Module snap: compartment at e=%.2f f=%.2f g=%.2f size %.0fx%.0fx%.0f (W %.0f X %.0f Y %.0f)",
                    best.e, best.f, best.g, b.T, b.U, b.V, b.W, b.X, b.Y));
        }
        if (Math.abs(dx) < b.T / 2f && Math.abs(dz) < b.V / 2f) {
            if (b.T != MOD_STEP || b.V != MOD_STEP) return null;  // only stack on compartments of the same size
            return new float[]{cx, floor + b.U, cz, 1f};
        }
        if (Math.abs(dx) / b.T >= Math.abs(dz) / b.V) return new float[]{cx + Math.signum(dx) * (b.T / 2f + MOD_STEP / 2f), floor, cz, 0f};
        return new float[]{cx, floor, cz + Math.signum(dz) * (b.V / 2f + MOD_STEP / 2f), 0f};
    }

    /** First update of a cabin this session: put it under the player if they stand in its shaft, else at the bottom. */
    private static float initialOffset(net.osaris.alchemist.d.c c) {
        float off = 0f;
        net.osaris.alchemist.c.x p = net.osaris.alchemist.u.Z;
        if (p != null && p.ak.y > c.ak.y + 0.5f && Math.abs(p.ak.x - c.ak.x) < inside(c) && Math.abs(p.ak.z - c.ak.z) < inside(c)
                && p.ak.y - c.ak.y < 200f) {
            List<Float> s = stops(c);
            float want = p.ak.y - c.ak.y - floorTop(c);
            float near = s.get(nearestStop(s, want));
            off = Math.abs(near - want) < 0.8f ? near : Math.max(0f, want);
        }
        OFFSET.put(c, off);
        return off;
    }

    private static void finish(boolean arrived) {
        net.osaris.alchemist.c.x p = rider;
        net.osaris.alchemist.d.c c = cabin;
        try {
            if (c != null) {
                float off = arrived ? toOff : curOff;
                OFFSET.put(c, off);
                if (!isModule(c)) c.dL.set(0f, off, 0f);
            }
            if (p != null) {
                if (arrived && c != null) { p.ak.y = baseY + toOff + floorTop(c) + 0.02f; p.cB = p.ak.y; }
                if (p.al != null) p.al.setZero();
                p.C = true; // players are always physics-enabled
            }
            if (arrived) net.osaris.alchemist.aj.a(83, (net.osaris.alchemist.c.be) null, 1.0f, 1.0f); // elevator bell
        } finally {
            cabin = null;
            rider = null;
            rideActive = false;
            edenmod.loader.Log.info("Elevator ride " + (arrived ? "arrived" : "stopped"));
        }
    }
}
