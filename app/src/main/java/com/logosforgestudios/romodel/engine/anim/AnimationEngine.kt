package com.logosforgestudios.romodel.engine.anim

import com.logosforgestudios.romodel.engine.math.Quat
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import com.logosforgestudios.romodel.engine.scene.AnimationTrack
import com.logosforgestudios.romodel.engine.scene.EasingType
import com.logosforgestudios.romodel.engine.scene.Keyframe
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform
import kotlin.math.abs
import kotlin.math.max

/**
 * Keyframe animation evaluator and authoring engine for RoModel.
 * Supports cubic easing curves, shortest-arc quaternion slerp for 3D rotations,
 * linear interpolation for position and scale, and immutable timeline keyframe editing.
 */
object AnimationEngine {

    const val PROP_POSITION = "position"
    const val PROP_ROTATION = "rotationDeg"
    const val PROP_SCALE = "scale"
    private const val DEFAULT_FPS = 30

    /**
     * Evaluates the normalized easing curve at [t] in `[0, 1]`.
     */
    fun sampleEasing(t: Float, easing: EasingType): Float {
        val x = t.coerceIn(0f, 1f)
        return when (easing) {
            EasingType.LINEAR -> x
            EasingType.EASE_IN -> x * x * x
            EasingType.EASE_OUT -> {
                val inv = 1f - x
                1f - inv * inv * inv
            }
            EasingType.EASE_IN_OUT -> {
                if (x < 0.5f) {
                    4f * x * x * x
                } else {
                    val f = -2f * x + 2f
                    1f - (f * f * f) * 0.5f
                }
            }
            EasingType.STEP -> if (x >= 1f) 1f else 0f
        }
    }

    /**
     * Evaluates a single [AnimationTrack] at fractional [frame] (using [fps], default 30),
     * applying quaternion slerp for rotation tracks and linear interpolation for position/scale.
     * Returns a [Transform] populated on the track's targeted channel, or `null` if empty.
     */
    fun evaluateTrack(
        track: AnimationTrack,
        frame: Float,
        fps: Int = DEFAULT_FPS
    ): Transform? {
        val timeSec = frame / fps.coerceAtLeast(1).toFloat()
        val sampled = evaluateTrackValue(track, timeSec) ?: return null

        return when {
            isRotationProperty(track.property) -> Transform(rotationDeg = sampled)
            isScaleProperty(track.property) -> Transform(scale = sampled)
            else -> Transform(position = sampled)
        }
    }

