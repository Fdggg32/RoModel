package com.logosforgestudios.romodel.engine.io

import com.logosforgestudios.romodel.engine.scene.EnvironmentPreset
import com.logosforgestudios.romodel.engine.scene.FilamentAoType
import com.logosforgestudios.romodel.engine.scene.FilamentBloomBlendMode
import com.logosforgestudios.romodel.engine.scene.FilamentQuality
import com.logosforgestudios.romodel.engine.scene.FilamentShadowType
import com.logosforgestudios.romodel.engine.scene.PostProcessSettings
import com.logosforgestudios.romodel.engine.scene.ToneMappingMode
import org.json.JSONArray
import org.json.JSONObject

/** Per-scene post-processing settings. A field missing from older files keeps its default. */
internal object PostProcessJson {

    fun write(p: PostProcessSettings): JSONObject = JSONObject().apply {
        put("enabled", p.enabled)
        put("ambientIntensity", p.ambientIntensity.toDouble())
        put("environmentPreset", p.environmentPreset.name)
        put("showSkybox", p.showSkybox)
        put("toneMapping", p.toneMapping.name)
        put("colorGradingQuality", p.colorGradingQuality.name)
        put("exposure", p.exposure.toDouble())
        put("contrast", p.contrast.toDouble())
        put("saturation", p.saturation.toDouble())
        put("vibrance", p.vibrance.toDouble())
        put("temperature", p.temperature.toDouble())
        put("tint", p.tint.toDouble())
        put("nightAdaptation", p.nightAdaptation.toDouble())
        put("luminanceScaling", p.luminanceScaling)
        put("gamutMapping", p.gamutMapping)
        put("bloomEnabled", p.bloomEnabled)
        put("bloomStrength", p.bloomStrength.toDouble())
        put("bloomThreshold", p.bloomThreshold)
        put("bloomHighlight", p.bloomHighlight.toDouble())
        put("bloomLevels", p.bloomLevels)
        put("bloomResolution", p.bloomResolution)
        put("bloomQuality", p.bloomQuality.name)
        put("bloomBlendMode", p.bloomBlendMode.name)
        put("bloomLensFlare", p.bloomLensFlare)
        put("bloomStarburst", p.bloomStarburst)
        put("bloomChromaticAberration", p.bloomChromaticAberration.toDouble())
        put("bloomGhostCount", p.bloomGhostCount)
        put("bloomHaloRadius", p.bloomHaloRadius.toDouble())
        put("bloomHaloThickness", p.bloomHaloThickness.toDouble())
        put("ssaoEnabled", p.ssaoEnabled)
        put("aoType", p.aoType.name)
        put("ssaoQuality", p.ssaoQuality.name)
        put("ssaoLowPassFilter", p.ssaoLowPassFilter.name)
        put("ssaoUpsampling", p.ssaoUpsampling.name)
        put("ssaoRadius", p.ssaoRadius.toDouble())
        put("ssaoIntensity", p.ssaoIntensity.toDouble())
        put("ssaoPower", p.ssaoPower.toDouble())
        put("ssaoBias", p.ssaoBias.toDouble())
        put("ssaoBilateralThreshold", p.ssaoBilateralThreshold.toDouble())
        put("ssaoMinHorizonAngleRad", p.ssaoMinHorizonAngleRad.toDouble())
        put("ssaoResolution", p.ssaoResolution.toDouble())
        put("ssaoBentNormals", p.ssaoBentNormals)
        put("ssctEnabled", p.ssctEnabled)
        put("ssctIntensity", p.ssctIntensity.toDouble())
        put("dofEnabled", p.dofEnabled)
        put("dofCocScale", p.dofCocScale.toDouble())
        put("dofMaxApertureDiameter", p.dofMaxApertureDiameter.toDouble())
        put("dofNativeResolution", p.dofNativeResolution)
        put("ssrEnabled", p.ssrEnabled)
        put("ssrThickness", p.ssrThickness.toDouble())
        put("ssrBias", p.ssrBias.toDouble())
        put("ssrMaxDistance", p.ssrMaxDistance.toDouble())
        put("ssrStride", p.ssrStride.toDouble())
        put("screenSpaceRefraction", p.screenSpaceRefraction)
        put("shadowingEnabled", p.shadowingEnabled)
        put("shadowType", p.shadowType.name)
        put("softShadowPenumbraScale", p.softShadowPenumbraScale.toDouble())
        put("softShadowPenumbraRatioScale", p.softShadowPenumbraRatioScale.toDouble())
        put("vsmLightBleedReduction", p.vsmLightBleedReduction.toDouble())
        put("vsmAnisotropy", p.vsmAnisotropy)
        put("vsmMipmapping", p.vsmMipmapping)
        put("vsmHighPrecision", p.vsmHighPrecision)
        put("vignetteEnabled", p.vignetteEnabled)
        put("vignetteStrength", p.vignetteStrength.toDouble())
        put("vignetteMidPoint", p.vignetteMidPoint.toDouble())
        put("vignetteRoundness", p.vignetteRoundness.toDouble())
        put("vignetteFeather", p.vignetteFeather.toDouble())
        put("fogEnabled", p.fogEnabled)
        put("fogDensity", p.fogDensity.toDouble())
        put("fogDistance", p.fogDistance.toDouble())
        put("fogCutOffDistance", p.fogCutOffDistance.toDouble())
        put("fogHeight", p.fogHeight.toDouble())
        put("fogHeightFalloff", p.fogHeightFalloff.toDouble())
        put("fogMaxOpacity", p.fogMaxOpacity.toDouble())
        put("fogColorFromIbl", p.fogColorFromIbl)
        put("fogInScatteringStart", p.fogInScatteringStart.toDouble())
        put("fogInScatteringSize", p.fogInScatteringSize.toDouble())
        put("fogColor", JSONArray().apply { p.fogColor.forEach { put(it.toDouble()) } })
        put("fxaaEnabled", p.fxaaEnabled)
        put("msaaEnabled", p.msaaEnabled)
        put("msaaSampleCount", p.msaaSampleCount)
        put("msaaCustomResolve", p.msaaCustomResolve)
        put("taaEnabled", p.taaEnabled)
        put("taaFeedback", p.taaFeedback.toDouble())
        put("taaSharpness", p.taaSharpness.toDouble())
        put("taaPreventFlickering", p.taaPreventFlickering)
        put("taaHistoryReprojection", p.taaHistoryReprojection)
        put("ditheringEnabled", p.ditheringEnabled)
        put("guardBandEnabled", p.guardBandEnabled)
        put("frustumCullingEnabled", p.frustumCullingEnabled)
        put("hdrQuality", p.hdrQuality.name)
    }

