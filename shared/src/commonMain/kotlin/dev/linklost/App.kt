package dev.linklost

import androidx.compose.runtime.Composable
import dev.linklost.ui.ConsoleUiState
import dev.linklost.ui.LinkLostConsole

/** Shared entry point. Desktop and web use the defaults; Android passes a touch-first starting state. */
@Composable
fun App(initialUi: ConsoleUiState = ConsoleUiState()) = LinkLostConsole(initialUi = initialUi)
