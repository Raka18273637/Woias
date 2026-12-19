package com.ragdollphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.lang.reflect.Method;

public class ClientEvents {
    private static Method texMethod;

    /** Ambil tekstur entity lewat reflection (nama MCP di dev, nama SRG di runtime). */
    private static ResourceLocation textureOf(Render<?> render, Entity e) {
        try {
            if (texMethod == null) {
                for (String n : new String[]{"func_110775_a", "getEntityTexture"}) {
                    try {
                        Method m = Render.class.getDeclaredMethod(n, Entity.class);
                        m.setAccessible(true);
                        texMethod = m;
                        break;
                    } catch (NoSuchMethodException ignored) {
                    }
                }
            }
            if (texMethod == null) return null;
            return (ResourceLocation) texMethod.invoke(render, e);
        } catch (Throwable t) {
            return null;
        }
    }

    @SubscribeEvent
    @SuppressWarnings("rawtypes")
    public void onRenderLiving(RenderLivingEvent.Pre event) {
        EntityLivingBase e = event.getEntity();
        if (e.getHealth() > 0.0F) return;

        Ragdoll existing = RagdollManager.get(e.getUniqueID());
        if (existing != null) {
            event.setCanceled(true);
            return;
        }
        if (e.isChild()) return;
        if (!(event.getRenderer().getMainModel() instanceof ModelBiped)) return;

        ResourceLocation tex = textureOf(event.getRenderer(), e);
        if (tex == null) return;

        Ragdoll r = Ragdoll.create(e, (ModelBiped) event.getRenderer().getMainModel(), tex);
        if (r != null) {
            RagdollManager.add(e.getUniqueID(), r);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null) return;
        boolean paused = mc.isSingleplayer() && mc.currentScreen != null
                && mc.currentScreen.doesGuiPauseGame() && !mc.getIntegratedServer().getPublic();
        if (paused) return;
        RagdollManager.tick(mc.world);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.getWorld().isRemote) RagdollManager.clear();
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (RagdollManager.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity v = mc.getRenderViewEntity();
        if (v == null || mc.world == null) return;

        float pt = event.getPartialTicks();
        double cx = v.lastTickPosX + (v.posX - v.lastTickPosX) * pt;
        double cy = v.lastTickPosY + (v.posY - v.lastTickPosY) * pt;
        double cz = v.lastTickPosZ + (v.posZ - v.lastTickPosZ) * pt;

        RenderHelper.enableStandardItemLighting();
        mc.entityRenderer.enableLightmap();
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableAlpha();
        GlStateManager.disableCull();

        for (Ragdoll r : RagdollManager.all()) {
            if (r.world == mc.world) r.render(mc, pt, cx, cy, cz);
        }

        GlStateManager.enableCull();
        GlStateManager.disableRescaleNormal();
        mc.entityRenderer.disableLightmap();
        RenderHelper.disableStandardItemLighting();
    }
}
