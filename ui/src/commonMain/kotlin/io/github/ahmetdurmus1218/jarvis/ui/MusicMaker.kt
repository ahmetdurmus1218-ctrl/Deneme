package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.media.MusicPlan

/**
 * Songs from words (D111): the device's music engine composes and sings a [MusicPlan.Song] into a sound
 * file next to Rick's other made files. Only where the device can (the PC with ACE-Step).
 */
interface MusicMaker {
    /** Lock-file group of the music models. */
    val group: String
    /** The engine and its models are on the device. */
    fun ready(): Boolean
    /** Why the engine itself is missing (not the models), or null when it is there. */
    fun missing(): String? = null
    suspend fun make(song: MusicPlan.Song, progress: (String) -> Unit): MadeFile
}
