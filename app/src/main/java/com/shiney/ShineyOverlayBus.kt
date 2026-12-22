package com.shiney

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Central reactive bus shared by the overlay service, Compose UI and the voice engine.
 * The overlay renders directly from this flow, so every state change is reflected
 * on screen without any manual broadcast plumbing.
 */
object ShineyOverlayBus {
    val state = MutableStateFlow(ShineyState.IDLE)
    val running: MutableStateFlow<Boolean> = MutableStateFlow(false)
    /** Mic RMS in 0..1, used by the neon edge to pulse while listening. */
    val rms: MutableStateFlow<Float> = MutableStateFlow(0f)
}