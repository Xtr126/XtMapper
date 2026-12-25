package xtr.keymapper

import android.app.Activity
import androidx.compose.ui.platform.ComposeView
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.ui.home.GameKeyMapperActivityContent

// ============ REAL ACTIVITY HOST ============

object GameKeyMapperBridge {
    @JvmStatic
    fun installGameKeyMapperContent(activity: Activity) {
        val mainActivity = activity as? MainActivity
            ?: error("GameKeyMapperBridge requires MainActivity")
        activity.setContentView(
            ComposeView(activity).apply {
                setContent { GameKeyMapperActivityContent(mainActivity) }
            }
        )
    }
}
