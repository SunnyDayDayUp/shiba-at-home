package com.example.virtualdogwalk.p4e7a91c2.content

import android.util.Log
import androidx.compose.runtime.Composable
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

private const val TAG = "DogWalk"

private const val DOG_MODEL = "asset://park/shiba.glb"

/** Animation clip names baked into the GLB. */
private const val CLIP_WALK = "Walk"

/**
 * Where the dog first appears, in Stage coordinates (metres; origin on the floor under the
 * headset, +Y up, +Z toward the user). The model's feet are at y = 0 and it faces +Z, so this
 * puts it on the floor 2 m ahead, facing the user. Closer than about 1.5 m the dog is below the
 * field of view when the user looks straight ahead.
 */
private val DOG_SPAWN = Vector3(0f, 0f, -2f)

/**
 * First scene: the dog standing on the floor in front of the user, playing its walk cycle in
 * place. Loading and playback results are logged under the "DogWalk" tag.
 */
@Composable
fun HomeStage() {
    SpatialView(
        initial = { content, _ ->
            val dog =
                try {
                    Entity.loadSuspend(DOG_MODEL)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load $DOG_MODEL", e)
                    return@SpatialView
                }
            dog.components[TransformComponent::class.java]?.setPosition(DOG_SPAWN)
            content.addEntity(dog)
            Log.i(TAG, "Dog loaded and placed at $DOG_SPAWN")
            playClip(dog, CLIP_WALK)
        }
    )
}

/** Plays the named skeletal clip (clips from a model loop by default). */
private fun playClip(dog: Entity, clipName: String) {
    val skinned = dog.findSkinnedMeshEntity()
    if (skinned.isEmpty()) {
        Log.e(TAG, "No skinned mesh found in dog model; cannot play '$clipName'")
        return
    }
    for (mesh in skinned) {
        val clips = mesh.getAnimationResources()
        Log.i(TAG, "Clips: ${clips.map { it.getName() }}")
        val clip = clips.firstOrNull { it.getName() == clipName }
        if (clip == null) {
            Log.e(TAG, "Clip '$clipName' not found")
            continue
        }
        val controller = mesh.playAnimation(clip)
        Log.i(TAG, "Playing '$clipName' valid=${controller.valid}")
    }
}
