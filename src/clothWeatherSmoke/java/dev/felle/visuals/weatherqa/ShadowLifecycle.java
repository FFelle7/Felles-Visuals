package dev.felle.visuals.weatherqa;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.lighting.SunShadows;
import java.nio.file.Files;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

final class ShadowLifecycle {
    private Object gamma, multiplier;
    private int ticks, stage;
    private double normal;
    private java.util.concurrent.CompletableFuture<?> reload;

    boolean restart(Minecraft mc,String mode) {
        if (++ticks < 60 || mc.gui.overlay() != null) return false;
        ticks = 0;
        try {
            var modules = Class.forName("fakehax.systems.modules.Modules");
            gamma = modules.getMethod("get",String.class).invoke(modules.getMethod("get").invoke(null),"gamma");
            var settings = FellesVisualsClient.settings();
            normal = 0.6;
            if (mode.equals("seed") && stage++ == 0) {
                gamma.getClass().getMethod("disable").invoke(gamma);
                mc.options.gamma().set(normal);
                var group = gamma.getClass().getField("settings").get(gamma);
                multiplier = group.getClass().getMethod("get",String.class).invoke(group,"multiplier");
                multiplier.getClass().getMethod("set",Object.class).invoke(multiplier,4.0);
                gamma.getClass().getMethod("enable").invoke(gamma);
                settings.betterShadows = true;
                settings.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.HIGH;
                return false;
            }
            if (mode.equals("verify") && stage++ > 0) {
                checkGamma(mc,4);
                gamma.getClass().getMethod("disable").invoke(gamma);
                FellesVisualsClient.saveSettings();
                mc.options.save();
                Files.writeString(mc.gameDirectory.toPath().resolve("shadow-restart.txt"),
                        "PASS: High, enabled Gamma and its 4x multiplier survived a full client restart.");
                return true;
            }
            if (!settings.betterShadows || settings.shadowQuality != dev.felle.visuals.lighting.ShadowQuality.HIGH
                    || !(boolean)gamma.getClass().getMethod("isActive").invoke(gamma) || !SunShadows.ownsLighting())
                throw new AssertionError("Persisted shadow/Gamma state: "+SunShadows.status());
            checkGamma(mc,1);
            if (mode.equals("seed")) {
                FellesVisualsClient.saveSettings();
                mc.options.save();
                return true;
            }
            settings.betterShadows = false;
            return false;
        } catch (ReflectiveOperationException | java.io.IOException error) { throw new IllegalStateException(error); }
    }

