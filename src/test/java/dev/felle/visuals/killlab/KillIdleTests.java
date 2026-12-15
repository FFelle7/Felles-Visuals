package dev.felle.visuals.killlab;

import java.util.SplittableRandom;

import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;

public final class KillIdleTests {
    private static void dataLifecycle() {
        var data = new java.util.IdentityHashMap<Object,Object>();
        int[] writes = {0};
        var state = (FabricRenderState) java.lang.reflect.Proxy.newProxyInstance(
            FabricRenderState.class.getClassLoader(), new Class<?>[] {FabricRenderState.class}, (proxy,m,args) -> {
                if (m.getName().equals("getData")) return data.get(args[0]);
                if (m.getName().equals("setData")) {
                    writes[0]++;
                    data.put(args[0],args[1]);
                    return null;
                }
                throw new AssertionError(m);
            });
        RenderStateDataKey<String> other = RenderStateDataKey.create(() -> "other");
        RenderStateDataKey<String> key = RenderStateDataKey.create(() -> "effect");
        RenderEffectData.update(state,key,null);
        if (!data.isEmpty() || writes[0]!=0) throw new AssertionError("idle write");
        data.put(other,"sentinel");
        RenderEffectData.update(state,key,"dissolve");
        if (!"dissolve".equals(state.getData(key))) throw new AssertionError("missing effect");
        RenderEffectData.update(state,key,"impact");
        if (!"impact".equals(state.getData(key))) throw new AssertionError("stale effect");
        RenderEffectData.update(state,key,null);
        RenderEffectData.update(state,key,null);
        if (state.getData(key)!=null || writes[0]!=3 || !"sentinel".equals(state.getData(other)))
            throw new AssertionError("clear lifecycle");
    }

    public static void main(String[] args) {
        dataLifecycle();
        groundLifecycle();
        var pool = new KillParticles(12, new SplittableRandom(21));
        var preset = new KillPreset();
        for (DeathEffect effect : DeathEffect.values()) {
            preset.effectA = effect;
            pool.clear();
            require(!pool.hasWork() && pool.alive() == 0, effect);
            pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
            if (effect == DeathEffect.NONE) {
                require(!pool.hasWork(), effect);
                continue;
            }
            require(pool.hasWork(), effect);
            boolean seen = false;
            for (int i = 0; i < 1200; i++) {
                pool.update(0.01f);
                if (pool.alive() > 0) {
                    seen = true;
                    require(pool.hasWork(), effect);
                }
            }
            require(seen && !pool.hasWork(), effect);
            pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
            require(pool.hasWork(), effect);
        }
        System.out.println("Idle particle lifecycle passed for " + DeathEffect.values().length + " effects");
    }

    private static void groundLifecycle() {
        var pool = new KillParticles(4, new SplittableRandom(7));
        var preset = new KillPreset();
        preset.effectA = DeathEffect.SHOCKWAVE;
        var ground = new GroundPatch(0, 0);
        pool.nextGround(ground);
        pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
        if (pool.ground(0) != ground || pool.ground(1) != ground) throw new AssertionError("missing shockwave ground");
        pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
        if (pool.ground(2) != null || pool.ground(3) != null) throw new AssertionError("reused old ground");
        for (int i = 0; i < 80; i++) pool.update(0.1f);
        if (pool.hasWork() || pool.ground(0) != null || pool.ground(1) != null)
            throw new AssertionError("expired rings retained ground");
        pool.nextGround(ground);
        pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
        pool.nextGround(ground);
        pool.clear();
        pool.play(preset, 0, 1, 0, 0.6f, 1.8f);
        for (int i = 0; i < pool.capacity(); i++) {
            if (pool.ground(i) != null) throw new AssertionError("reset retained ground");
        }
    }

    private static void require(boolean value, DeathEffect effect) {
        if (!value) throw new AssertionError(effect);
    }
}
