package dev.felle.visuals.sky;

import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;

/**
 * Reconstructs sky directions from the extracted camera, before GameRenderer adds walking bob and
 * other screen effects to its separate level projection. The infinitely distant sky responds to real
 * camera turns and FOV changes, without being shaken by the player's walking animation.
 */
public final class SkyViewProjection {
    private SkyViewProjection() {}

    /** Do not pass GameRenderer's final level projection here: it already contains the walking bob. */
    public static Matrix4f inverse(CameraRenderState camera) {
        return new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix).invert();
    }
}