    /**
     * Evaluates [track] at [timeSec] seconds, returning the interpolated [Vec3] value
     * (with shortest-arc quaternion slerp for rotation properties and linear lerp otherwise).
     */
    fun evaluateTrackValue(track: AnimationTrack, timeSec: Float): Vec3? {
        val keys = track.keyframes
        if (keys.isEmpty()) return null

        val sorted = if (isSortedByTime(keys)) keys else keys.sortedBy { it.timeSec }
        val first = sorted.first()
        if (sorted.size == 1 || timeSec <= first.timeSec) {
            return first.value.copy()
        }

        val last = sorted.last()
        if (timeSec >= last.timeSec) {
            return last.value.copy()
        }

        // Binary search for bracketing keyframes [k0, k1]
        var low = 0
        var high = sorted.lastIndex
        while (low + 1 < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid].timeSec <= timeSec) {
                low = mid
            } else {
                high = mid
            }
        }

        val k0 = sorted[low]
        val k1 = sorted[high]
        val span = k1.timeSec - k0.timeSec
        if (span <= 1e-6f) {
            return k1.value.copy()
        }

        val rawT = ((timeSec - k0.timeSec) / span).coerceIn(0f, 1f)
        val easedT = sampleEasing(rawT, k0.easing)

        return if (isRotationProperty(track.property)) {
            val q0 = Quat.fromEulerDegrees(k0.value.x, k0.value.y, k0.value.z)
            val q1 = Quat.fromEulerDegrees(k1.value.x, k1.value.y, k1.value.z)
            Quat.slerp(q0, q1, easedT).toEulerDegrees()
        } else {
            k0.value.lerp(k1.value, easedT)
        }
    }

    /**
     * Evaluates all tracks in [clip] at [frame] and returns a new [StudioScene] with every
     * animated node's [Transform] smoothly updated.
     */
    fun applyClipAtFrame(
        scene: StudioScene,
        clip: AnimationClip,
        frame: Float
    ): StudioScene {
        if (clip.tracks.isEmpty() || scene.nodes.isEmpty()) return scene

        val safeFps = clip.fps.coerceAtLeast(1).toFloat()
        var timeSec = frame / safeFps
        if (clip.loop && clip.durationSec > 1e-5f && timeSec > clip.durationSec + 1e-4f) {
            timeSec = ((timeSec % clip.durationSec) + clip.durationSec) % clip.durationSec
        } else if (clip.durationSec > 0f) {
            timeSec = timeSec.coerceIn(0f, clip.durationSec)
        }

        val tracksByNode = clip.tracks.groupBy { it.nodeId }
        val updatedNodes = scene.nodes.map { node ->
            val nodeTracks = tracksByNode[node.id] ?: return@map node
            var pos = node.transform.position
            var rot = node.transform.rotationDeg
            var scl = node.transform.scale

            for (track in nodeTracks) {
                val sampled = evaluateTrackValue(track, timeSec) ?: continue
                when {
                    isRotationProperty(track.property) -> rot = sampled
                    isScaleProperty(track.property) -> scl = sampled
                    else -> pos = sampled
                }
            }

            node.copy(transform = Transform(position = pos, rotationDeg = rot, scale = scl))
        }

        return scene.copy(nodes = updatedNodes)
    }

    /**
     * Inserts or replaces position, rotation, and scale keyframes at [frame] for [node]
     * inside [clip] using [easing], returning the updated [AnimationClip].
     */
    fun insertKeyframe(
        clip: AnimationClip,
        node: SceneNode,
        frame: Int,
        easing: EasingType
    ): AnimationClip {
        val safeFps = clip.fps.coerceAtLeast(1)
        val safeFrame = frame.coerceAtLeast(0)
        val timeSec = safeFrame.toFloat() / safeFps.toFloat()
        val tolerance = 0.5f / safeFps.toFloat()

        val channels = listOf(
            PROP_POSITION to node.transform.position.copy(),
            PROP_ROTATION to node.transform.rotationDeg.copy(),
            PROP_SCALE to node.transform.scale.copy()
        )

        val mutableTracks = clip.tracks.toMutableList()
        for ((prop, value) in channels) {
            val newKey = Keyframe(timeSec = timeSec, value = value, easing = easing)
            val existingIdx = mutableTracks.indexOfFirst {
                it.nodeId == node.id && matchesProperty(it.property, prop)
            }

            if (existingIdx >= 0) {
                val existingTrack = mutableTracks[existingIdx]
                val filtered = existingTrack.keyframes
                    .filterNot { abs(it.timeSec - timeSec) < tolerance }
                    .toMutableList()
                filtered.add(newKey)
                filtered.sortBy { it.timeSec }
                mutableTracks[existingIdx] = existingTrack.copy(keyframes = filtered)
            } else {
                mutableTracks.add(
                    AnimationTrack(
                        nodeId = node.id,
                        property = prop,
                        keyframes = listOf(newKey)
                    )
                )
            }
        }

        return clip.copy(
            durationSec = max(clip.durationSec, timeSec),
            tracks = mutableTracks
        )
    }

    /**
     * Removes all keyframes at [frame] for [nodeId] in [clip], pruning any tracks that
     * become empty, and returns the updated [AnimationClip].
     */
    fun deleteKeyframe(
        clip: AnimationClip,
        nodeId: String,
        frame: Int
    ): AnimationClip {
        val safeFps = clip.fps.coerceAtLeast(1)
        val timeSec = frame.coerceAtLeast(0).toFloat() / safeFps.toFloat()
        val tolerance = 0.5f / safeFps.toFloat()

        val updatedTracks = clip.tracks.mapNotNull { track ->
            if (track.nodeId != nodeId) {
                track
            } else {
                val remaining = track.keyframes.filterNot { abs(it.timeSec - timeSec) < tolerance }
                if (remaining.isEmpty()) null else track.copy(keyframes = remaining)
            }
        }

        return clip.copy(tracks = updatedTracks)
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private fun isSortedByTime(keys: List<Keyframe>): Boolean {
        for (i in 1 until keys.size) {
            if (keys[i].timeSec < keys[i - 1].timeSec) return false
        }
        return true
    }

    private fun isRotationProperty(property: String): Boolean =
        property.equals(PROP_ROTATION, ignoreCase = true) ||
            property.equals("rotation", ignoreCase = true)

    private fun isScaleProperty(property: String): Boolean =
        property.equals(PROP_SCALE, ignoreCase = true)

    private fun matchesProperty(existing: String, canonical: String): Boolean = when (canonical) {
        PROP_ROTATION -> isRotationProperty(existing)
        PROP_SCALE -> isScaleProperty(existing)
        else -> existing.equals(PROP_POSITION, ignoreCase = true)
    }
}
