package edenmod.mods.elevators;

import edenmod.api.EdenMod;
import edenmod.api.ModApi;
import edenmod.loader.Log;

import java.io.File;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Entry point of the Elevators mod (mod.json "entrypoint"). All elevator behaviour lives in this jar:
 * riding, call stations / panels, cabin walls / floors / solid roofs, module snapping, compartment joints and
 * the module look. The loader only forwards generic game events (see edenmod.api.EdenMod).
 */
public final class ElevatorsMod implements EdenMod {
    static final String ID = "elevators";
    /** descriptor uid -> role: "exterior" | "interior" | "station" | "module" (from the descriptor file name). */
    private static final Map<Integer, String> ROLES = new ConcurrentHashMap<>();
    private static volatile boolean hasModule;

    static String role(int uid) { return ROLES.get(uid); }
    static String owner(int uid) { return ROLES.containsKey(uid) ? ID : null; }

    @Override
    public void onDescriptorsLoaded() {
        File dir = ModApi.modFolder(ID);
        File[] files = dir == null ? null : new File(dir, "data/descriptors").listFiles((d, n) -> n.toLowerCase().endsWith(".json"));
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            String base = f.getName().substring(0, f.getName().length() - 5);
            Integer uid = ModApi.descriptorUid(ID, base);
            if (uid == null) continue;
            String lb = base.toLowerCase();
            String role = lb.contains("station") ? "station" : lb.contains("module") ? "module" : lb.contains("interior") ? "interior" : "exterior";
            if (!role.equals(ROLES.put(uid, role))) Log.info(ID + ": " + base + " is an elevator part, role " + role + " (uid " + uid + ")");
        }
        hasModule = ROLES.containsValue("module");
    }

    @Override public void onFrame() { if (!ROLES.isEmpty()) ElevatorLogic.frame(); }

    @Override
    public boolean onPieceUse(int behaviourId, Object behaviour, Object part, Object user) {
        return behaviourId == ModApi.BEHAVIOUR_ELEVATOR && !ROLES.isEmpty() && ElevatorLogic.onUse(behaviour, part, user);
    }

    @Override
    public void onPieceUpdate(int behaviourId, Object behaviour, Object part) {
        if (behaviourId == ModApi.BEHAVIOUR_ELEVATOR && !ROLES.isEmpty()) ElevatorLogic.tick(behaviour, part);
    }

    @Override
    public void onPieceMatrix(int behaviourId, Object behaviour, Object part, Object matrix) {
        if (behaviourId == ModApi.BEHAVIOUR_ELEVATOR && !ROLES.isEmpty()) ElevatorLogic.matrix(behaviour, part, matrix);
    }

    @Override public void onPlacementTarget() { if (hasModule) ElevatorLogic.placement(); }

    @Override public void onCompartmentNeighbours(Object compartment) { if (hasModule) ElevatorLogic.compartmentNeighbours(compartment); }
}
