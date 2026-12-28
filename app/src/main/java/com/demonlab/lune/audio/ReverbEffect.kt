package com.demonlab.lune.audio

import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.PresetReverb
import android.os.Build
import android.util.Log
import kotlin.math.roundToInt

class ReverbEffect {
    private data class EnvPresetParams(
        val decayTime: Int,
        val density: Short,
        val diffusion: Short,
        val reverbLevel: Short,
        val roomLevel: Short
    )

    private var reverbLegacy: PresetReverb? = null
    private var reverb: EnvironmentalReverb? = null
    private var secondaryReverbLegacy: PresetReverb? = null
    private var secondaryReverb: EnvironmentalReverb? = null
    private var currentPreset: Int = 0
    private val tag = "ReverbEffect"

    private fun presetParams(preset: Int): EnvPresetParams? = when (preset) {
        1 -> EnvPresetParams(500, 300, 300, -2000, -1000) // Small Room
        2 -> EnvPresetParams(1000, 500, 500, -1100, -700) // Medium Room (8D)
        3 -> EnvPresetParams(1500, 700, 700, -800, -500)  // Large Room
        4 -> EnvPresetParams(1500, 700, 750, -1000, -750) // Medium Hall (16D)
        5 -> EnvPresetParams(2200, 800, 850, -1000, -800) // Large Hall / Concert
        6 -> EnvPresetParams(1500, 500, 1000, -700, -1000) // Plate
        else -> null
    }

    fun isActive(): Boolean {
        if (currentPreset != 0) return true
        return try {
            reverb?.enabled == true ||
                secondaryReverb?.enabled == true ||
                reverbLegacy?.enabled == true ||
                secondaryReverbLegacy?.enabled == true
        } catch (_: Throwable) {
            false
        }
    }

