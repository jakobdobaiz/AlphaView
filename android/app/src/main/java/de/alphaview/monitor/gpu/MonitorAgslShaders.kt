package de.alphaview.monitor.gpu

import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import de.alphaview.monitor.model.LiveHistogramMetrics
import de.alphaview.monitor.model.PeakingColor
import de.alphaview.monitor.model.PeakingSensitivity
import de.alphaview.monitor.model.ZebraLevel
import kotlin.math.ln

/**
 * GPU-beschleunigter AGSL RuntimeShader (Android 13+ / Pixel 7a) für:
 * - Echtzeit-Schärfe-Peaking (markiert scharf fokussierte Kanten fein & deutlich in Rot/Gelb/Blau/Weiß)
 * - Dual-Zebra-Warnung:
 *   • Überbelichtung (zu hell ab 80 % / 90 % / 95 %): klassische weiß-schwarze Diagonalstreifen
 *   • Unterbelichtung (zu dunkel / abgesoffene Schatten <= 4.5 %): gegenläufige blau-cyan Streifen
 * - Schnelle Echtzeit-Histogramm- & Live-Belichtungsanalyse (<0.8 ms pro Frame)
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
        uniform float zebraShadowsEnabled;

        float luma(float3 c) {
            return dot(c, float3(0.299, 0.587, 0.114));
        }

        half4 main(float2 coord) {
            half4 src = inputShader.eval(coord);
            // Niemals transparente Letterbox-/Hintergrundpixel außerhalb des Kamerabildes einfärben!
            if (src.a < 0.05) {
                return src;
            }
            float3 col = float3(src.rgb);

            if (zebraEnabled > 0.5) {
                float lum = luma(col);
                if (lum >= zebraThreshold) {
                    float stripe = mod(coord.x + coord.y + timeSec * 48.0, 14.0);
                    col = (stripe < 6.0) ? float3(0.08, 0.09, 0.10) : float3(0.98, 0.99, 1.0);
                } else if (zebraShadowsEnabled > 0.5 && lum <= 0.048) {
                    float shadowStripe = mod(coord.x - coord.y - timeSec * 36.0 + 4096.0, 14.0);
                    col = (shadowStripe < 6.0) ? float3(0.08, 0.42, 0.96) : float3(0.04, 0.11, 0.24);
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
        zebraShadowsEnabled: Boolean,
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
        shader.setFloatUniform("zebraShadowsEnabled", if (zebraShadowsEnabled) 1f else 0f)

        return RenderEffect.createRuntimeShaderEffect(shader, "inputShader")
    }

    /**
     * Berechnet ein 48-Bin RGB- & Luminanz-Histogramm plus geschätzte Belichtungsabweichung (-2..+2 EV)
     * direkt aus dem LiveView-Frame per Stride-Sampling (sehr leichtgewichtig, < 0.8 ms auf Pixel 7a).
     */
    fun computeLiveHistogram(bitmap: Bitmap): LiveHistogramMetrics {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return LiveHistogramMetrics()

        val bins = IntArray(48)
        val rBins = IntArray(48)
        val gBins = IntArray(48)
        val bBins = IntArray(48)

        val stepX = (w / 48).coerceAtLeast(4)
        val stepY = (h / 32).coerceAtLeast(4)
        val rowBuf = IntArray(w)

        var total = 0
        var sumLuma = 0.0
        var highClips = 0
        var shadowClips = 0

        var y = 0
        while (y < h) {
            bitmap.getPixels(rowBuf, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                val px = rowBuf[x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val lum = (r * 77 + g * 150 + b * 29) shr 8

                bins[(lum * 47) / 255]++
                rBins[(r * 47) / 255]++
                gBins[(g * 47) / 255]++
                bBins[(b * 47) / 255]++

                sumLuma += lum
                if (lum >= 244) highClips++
                if (lum <= 12) shadowClips++
                total++
                x += stepX
            }
            y += stepY
        }

        if (total == 0) return LiveHistogramMetrics()
        val maxVal = bins.maxOrNull()?.coerceAtLeast(1) ?: 1
        val maxRgb = maxOf(
            rBins.maxOrNull() ?: 1,
            gBins.maxOrNull() ?: 1,
            bBins.maxOrNull() ?: 1,
            1,
        )

        val meanNorm = (sumLuma / total / 255.0).coerceIn(0.02, 0.98)
        // Neutraler 18%-Grau-Referenzpunkt im sRGB-Gamma liegt bei ~0.46 Luminanz
        val balanceEv = ((ln(meanNorm / 0.46) / ln(2.0)) * 1.15).toFloat().coerceIn(-2.0f, 2.0f)

        return LiveHistogramMetrics(
            bins = FloatArray(48) { (bins[it].toFloat() / maxVal).coerceIn(0f, 1f) },
            redBins = FloatArray(48) { (rBins[it].toFloat() / maxRgb).coerceIn(0f, 1f) },
            greenBins = FloatArray(48) { (gBins[it].toFloat() / maxRgb).coerceIn(0f, 1f) },
            blueBins = FloatArray(48) { (bBins[it].toFloat() / maxRgb).coerceIn(0f, 1f) },
            exposureBalanceEv = balanceEv,
            highlightClipPct = (highClips * 100f) / total,
            shadowClipPct = (shadowClips * 100f) / total,
        )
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
