package com.hermes.agent.ui.voice

/**
 * Decides, frame by frame, when the user is talking over Jeeves's spoken reply.
 *
 * It first learns how loud Jeeves's own voice comes back into the mic (the echo) and then only counts
 * sound well above that, held for a while, as the user. The echo is learned from AUDIBLE frames only:
 * the SPEAKING state starts before the first sentence plays (synthesis, then the audio track), and
 * calibrating on that silence (~2 RMS) put the threshold at the floor, so Jeeves's own voice (~7,500)
 * then cut every spoken reply ~1.5 s in (S24U, 2026-11-30: 8 of 8 replies). If playback never gets
 * loud, the floor applies after [maxWaitFrames] as before.
 */
internal class BargeInDetector(
    private val calibrationFrames: Int = 8,
    private val calibrationMinRms: Double = 300.0,
    private val maxWaitFrames: Int = 80,
    private val echoMargin: Double = 2.5,
    private val minBargeInRms: Double = 800.0,
    private val speechFramesToTrigger: Int = 6,
) {
    var echo = 0.0
        private set
    var threshold = Double.MAX_VALUE
        private set
    var loudest = 0.0
        private set
    var waited = 0
        private set
    val isCalibrated: Boolean get() = threshold != Double.MAX_VALUE

    private var heard = 0
    private var speechFrames = 0

    /** Feeds one frame's RMS; true once the user has talked over the reply long enough to interrupt it. */
    fun onFrame(rms: Double): Boolean {
        if (!isCalibrated) {
            waited++
            if (rms >= calibrationMinRms) {
                echo = maxOf(echo, rms)
                heard++
            }
            if (heard >= calibrationFrames || waited >= maxWaitFrames) {
                threshold = maxOf(minBargeInRms, echo * echoMargin)
            }
            return false
        }
        if (rms >= threshold) {
            loudest = maxOf(loudest, rms)
            return ++speechFrames >= speechFramesToTrigger
        }
        speechFrames = 0
        return false
    }
}