    fun setup(sessionId: Int, isSecondary: Boolean, preset: Int) {
        release(isSecondary)
        currentPreset = preset
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    val r = EnvironmentalReverb(0, sessionId).apply {
                        if (preset != 0) {
                            applyPreset(preset)
                            enabled = true
                        } else {
                            applySilentLevels()
                            enabled = false
                        }
                    }
                    if (isSecondary) {
                        secondaryReverb = r
                    } else {
                        reverb = r
                    }
                    return
                } catch (t: Throwable) {
                    Log.w(tag, "EnvironmentalReverb not supported, falling back to PresetReverb: ${t.message}")
                }
            }
            val r = PresetReverb(0, sessionId).apply {
                setPreset(preset.toShort())
                enabled = preset != 0
            }
            if (isSecondary) {
                secondaryReverbLegacy = r
            } else {
                reverbLegacy = r
            }
        } catch (t: Throwable) {
            Log.e(tag, "Failed to create reverb effect", t)
        }
    }

    /**
     * Smoothly scales wet reverb energy between silent (-9000 mB, 100ms decay) and the active preset
     * WITHOUT toggling enabled, so the AudioFlinger DSP filter state ramps smoothly without pops.
     */
    fun setWetScale(scale: Float, targetPreset: Int = currentPreset) {
        val clamped = scale.coerceIn(0f, 1f)
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val params = presetParams(targetPreset)
                val applyScale: (EnvironmentalReverb) -> Unit = { env ->
                    if (params == null || clamped <= 0.001f) {
                        env.applySilentLevels()
                    } else {
                        val revLvl = (-9000f + (params.reverbLevel + 9000f) * clamped).roundToInt().coerceIn(-9000, 2000).toShort()
                        val roomLvl = (-9000f + (params.roomLevel + 9000f) * clamped).roundToInt().coerceIn(-9000, 0).toShort()
                        val decay = (100f + (params.decayTime - 100f) * clamped).roundToInt().coerceIn(100, 20000)
                        try { env.setReverbLevel(revLvl) } catch (_: Throwable) {}
                        try { env.setRoomLevel(roomLvl) } catch (_: Throwable) {}
                        try { env.setReflectionsLevel((-9000).toShort()) } catch (_: Throwable) {}
                        try { env.decayTime = decay } catch (_: Throwable) {}
                    }
                }
                reverb?.let { if (it.enabled) applyScale(it) }
                secondaryReverb?.let { if (it.enabled) applyScale(it) }
            } else if (clamped <= 0.05f) {
                reverbLegacy?.let { if (it.enabled) try { it.setPreset(0.toShort()) } catch (_: Throwable) {} }
                secondaryReverbLegacy?.let { if (it.enabled) try { it.setPreset(0.toShort()) } catch (_: Throwable) {} }
            }
        } catch (t: Throwable) {
            Log.w(tag, "setWetScale failed: ${t.message}")
        }
    }

    /**
     * Mutes reverb wet output and minimizes decay time while keeping the effect enabled so
     * subsequent silent audio blocks flush the FDN delay lines completely to zero.
     */
    fun silenceKeepEnabled() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                reverb?.applySilentLevels()
                secondaryReverb?.applySilentLevels()
            } else {
                reverbLegacy?.let { try { it.setPreset(0.toShort()) } catch (_: Throwable) {} }
                secondaryReverbLegacy?.let { try { it.setPreset(0.toShort()) } catch (_: Throwable) {} }
            }
        } catch (t: Throwable) {
            Log.w(tag, "silenceKeepEnabled failed: ${t.message}")
        }
    }

    /**
     * Disables the reverb effect AFTER its internal FDN buffers have drained to digital zero.
     */
    fun disableAfterSilence() {
        currentPreset = 0
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                reverb?.let { try { it.enabled = false } catch (_: Throwable) {} }
                secondaryReverb?.let { try { it.enabled = false } catch (_: Throwable) {} }
            } else {
                reverbLegacy?.let { try { it.enabled = false } catch (_: Throwable) {} }
                secondaryReverbLegacy?.let { try { it.enabled = false } catch (_: Throwable) {} }
            }
        } catch (t: Throwable) {
            Log.w(tag, "disableAfterSilence failed: ${t.message}")
        }
    }

    /**
     * Enables the effect starting at silent wet levels so callers can smoothly ramp up with [setWetScale].
     */
    fun prepareForFadeIn(preset: Int) {
        currentPreset = preset
        if (preset == 0) {
            silenceKeepEnabled()
            disableAfterSilence()
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val params = presetParams(preset) ?: return
                val prep: (EnvironmentalReverb) -> Unit = { env ->
                    try { env.setDensity(params.density) } catch (_: Throwable) {}
                    try { env.setDiffusion(params.diffusion) } catch (_: Throwable) {}
                    env.applySilentLevels()
                    try { env.enabled = true } catch (_: Throwable) {}
                }
                reverb?.let(prep)
                secondaryReverb?.let(prep)
            } else {
                reverbLegacy?.let {
                    try {
                        it.setPreset(preset.toShort())
                        it.enabled = true
                    } catch (_: Throwable) {}
                }
                secondaryReverbLegacy?.let {
                    try {
                        it.setPreset(preset.toShort())
                        it.enabled = true
                    } catch (_: Throwable) {}
                }
            }
        } catch (t: Throwable) {
            Log.w(tag, "prepareForFadeIn failed: ${t.message}")
        }
    }

    fun setPreset(preset: Int) {
        try {
            currentPreset = preset
            val enabled = preset != 0
            if (Build.VERSION.SDK_INT >= 31) {
                reverb?.let {
                    if (!enabled) {
                        it.applySilentLevels()
                        it.enabled = false
                    } else {
                        it.applyPreset(preset)
                        it.enabled = true
                    }
                }
                secondaryReverb?.let {
                    if (!enabled) {
                        it.applySilentLevels()
                        it.enabled = false
                    } else {
                        it.applyPreset(preset)
                        it.enabled = true
                    }
                }
            } else {
                reverbLegacy?.let {
                    it.setPreset(preset.toShort())
                    it.enabled = enabled
                }
                secondaryReverbLegacy?.let {
                    it.setPreset(preset.toShort())
                    it.enabled = enabled
                }
            }
        } catch (t: Throwable) {
            Log.e(tag, "Failed to set reverb preset", t)
        }
    }

    private fun EnvironmentalReverb.applySilentLevels() {
        try { setReverbLevel((-9000).toShort()) } catch (_: Throwable) {}
        try { setRoomLevel((-9000).toShort()) } catch (_: Throwable) {}
        try { setReflectionsLevel((-9000).toShort()) } catch (_: Throwable) {}
        try { decayTime = 100 } catch (_: Throwable) {}
    }

    private fun EnvironmentalReverb.applyPreset(preset: Int) {
        val params = presetParams(preset) ?: return
        try { decayTime = params.decayTime } catch (_: Throwable) {}
        try { setDensity(params.density) } catch (_: Throwable) {}
        try { setDiffusion(params.diffusion) } catch (_: Throwable) {}
        try { setReflectionsLevel((-9000).toShort()) } catch (_: Throwable) {}
        try { setReverbLevel(params.reverbLevel) } catch (_: Throwable) {}
        try { setRoomLevel(params.roomLevel) } catch (_: Throwable) {}
    }

    fun handover() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                reverb?.release()
                reverb = secondaryReverb
                secondaryReverb = null
            } else {
                reverbLegacy?.release()
                reverbLegacy = secondaryReverbLegacy
                secondaryReverbLegacy = null
            }
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    fun release(isSecondary: Boolean = false) {
        try {
            if (isSecondary) {
                secondaryReverbLegacy?.release()
                secondaryReverbLegacy = null
                secondaryReverb?.release()
                secondaryReverb = null
            } else {
                reverbLegacy?.release()
                reverbLegacy = null
                reverb?.release()
                reverb = null
            }
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    fun releaseAll() {
        try {
            reverbLegacy?.release()
            reverbLegacy = null
            reverb?.release()
            reverb = null
            secondaryReverbLegacy?.release()
            secondaryReverbLegacy = null
            secondaryReverb?.release()
            secondaryReverb = null
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    companion object {
        val presetNames = listOf("None", "Small Room", "Medium Room", "Large Room", "Medium Hall", "Large Hall", "Plate")
        val presetValues = listOf(0, 1, 2, 3, 4, 5, 6)
    }
}
