package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.Cmd
import com.fencewatcher.sonyanc.protocol.Decode
import com.fencewatcher.sonyanc.protocol.DeviceEvent
import com.fencewatcher.sonyanc.protocol.Frame
import com.fencewatcher.sonyanc.protocol.Request
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serialize paired edits within this app. The link still serves other commands between frames. */
internal class SoundEdits {
    private val chatLock = Mutex()
    private val bgmLock = Mutex()

    // Each edit replaces both bytes. Read inside the lock so consecutive taps
    // preserve each other even if the frame collector has not run yet.
    suspend fun chat(l: MdrLink, sensitivity: Int? = null, timeout: Int? = null) = chatLock.withLock {
        val get = Cmd.speakToChatConfigGet()
        val bytes = l.request(get, 1) ?: return@withLock
        val current = Decode.frame(Frame(get.table, 0, bytes)) as? DeviceEvent.SpeakToChatConfig
            ?: return@withLock
        val s = sensitivity ?: current.sensitivity
        val t = timeout ?: current.timeout
        if (s in 0..2 && t in 0..3 && (s != current.sensitivity || t != current.timeout)) {
            l.setAndVerify(Cmd.speakToChatConfigSet(s, t), get)
        }
    }

    suspend fun bgm(l: MdrLink, on: Boolean, room: Int? = null) = bgmLock.withLock {
        val get = Cmd.bgmGet()
        val bytes = l.request(get, 1) ?: return@withLock
        val current = Decode.frame(Frame(get.table, 0, bytes)) as? DeviceEvent.Bgm ?: return@withLock
        val request = when {
            room != null && (!current.on || room !in 0..2) -> return@withLock
            current.room != null && current.room in 0..2 -> Cmd.bgmSet(on, room ?: current.room)
            room == null && current.room == 4 -> Cmd.legacyBgmToggle(on)
            else -> return@withLock
        }
        l.setAndVerify(request, get)
    }
}

/**
 * SET and, if the reply did not carry the new value in a shape we decode,
 * read it back. Replies that do decode already updated the state.
 */
internal suspend fun MdrLink.setAndVerify(request: Request, verify: Request?, attempts: Int = 1) {
    val reply = this.request(request, attempts)
    val decoded = reply != null && Decode.frame(Frame(request.table, 0, reply)) != null
    if (!decoded && verify != null) this.request(verify, 1)
}
