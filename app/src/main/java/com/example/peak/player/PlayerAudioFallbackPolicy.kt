package com.example.peak.player

/**
 * Recovery ladder for audio failures that persist on the same stream: safe audio, then forced PCM
 * on top of it, then audio disabled.
 */
object PlayerAudioFallbackPolicy {

    enum class Step {
        SAFE_AUDIO,
        FORCE_PCM,
        DISABLE_AUDIO
    }

    fun nextStep(
        safeAudioActive: Boolean,
        pcmForced: Boolean,
        audioDisabled: Boolean
    ): Step? = when {
        !safeAudioActive -> Step.SAFE_AUDIO
        !pcmForced -> Step.FORCE_PCM
        !audioDisabled -> Step.DISABLE_AUDIO
        else -> null
    }
}
