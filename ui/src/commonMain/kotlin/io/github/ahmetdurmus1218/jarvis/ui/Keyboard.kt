package io.github.ahmetdurmus1218.jarvis.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/**
 * True while the on-screen keyboard covers part of the window. `isImeVisible` exists only on
 * Android, so the common screens read the keyboard's height instead; on the desktop it stays 0.
 * Screens use it to step their extra bars aside, so the text being typed keeps its room instead of
 * the page narrowing to a strip when the keyboard opens.
 */
@Composable
fun keyboardOpen(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0
