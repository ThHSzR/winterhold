package br.eng.thsouza.winterhold

internal class AcPresenceGuard(
    private val intervalMillis: Long = 20 * 60 * 1000L,
    private val observationMillis: Long = 5 * 60 * 1000L
) {
    private data class RoomState(
        var windowStartedAt: Long?,
        var nextWindowAt: Long,
        var motionDetected: Boolean,
        var disabled: Boolean = false
    )

    private val rooms = mutableMapOf<String, RoomState>()

    init {
        require(intervalMillis > observationMillis && observationMillis > 0)
    }

    fun updateActiveRooms(
        activeRooms: Set<String>,
        now: Long,
        presence: Map<String, Pair<Boolean, Long>>
    ): Set<String> {
        rooms.keys.retainAll(activeRooms)
        activeRooms.forEach { roomId ->
            if (roomId !in rooms) {
                rooms[roomId] = RoomState(
                    windowStartedAt = now,
                    nextWindowAt = now,
                    motionDetected = presence[roomId]?.let { it.first && now - it.second in 0..15_000L } == true
                )
            }
        }

        val roomsWithoutMotion = mutableSetOf<String>()
        rooms.forEach { (roomId, state) ->
            if (state.disabled) return@forEach
            if (state.windowStartedAt == null && now >= state.nextWindowAt) {
                state.windowStartedAt = now
                state.motionDetected = presence[roomId]?.let { it.first && now - it.second in 0..15_000L } == true
            }

            val startedAt = state.windowStartedAt ?: return@forEach
            if (now - startedAt < observationMillis) return@forEach
            if (!state.motionDetected) {
                state.disabled = true
                roomsWithoutMotion += roomId
            } else {
                state.windowStartedAt = null
                state.nextWindowAt = startedAt + intervalMillis
            }
        }
        return roomsWithoutMotion
    }

    fun resetRooms(roomIds: Set<String>) { roomIds.forEach { rooms.remove(it) } }

    fun observePresence(roomId: String, detected: Boolean, receivedAt: Long) {
        if (!detected) return
        val state = rooms[roomId] ?: return
        val startedAt = state.windowStartedAt ?: return
        if (!state.disabled && receivedAt >= startedAt &&
            receivedAt - startedAt < observationMillis
        ) {
            state.motionDetected = true
        }
    }
}
