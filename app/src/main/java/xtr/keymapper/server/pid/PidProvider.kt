package xtr.keymapper.server.pid

import xtr.keymapper.keymap.KeymapProfile

class PidProvider {
    private val pidList = HashMap<String, Int>()
    // shortcut: ids grow without bound per process lifetime (int, ~2B triggers); switch to a free-list only if that ever matters
    private var nextId = RESERVED_PID_BASE

    @Synchronized
    fun getPid(keycode: String): Int = pidList.getOrPut(keycode) { nextId++ }

    @Synchronized
    fun releasePidFor(keycode: String) {
        pidList.remove(keycode)
    }

    companion object {
        val RESERVED_PID_BASE = PointerId.dpadpid1.id + KeymapProfile.MAX_DPADS
    }
}
