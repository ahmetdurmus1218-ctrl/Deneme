package io.github.ahmetdurmus1218.jarvis.ui

/**
 * The voice Rick can learn and speak in (D109): Chatterbox on this device. Learning is allowed only after
 * the user's consent ([io.github.ahmetdurmus1218.jarvis.core.media.VoiceConsent]); nothing leaves the device.
 */
interface VoiceCloner {
    /** Lock-file group of the model ("voice-clone"). */
    val group: String

    /** The model files are installed. */
    fun ready(): Boolean

    /** A voice has been learned. */
    fun hasVoice(): Boolean

    /**
     * Learns the voice in a recording: [wav] when the file itself is a WAV (full quality), else [samples16k].
     * Returns the seconds of speech used, or null when there was too little speech.
     */
    suspend fun learn(wav: ByteArray?, samples16k: FloatArray, progress: (String) -> Unit): Double?

    /** [text] in the learned voice; null when no voice is learned. */
    suspend fun speak(text: String, progress: (String) -> Unit): Recorded?

    /** A WAV of [sound] whose header says it is speech made by Rick in a learned voice. */
    fun wav(sound: Recorded): ByteArray

    /** Deletes the learned voice. */
    fun forget(): Boolean
}
