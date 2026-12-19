package com.ragdollphysics;

import net.minecraft.world.World;

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.UUID;

public final class RagdollManager {
    private static final LinkedHashMap<UUID, Ragdoll> MAP = new LinkedHashMap<UUID, Ragdoll>();

    private RagdollManager() {}

    static Ragdoll get(UUID id) {
        return MAP.get(id);
    }

    static void add(UUID id, Ragdoll r) {
        while (MAP.size() >= RagdollMod.MAX_RAGDOLLS) {
            Iterator<UUID> it = MAP.keySet().iterator();
            it.next();
            it.remove();
        }
        MAP.put(id, r);
    }

    static void tick(World w) {
        Iterator<Ragdoll> it = MAP.values().iterator();
        while (it.hasNext()) {
            Ragdoll r = it.next();
            if (r.world != w || r.age > RagdollMod.MAX_AGE || r.y[Ragdoll.P] < -64) {
                it.remove();
                continue;
            }
            r.tick();
        }
    }

    static Collection<Ragdoll> all() {
        return MAP.values();
    }

    static boolean isEmpty() {
        return MAP.isEmpty();
    }

    static void clear() {
        MAP.clear();
    }
}