    boolean tick(Minecraft mc) {
        if (mc.gui.overlay() != null || reload != null && !reload.isDone()) {
            ticks = 0;
            return false;
        }
        if (++ticks < 40) return false;
        ticks = 0;
        var settings = FellesVisualsClient.settings();
        try {
            switch (stage++) {
                case 0 -> {
                    settings.enabled = false;
                    settings.betterShadows = false;
                    normal = 0.6;
                    mc.options.gamma().set(normal);
                    if (FabricLoader.getInstance().isModLoaded("fakehax")) {
                        var modules = Class.forName("fakehax.systems.modules.Modules");
                        gamma = modules.getMethod("get",String.class).invoke(modules.getMethod("get").invoke(null),"gamma");
                        gamma.getClass().getMethod("disable").invoke(gamma);
                        mc.options.gamma().set(normal);
                        var group = gamma.getClass().getField("settings").get(gamma);
                        multiplier = group.getClass().getMethod("get",String.class).invoke(group,"multiplier");
                        multiplier.getClass().getMethod("set",Object.class).invoke(multiplier,4.0);
                        gamma.getClass().getMethod("enable").invoke(gamma);
                    }
                }
                case 1 -> { checkGamma(mc,4); settings.betterShadows = true; }
                case 2 -> {
                    checkGamma(mc,1);
                    if (gamma != null) {
                        gamma.getClass().getMethod("disable").invoke(gamma);
                        gamma.getClass().getMethod("enable").invoke(gamma);
                    }
                }
                case 3 -> { checkGamma(mc,1); settings.betterShadows = false; }
                case 4 -> { checkGamma(mc,4); settings.betterShadows = true; reload = mc.reloadResourcePacks(); }
                case 5 -> {
                    checkGamma(mc,1);
                    if (!SunShadows.ownsLighting()) throw new AssertionError("Shadow pipeline after reload: "+SunShadows.status());
                    ShadowSmokeClient.command(mc,"execute in minecraft:the_nether run tp @s 0 96 0");
                }
                case 6 -> {
                    if (!mc.level.dimension().equals(net.minecraft.world.level.Level.NETHER)) throw new AssertionError("Nether transition");
                    checkGamma(mc,1);
                    ShadowSmokeClient.command(mc,"execute in minecraft:overworld run tp @s 335 180 67");
                }
                case 7 -> {
                    checkGamma(mc,1);
                    settings.betterShadows = false;
                }
                case 8 -> {
                    checkGamma(mc,4);
                    if (FabricLoader.getInstance().isModLoaded("iris")) {
                        settings.betterShadows = true;
                        shaderPack(mc,true);
                    }
                }
                case 9 -> {
                    if (FabricLoader.getInstance().isModLoaded("iris")) {
                        if (!SunShadows.status().equals("Shader pack controls lighting") || SunShadows.ownsLighting())
                            throw new AssertionError("Pack precedence: "+SunShadows.status());
                        checkGamma(mc,4);
                        shaderPack(mc,false);
                    }
                }
                case 10 -> {
                    if (FabricLoader.getInstance().isModLoaded("iris")) checkGamma(mc,1);
                    settings.betterShadows = false;
                }
                case 11 -> {
                    checkGamma(mc,4);
                    if (gamma != null) {
                        settings.betterShadows = true;
                        var folder = mc.gameDirectory.toPath().resolve("resourcepacks/Shadow-Failure-QA");
                        Files.createDirectories(folder.resolve("assets/fellesvisuals/shaders/core"));
                        Files.writeString(folder.resolve("pack.mcmeta"),"{\"pack\":{\"description\":\"Shadow failure fixture\",\"min_format\":[97,1],\"max_format\":[97,1]}}");
                        Files.writeString(folder.resolve("assets/fellesvisuals/shaders/core/sodium_sun_depth.vsh"),
                                "#version 330\n#error Intentional shadow initialization failure");
                        var packs = mc.getResourcePackRepository();
                        packs.reload();
                        if (!packs.addPack("file/Shadow-Failure-QA")) throw new AssertionError("Missing fixture pack");
                        reload = mc.reloadResourcePacks();
                    }
                }
                case 12 -> {
                    if (gamma != null) {
                        if (SunShadows.ownsLighting() || !SunShadows.status().contains("inactive"))
                            throw new AssertionError("Initialization failure: "+SunShadows.status());
                        checkGamma(mc,4);
                        mc.getResourcePackRepository().removePack("file/Shadow-Failure-QA");
                        reload = mc.reloadResourcePacks();
                    }
                }
                case 13 -> {
                    if (gamma != null) checkGamma(mc,1);
                    settings.betterShadows = false;
                }
                default -> {
                    checkGamma(mc,4);
                    if (gamma != null) gamma.getClass().getMethod("disable").invoke(gamma);
                    Files.writeString(mc.gameDirectory.toPath().resolve("shadow-lifecycle.txt"),
                        "PASS · repeated toggles, reload, dimension change; Fakehax "+(gamma == null ? "absent" : "present, multiplier restored"));
                    return true;
                }
            }
        } catch (ReflectiveOperationException | java.io.IOException error) {
            throw new IllegalStateException("Shadow lifecycle stage "+stage,error);
        }
        return false;
    }

    private void shaderPack(Minecraft mc,boolean enabled) throws ReflectiveOperationException,java.io.IOException {
        var iris = Class.forName("net.irisshaders.iris.Iris");
        var config = iris.getMethod("getIrisConfig").invoke(null);
        if (enabled) {
            var folder = mc.gameDirectory.toPath().resolve("shaderpacks/Shadow-QA/shaders");
            Files.createDirectories(folder);
            Files.writeString(folder.resolve("gbuffers_basic.vsh"),"#version 120\nvoid main(){gl_Position=ftransform();}");
            Files.writeString(folder.resolve("gbuffers_basic.fsh"),"#version 120\nvoid main(){gl_FragData[0]=vec4(1.0);}");
            config.getClass().getMethod("setShaderPackName",String.class).invoke(config,"Shadow-QA");
        }
        config.getClass().getMethod("setShadersEnabled",boolean.class).invoke(config,enabled);
        config.getClass().getMethod("save").invoke(config);
        iris.getMethod("reload").invoke(null);
    }

    private void checkGamma(Minecraft mc,double scale) {
        double expected = gamma == null ? normal : normal*scale;
        if (Math.abs(mc.options.gamma().get()-expected) > 1e-5)
            throw new AssertionError("Gamma "+mc.options.gamma().get()+" expected "+expected+" at stage "+stage);
    }
}
