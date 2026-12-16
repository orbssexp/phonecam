package com.orbssexp.phonecam

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class UiState(
    val paired: Boolean = false,
    val streaming: Boolean = false,
    val desktopConnected: Boolean = false,
    val profile: String = "balanced",
    val lens: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val battery: Float? = null,
    /** Version string of an available update, or null; set by [UpdateChecker]. */
    val updateBanner: String? = null,
    val updateStage: UpdateStage = UpdateStage.IDLE,
)

enum class UpdateStage { IDLE, NEEDS_PERMISSION, DOWNLOADING }

/** Process-wide state shared by the service and the UI. Holds no secrets. */
object AppState {
    private val mutable = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = mutable.asStateFlow()

    fun update(f: (UiState) -> UiState) = mutable.update(f)
}
