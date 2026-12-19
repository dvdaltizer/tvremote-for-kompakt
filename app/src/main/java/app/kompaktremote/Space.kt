package app.kompaktremote

import androidx.compose.ui.unit.dp

/** The spacing Paging.kt shares with Clearcast, measured from MuditaOS's own apps (1 dp = 1.33 px on the Kompakt). */
object Space {
    /** How much of the last row stays at the top after a page turn, as in Mudita's Phone app (about 32 px). */
    val PageSliver = 24.dp
    /** Room after the scroll bar, so its track is centred 442 px across. */
    val GutterEnd = 4.dp
}
