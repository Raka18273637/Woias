package com.ragdollphysics;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

@Mod(modid = RagdollMod.MODID, name = "Ragdoll Physics", version = "1.0.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.12.2]")
public class RagdollMod {
    public static final String MODID = "ragdollphysics";

    /** Batas jumlah ragdoll aktif (hemat performa untuk HP). */
    public static final int MAX_RAGDOLLS = 8;
    /** Umur ragdoll dalam tick (20 tick = 1 detik). */
    public static final int MAX_AGE = 600;

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(new ClientEvents());
    }
}
