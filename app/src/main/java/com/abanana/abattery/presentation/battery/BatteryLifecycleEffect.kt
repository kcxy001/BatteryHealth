package com.abanana.abattery.presentation.battery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Permission changes are visible as soon as the system settings page returns. */
@Composable
fun BatteryLifecycleEffect(viewModel: BatteryViewModel) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.setForeground(owner, true)
            if (event == Lifecycle.Event.ON_PAUSE) viewModel.setForeground(owner, false)
        }
        owner.lifecycle.addObserver(observer)
        viewModel.setForeground(owner, owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose { owner.lifecycle.removeObserver(observer); viewModel.setForeground(owner, false) }
    }
}
