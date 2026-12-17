package de.alphaview.monitor.gpu

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import de.alphaview.monitor.model.PeakingColor
import de.alphaview.monitor.model.PeakingSensitivity
import de.alphaview.monitor.model.ZebraLevel

/**
 * GPU-beschleunigter AGSL RuntimeShader (Android 13+ / Pixel 7a) für:
 * - Echtzeit-Schärfe-Peaking (markiert scharf fokussierte Kanten fein & deutlich in Rot/Gelb/Blau/Weiß;
 *   kalibriert für echte Sony ILCE-6600 MJPEG LiveView-Frames ohne rote Kleckse auf Unschärfe)
 * - Animierte diagonale Zebra-Überbelichtungswarnung (markiert NUR zu helle Lichter ab 80 % / 90 % / 95 %)
 * - Exakte ContentScale.Fit imageRect-Berechnung inkl. Spiegel-Touch-AF-Umrechnung
 */
object MonitorAgslShaders {

    const val MONITOR_AGSL_SOURCE = """
        uniform shader inputShader;
        uniform float2 resolution;
        uniform float timeSec;
        uniform float peakingEnabled;
        uniform float peakingThreshold;
        uniform float3 peakingColor;
        uniform float zebraEnabled;
        uniform float zebraThreshold;

        float luma(float3 c) {
            return dot(c, float3(0.299, 0.587, 0.114));
        }

        half4 main(float2 coord) {
            half4 src = inputShader.eval(coord);
            float3 col = float3(src.rgb);

            if (zebraEnabled > 0.5) {
                float lum = luma(col);
                if (lum >= zebraThreshold) {
                    float stripe = mod(coord.x + coord.y + timeSec * 48.0, 14.0);
                    col = (stripe < 6.0) ? float3(0.08, 0.09, 0.10) : float3(0.98, 0.99, 1.0);
                }
            }

            if (peakingEnabled > 0.5) {
                float c  = luma(col);
                float tl = luma(inputShader.eval(coord + float2(-1.0, -1.0)).rgb);
                float tc = luma(inputShader.eval(coord + float2( 0.0, -1.0)).rgb);
                float tr = luma(inputShader.eval(coord + float2( 1.0, -1.0)).rgb);
                float ml = luma(inputShader.eval(coord + float2(-1.0,  0.0)).rgb);
                float mr = luma(inputShader.eval(coord + float2( 1.0,  0.0)).rgb);
                float bl = luma(inputShader.eval(coord + float2(-1.0,  1.0)).rgb);
                float bc = luma(inputShader.eval(coord + float2( 0.0,  1.0)).rgb);
                float br = luma(inputShader.eval(coord + float2( 1.0,  1.0)).rgb);

                float gx = -tl + tr - 2.0 * ml + 2.0 * mr - bl + br;
                float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
                float mag = abs(gx) + abs(gy);
                // Hochpass-Schärfe-Filter (Laplacian): unterdrückt unscharfe Bokeh-Kanten,
                // hebt aber echte scharfe Kanten der ILCE-6600 glasklar in Rot hervor.
                float lap = abs(4.0 * c - tc - bc - ml - mr);

                float magGate = peakingThreshold * 1.65;
                float lapGate = peakingThreshold * 0.34;
                if (mag > magGate && lap > lapGate) {
                    float strength = clamp((lap - lapGate) * 3.8 + 0.52, 0.0, 0.94);
                    col = mix(col, peakingColor, strength);
                }
            }

            return half4(half3(col), src.a);
        }
    """

    fun buildRenderEffectOrNull(
        width: Float,
        height: Float,
        timeSec: Float,
        peakingEnabled: Boolean,
        peakingColor: PeakingColor,
        peakingSensitivity: PeakingSensitivity,
        zebraEnabled: Boolean,
        zebraLevel: ZebraLevel,
    ): RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!peakingEnabled && !zebraEnabled) return null

        val shader = RuntimeShader(MONITOR_AGSL_SOURCE)
        shader.setFloatUniform("resolution", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        shader.setFloatUniform("timeSec", timeSec)
        shader.setFloatUniform("peakingEnabled", if (peakingEnabled) 1f else 0f)
        shader.setFloatUniform("peakingThreshold", peakingSensitivity.threshold)

        val r = ((peakingColor.argb shr 16) and 0xFF) / 255f
        val g = ((peakingColor.argb shr 8) and 0xFF) / 255f
        val b = (peakingColor.argb and 0xFF) / 255f
        shader.setFloatUniform("peakingColor", r, g, b)

        shader.setFloatUniform("zebraEnabled", if (zebraEnabled) 1f else 0f)
        shader.setFloatUniform("zebraThreshold", zebraLevel.percent / 100f)

        return RenderEffect.createRuntimeShaderEffect(shader, "inputShader")
    }

    fun computeFitImageRect(container: Size, imageWidth: Int, imageHeight: Int): Rect {
        if (container.width <= 0f || container.height <= 0f || imageWidth <= 0 || imageHeight <= 0) {
            return Rect.Zero
        }
        val containerRatio = container.width / container.height
        val imageRatio = imageWidth.toFloat() / imageHeight.toFloat()
        val drawW: Float
        val drawH: Float
        if (containerRatio > imageRatio) {
            drawH = container.height
            drawW = drawH * imageRatio
        } else {
            drawW = container.width
            drawH = drawW / imageRatio
        }
        val left = (container.width - drawW) / 2f
        val top = (container.height - drawH) / 2f
        return Rect(left, top, left + drawW, top + drawH)
    }

    fun tapToCameraNormalized(tap: Offset, imageRect: Rect, mirrored: Boolean): Offset? {
        if (!imageRect.contains(tap) || imageRect.width <= 0f || imageRect.height <= 0f) return null
        val nx = ((tap.x - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
        val ny = ((tap.y - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
        return Offset(if (mirrored) 1f - nx else nx, ny)
    }
}