    fun read(o: JSONObject?): PostProcessSettings {
        val d = PostProcessSettings()
        if (o == null) return d
        return PostProcessSettings(
            enabled = o.optBoolean("enabled", d.enabled),
            ambientIntensity = o.optDouble("ambientIntensity", d.ambientIntensity.toDouble()).toFloat(),
            environmentPreset = enumOr(o.optString("environmentPreset"), d.environmentPreset),
            showSkybox = o.optBoolean("showSkybox", d.showSkybox),
            toneMapping = enumOr(o.optString("toneMapping"), d.toneMapping),
            colorGradingQuality = enumOr(o.optString("colorGradingQuality"), d.colorGradingQuality),
            exposure = o.optDouble("exposure", d.exposure.toDouble()).toFloat(),
            contrast = o.optDouble("contrast", d.contrast.toDouble()).toFloat(),
            saturation = o.optDouble("saturation", d.saturation.toDouble()).toFloat(),
            vibrance = o.optDouble("vibrance", d.vibrance.toDouble()).toFloat(),
            temperature = o.optDouble("temperature", d.temperature.toDouble()).toFloat(),
            tint = o.optDouble("tint", d.tint.toDouble()).toFloat(),
            nightAdaptation = o.optDouble("nightAdaptation", d.nightAdaptation.toDouble()).toFloat(),
            luminanceScaling = o.optBoolean("luminanceScaling", d.luminanceScaling),
            gamutMapping = o.optBoolean("gamutMapping", d.gamutMapping),
            bloomEnabled = o.optBoolean("bloomEnabled", d.bloomEnabled),
            bloomStrength = o.optDouble("bloomStrength", d.bloomStrength.toDouble()).toFloat(),
            bloomThreshold = o.optBoolean("bloomThreshold", d.bloomThreshold),
            bloomHighlight = o.optDouble("bloomHighlight", d.bloomHighlight.toDouble()).toFloat(),
            bloomLevels = o.optInt("bloomLevels", d.bloomLevels),
            bloomResolution = o.optInt("bloomResolution", d.bloomResolution),
            bloomQuality = enumOr(o.optString("bloomQuality"), d.bloomQuality),
            bloomBlendMode = enumOr(o.optString("bloomBlendMode"), d.bloomBlendMode),
            bloomLensFlare = o.optBoolean("bloomLensFlare", d.bloomLensFlare),
            bloomStarburst = o.optBoolean("bloomStarburst", d.bloomStarburst),
            bloomChromaticAberration = o.optDouble("bloomChromaticAberration", d.bloomChromaticAberration.toDouble()).toFloat(),
            bloomGhostCount = o.optInt("bloomGhostCount", d.bloomGhostCount),
            bloomHaloRadius = o.optDouble("bloomHaloRadius", d.bloomHaloRadius.toDouble()).toFloat(),
            bloomHaloThickness = o.optDouble("bloomHaloThickness", d.bloomHaloThickness.toDouble()).toFloat(),
            ssaoEnabled = o.optBoolean("ssaoEnabled", d.ssaoEnabled),
            aoType = enumOr(o.optString("aoType"), d.aoType),
            ssaoQuality = enumOr(o.optString("ssaoQuality"), d.ssaoQuality),
            ssaoLowPassFilter = enumOr(o.optString("ssaoLowPassFilter"), d.ssaoLowPassFilter),
            ssaoUpsampling = enumOr(o.optString("ssaoUpsampling"), d.ssaoUpsampling),
            ssaoRadius = o.optDouble("ssaoRadius", d.ssaoRadius.toDouble()).toFloat(),
            ssaoIntensity = o.optDouble("ssaoIntensity", d.ssaoIntensity.toDouble()).toFloat(),
            ssaoPower = o.optDouble("ssaoPower", d.ssaoPower.toDouble()).toFloat(),
            ssaoBias = o.optDouble("ssaoBias", d.ssaoBias.toDouble()).toFloat(),
            ssaoBilateralThreshold = o.optDouble("ssaoBilateralThreshold", d.ssaoBilateralThreshold.toDouble()).toFloat(),
            ssaoMinHorizonAngleRad = o.optDouble("ssaoMinHorizonAngleRad", d.ssaoMinHorizonAngleRad.toDouble()).toFloat(),
            ssaoResolution = o.optDouble("ssaoResolution", d.ssaoResolution.toDouble()).toFloat(),
            ssaoBentNormals = o.optBoolean("ssaoBentNormals", d.ssaoBentNormals),
            ssctEnabled = o.optBoolean("ssctEnabled", d.ssctEnabled),
            ssctIntensity = o.optDouble("ssctIntensity", d.ssctIntensity.toDouble()).toFloat(),
            dofEnabled = o.optBoolean("dofEnabled", d.dofEnabled),
            dofCocScale = o.optDouble("dofCocScale", d.dofCocScale.toDouble()).toFloat(),
            dofMaxApertureDiameter = o.optDouble("dofMaxApertureDiameter", d.dofMaxApertureDiameter.toDouble()).toFloat(),
            dofNativeResolution = o.optBoolean("dofNativeResolution", d.dofNativeResolution),
            ssrEnabled = o.optBoolean("ssrEnabled", d.ssrEnabled),
            ssrThickness = o.optDouble("ssrThickness", d.ssrThickness.toDouble()).toFloat(),
            ssrBias = o.optDouble("ssrBias", d.ssrBias.toDouble()).toFloat(),
            ssrMaxDistance = o.optDouble("ssrMaxDistance", d.ssrMaxDistance.toDouble()).toFloat(),
            ssrStride = o.optDouble("ssrStride", d.ssrStride.toDouble()).toFloat(),
            screenSpaceRefraction = o.optBoolean("screenSpaceRefraction", d.screenSpaceRefraction),
            shadowingEnabled = o.optBoolean("shadowingEnabled", d.shadowingEnabled),
            shadowType = enumOr(o.optString("shadowType"), d.shadowType),
            softShadowPenumbraScale = o.optDouble("softShadowPenumbraScale", d.softShadowPenumbraScale.toDouble()).toFloat(),
            softShadowPenumbraRatioScale = o.optDouble("softShadowPenumbraRatioScale", d.softShadowPenumbraRatioScale.toDouble()).toFloat(),
            vsmLightBleedReduction = o.optDouble("vsmLightBleedReduction", d.vsmLightBleedReduction.toDouble()).toFloat(),
            vsmAnisotropy = o.optInt("vsmAnisotropy", d.vsmAnisotropy),
            vsmMipmapping = o.optBoolean("vsmMipmapping", d.vsmMipmapping),
            vsmHighPrecision = o.optBoolean("vsmHighPrecision", d.vsmHighPrecision),
            vignetteEnabled = o.optBoolean("vignetteEnabled", d.vignetteEnabled),
            vignetteStrength = o.optDouble("vignetteStrength", d.vignetteStrength.toDouble()).toFloat(),
            vignetteMidPoint = o.optDouble("vignetteMidPoint", d.vignetteMidPoint.toDouble()).toFloat(),
            vignetteRoundness = o.optDouble("vignetteRoundness", d.vignetteRoundness.toDouble()).toFloat(),
            vignetteFeather = o.optDouble("vignetteFeather", d.vignetteFeather.toDouble()).toFloat(),
            fogEnabled = o.optBoolean("fogEnabled", d.fogEnabled),
            fogDensity = o.optDouble("fogDensity", d.fogDensity.toDouble()).toFloat(),
            fogDistance = o.optDouble("fogDistance", d.fogDistance.toDouble()).toFloat(),
            fogCutOffDistance = o.optDouble("fogCutOffDistance", d.fogCutOffDistance.toDouble()).toFloat(),
            fogHeight = o.optDouble("fogHeight", d.fogHeight.toDouble()).toFloat(),
            fogHeightFalloff = o.optDouble("fogHeightFalloff", d.fogHeightFalloff.toDouble()).toFloat(),
            fogMaxOpacity = o.optDouble("fogMaxOpacity", d.fogMaxOpacity.toDouble()).toFloat(),
            fogColorFromIbl = o.optBoolean("fogColorFromIbl", d.fogColorFromIbl),
            fogInScatteringStart = o.optDouble("fogInScatteringStart", d.fogInScatteringStart.toDouble()).toFloat(),
            fogInScatteringSize = o.optDouble("fogInScatteringSize", d.fogInScatteringSize.toDouble()).toFloat(),
            fogColor = floats(o.optJSONArray("fogColor"), d.fogColor),
            fxaaEnabled = o.optBoolean("fxaaEnabled", d.fxaaEnabled),
            msaaEnabled = o.optBoolean("msaaEnabled", d.msaaEnabled),
            msaaSampleCount = o.optInt("msaaSampleCount", d.msaaSampleCount),
            msaaCustomResolve = o.optBoolean("msaaCustomResolve", d.msaaCustomResolve),
            taaEnabled = o.optBoolean("taaEnabled", d.taaEnabled),
            taaFeedback = o.optDouble("taaFeedback", d.taaFeedback.toDouble()).toFloat(),
            taaSharpness = o.optDouble("taaSharpness", d.taaSharpness.toDouble()).toFloat(),
            taaPreventFlickering = o.optBoolean("taaPreventFlickering", d.taaPreventFlickering),
            taaHistoryReprojection = o.optBoolean("taaHistoryReprojection", d.taaHistoryReprojection),
            ditheringEnabled = o.optBoolean("ditheringEnabled", d.ditheringEnabled),
            guardBandEnabled = o.optBoolean("guardBandEnabled", d.guardBandEnabled),
            frustumCullingEnabled = o.optBoolean("frustumCullingEnabled", d.frustumCullingEnabled),
            hdrQuality = enumOr(o.optString("hdrQuality"), d.hdrQuality)
        )
    }

    private fun floats(a: JSONArray?, fallback: FloatArray): FloatArray =
        if (a == null || a.length() != fallback.size) fallback
        else FloatArray(a.length()) { a.optDouble(it, fallback[it].toDouble()).toFloat() }

    private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
