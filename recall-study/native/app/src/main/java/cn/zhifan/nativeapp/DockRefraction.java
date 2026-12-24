package cn.zhifan.nativeapp;

import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

/** Refract only the page sampled behind the dock. The controls draw separately. */
@android.annotation.TargetApi(33)
final class DockRefraction {
    private static final String PROGRAM =
        "uniform shader backdrop;\n" +
        "uniform float4 rail;\n" + // strip-space centre, half width, half height
        "uniform float4 lens;\n" + // centre x, half width, radius, lift
        "uniform float dp;\n" +
        "float2 bend(float2 delta, float2 extent, float reach, float strength) {\n" +
        // The vector from the nearest point of the capsule's spine gives
        // a continuous normal across the straight sides and both end caps.
        "    float span = max(0.0, extent.x - extent.y);\n" +
        "    float2 q = delta - float2(clamp(delta.x, -span, span), 0.0);\n" +
        "    float d = length(q);\n" +
        "    float edge = d - extent.y;\n" +
        "    float band = max(0.5, min(reach, extent.y * 0.47));\n" +
        // Keep the central face flat. Fade the displaced sample smoothly
        // beyond the rim so the surrounding page never tears at the seam.
        "    float weight = smoothstep(-band, 0.0, edge)\n" +
        "                 * (1.0 - smoothstep(0.0, reach * 2.0, edge));\n" +
        "    return q * (strength * weight / max(d, 0.001));\n" +
        "}\n" +
        "half4 main(float2 xy) {\n" +
        "    float2 local = xy - float2(lens.x, rail.y);\n" +
        "    float2 p = xy - bend(local, lens.yz, dp * (9.0 + 3.0 * lens.w),\n" +
        "                         dp * (6.1 + 2.1 * lens.w));\n" +
        "    p -= bend(p - rail.xy, rail.zw, dp * 6.6, dp * 3.25);\n" +
        "    float2 lo = rail.xy - rail.zw + float2(1.0);\n" +
        "    float2 hi = rail.xy + rail.zw - float2(1.0);\n" +
        "    half4 c = backdrop.eval(clamp(p, lo, hi));\n" +
        "    return half4(clamp(c.rgb, half3(0.0), half3(1.0)), clamp(c.a, half(0.0), half(1.0)));\n" +
        "}\n";

    private final RuntimeShader shader = new RuntimeShader(PROGRAM);
    private final RenderEffect soften;
    private RenderEffect effect;
    private int lastMargin, width, height;
    private float center, halfWidth, lensRadius, lastLift;

    DockRefraction(float density, RenderEffect soften) {
        this.soften = soften;
        shader.setFloatUniform("dp", density);
    }

    void apply(RenderNode strip, int margin, int w, int h,
               float cx, float half, float radius, float lift) {
        lift = Math.max(0f, Math.min(1f, lift));
        radius = Math.min(half, radius);
        boolean resized = margin != lastMargin || w != width || h != height;
        if (effect == null || resized || cx != center || half != halfWidth
                || radius != lensRadius || lift != lastLift) {
            if (effect == null || resized) {
                shader.setFloatUniform("rail", margin + w * .5f, margin + h * .5f, w * .5f, h * .5f);
            }
            shader.setFloatUniform("lens", margin + cx, half, radius, lift);
            // RuntimeShader effects capture the uniforms at creation time.
            // Changes in the recorded backdrop alone reuse the entire chain.
            RenderEffect warp = RenderEffect.createRuntimeShaderEffect(shader, "backdrop");
            effect = soften == null ? warp : RenderEffect.createChainEffect(soften, warp);
            lastMargin = margin;
            width = w;
            height = h;
            center = cx;
            halfWidth = half;
            lensRadius = radius;
            lastLift = lift;
        }
        strip.setRenderEffect(effect);
    }
}
