package com.genymobile.scrcpy

import android.view.MotionEvent

class Pointer(val id: Long, val localId: Int) {
    var point: Point? = null
    var pressure = 0f
    var isUp = false
    var toolType: Int = MotionEvent.TOOL_TYPE_FINGER
}
