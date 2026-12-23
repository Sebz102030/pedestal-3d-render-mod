package com.power.pedestals3d.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Asks Iris or Oculus (its Forge port) whether a shader pack is on, through their public
 * API (net.irisshaders.iris.api.v0.IrisApi). Uses reflection, so neither mod is required.
 */
public final class ShaderPackCompat {

    private static boolean looked;
    private static Object api;
    private static MethodHandle isShaderPackInUse;
    private static MethodHandle isRenderingShadowPass;

    private ShaderPackCompat() {}

    public static boolean isShaderPackInUse() {
        if (!looked) {
            looked = true;
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = c.getMethod("getInstance").invoke(null);
                isShaderPackInUse = MethodHandles.publicLookup()
                        .findVirtual(c, "isShaderPackInUse", MethodType.methodType(boolean.class));
                try {
                    isRenderingShadowPass = MethodHandles.publicLookup()
                            .findVirtual(c, "isRenderingShadowPass", MethodType.methodType(boolean.class));
                } catch (Throwable older) {
                    isRenderingShadowPass = null;   // very old Iris API: no coarse shadows
                }
                System.out.println("[PedestalMod] Iris/Oculus found: shader packs supported");
            } catch (Throwable notInstalled) {
                isShaderPackInUse = null;
            }
        }
        if (isShaderPackInUse == null) return false;
        try {
            return (boolean) isShaderPackInUse.invoke(api);
        } catch (Throwable t) {
            return false;
        }
    }

    /** True while Iris/Oculus is drawing the shadow map. */
    public static boolean isRenderingShadowPass() {
        if (!isShaderPackInUse() || isRenderingShadowPass == null) return false;
        try {
            return (boolean) isRenderingShadowPass.invoke(api);
        } catch (Throwable t) {
            return false;
        }
    }
}
